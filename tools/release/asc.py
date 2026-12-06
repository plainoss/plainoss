#!/usr/bin/env python3
"""Shared App Store Connect API helpers for the asc-*.py release scripts.

Authentication: an App Store Connect API key, from ASC_KEY_ID, ASC_ISSUER_ID and either
ASC_KEY_P8 (the .p8 contents) or ASC_KEY_PATH (a path to the .p8 file). Requests carry a
short-lived ES256 JWT. Signing needs the `cryptography` package
(tools/release/requirements-asc.txt); it is imported only when a token is made, so the
Android scripts and tests never need it. Keys and tokens are never printed.

App selection: RELEASE_APP, which must name an entry of apps.IOS.
"""

import hashlib
import json
import os
from pathlib import Path
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
API = "https://api.appstoreconnect.apple.com"
AUDIENCE = "appstoreconnect-v1"
TOKEN_LIFETIME = 15 * 60  # Apple rejects tokens that live longer than 20 minutes.

# Review submissions in these states mean Apple has (or is about to have) the app. A new
# submission must never cancel or race them: the iOS equivalent of Play's ERROR_IF_IN_REVIEW.
ACTIVE_REVIEW = ("WAITING_FOR_REVIEW", "IN_REVIEW", "UNRESOLVED_ISSUES")
# App Store version states in which metadata and the build can still be changed.
EDITABLE_VERSION = ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED",
                    "METADATA_REJECTED", "INVALID_BINARY")
EDITABLE_INFO = ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED")

# Locale shortcodes App Store Connect accepts for listing metadata. Source:
# developer.apple.com/documentation/appstoreconnectapi/managing-metadata-in-your-app-by-using-locale-shortcodes
ASC_LOCALES = frozenset("""
ar-SA bn-BD ca zh-Hans zh-Hant hr cs da nl-NL en-AU en-CA en-GB en-US fi fr-FR fr-CA de-DE
el gu-IN he hi hu id it ja kn-IN ko ms ml-IN mr-IN no or-IN pl pt-BR pt-PT pa-IN ro ru sk
sl-SI es-MX es-ES sv ta-IN te-IN th tr uk ur-PK vi
""".split())

# Play listing locale -> App Store Connect locale. Anything missing here is skipped.
PLAY_TO_ASC = {
    "ar": "ar-SA", "bn-BD": "bn-BD", "de-DE": "de-DE", "en-US": "en-US", "es-419": "es-MX",
    "es-ES": "es-ES", "fr-FR": "fr-FR", "hi-IN": "hi", "id": "id", "it-IT": "it", "ja-JP": "ja",
    "ko-KR": "ko", "mr-IN": "mr-IN", "pt-BR": "pt-BR", "pt-PT": "pt-PT", "ru-RU": "ru",
    "ta-IN": "ta-IN", "te-IN": "te-IN", "tr-TR": "tr", "ur": "ur-PK", "vi": "vi",
    "zh-CN": "zh-Hans", "zh-TW": "zh-Hant",
}

# Listing limits. Keywords are checked in UTF-8 bytes, which is never looser than Apple's count.
LIMITS = {"name": 30, "subtitle": 30, "promotional-text": 170, "description": 4000,
          "release-notes": 4000}
KEYWORD_BYTES = 100

# Text naming another platform is rejected by App Review (guideline 2.3.10), and these
# terms describe Android-only behaviour. Listings that contain them are refused on upload.
PLATFORM_TERMS = re.compile(r"\b(Android|Google Play|Play Store|ARCore|Google Maps)\b", re.I)

# Screenshot folders under appstore/<locale>/screenshots/ and their display types.
SCREENSHOT_TYPES = {"iphone-6.9": "APP_IPHONE_67", "ipad-13": "APP_IPAD_PRO_3GEN_129"}


def appstore_dir(app=None):
    app = app or apps.ios_current()
    return ROOT / app["project"] / "iosApp" / "appstore"


# ---------------------------------------------------------------- authentication

def b64url(data):
    import base64
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def credentials():
    key_id, issuer = os.environ.get("ASC_KEY_ID"), os.environ.get("ASC_ISSUER_ID")
    pem = os.environ.get("ASC_KEY_P8")
    if not pem and os.environ.get("ASC_KEY_PATH"):
        path = Path(os.environ["ASC_KEY_PATH"]).expanduser()
        if not path.is_file():
            raise SystemExit(f"ASC_KEY_PATH does not point at a file: {path}")
        pem = path.read_text()
    missing = [name for name, value in [("ASC_KEY_ID", key_id), ("ASC_ISSUER_ID", issuer),
                                        ("ASC_KEY_P8 or ASC_KEY_PATH", pem)] if not value]
    if missing:
        raise SystemExit("App Store Connect credentials missing: set " + ", ".join(missing))
    return key_id, issuer, pem


def make_token(key_id, issuer, pem, now=None):
    """An ES256 JWT for the App Store Connect API (raw r||s signature, as JWS requires)."""
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec
        from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
    except ImportError:
        raise SystemExit("The ASC scripts need `cryptography`: "
                         "pip install -r tools/release/requirements-asc.txt") from None
    try:
        key = serialization.load_pem_private_key(pem.encode() if isinstance(pem, str) else pem, None)
    except (ValueError, TypeError):
        # Do not echo the key or the parser's detail, which can include key material.
        raise SystemExit("The App Store Connect key is not a readable PEM (.p8) private key") from None
    if not isinstance(key, ec.EllipticCurvePrivateKey) or key.curve.name != "secp256r1":
        raise SystemExit("The App Store Connect key must be a P-256 EC key (.p8)")
    now = int(time.time() if now is None else now)
    header = {"alg": "ES256", "kid": key_id, "typ": "JWT"}
    claims = {"iss": issuer, "iat": now, "exp": now + TOKEN_LIFETIME, "aud": AUDIENCE}
    signing_input = (b64url(json.dumps(header, separators=(",", ":")).encode()) + "." +
                     b64url(json.dumps(claims, separators=(",", ":")).encode()))
    r, s = decode_dss_signature(key.sign(signing_input.encode(), ec.ECDSA(hashes.SHA256())))
    return signing_input + "." + b64url(r.to_bytes(32, "big") + s.to_bytes(32, "big"))


# ---------------------------------------------------------------- HTTP

class Client:
    """A small JSON:API client. Errors carry ASC's message, never the bearer token."""

    def __init__(self, token_factory=None):
        self._factory = token_factory
        self._token, self._made = None, 0

    def token(self):
        if self._factory is None:
            key_id, issuer, pem = credentials()
            self._factory = lambda: make_token(key_id, issuer, pem)
        if not self._token or time.time() - self._made > TOKEN_LIFETIME - 120:
            self._token, self._made = self._factory(), time.time()
        return self._token

    def call(self, method, path, body=None, params=None):
        url = path if path.startswith("http") else API + path
        if params:
            url += ("&" if "?" in url else "?") + urllib.parse.urlencode(params, safe="[],")
        request = urllib.request.Request(url, method=method,
            data=json.dumps(body).encode() if body is not None else None,
            headers={"Authorization": "Bearer " + self.token(), "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                data = response.read()
                return json.loads(data) if data else {}
        except urllib.error.HTTPError as error:
            raise RuntimeError(f"App Store Connect {method} {urllib.parse.urlsplit(url).path} failed "
                               f"({error.code}): {error_detail(error)}") from None

    def get(self, path, params=None):
        return self.call("GET", path, params=params)

    def all(self, path, params=None):
        """Every resource of a collection, following links.next; `included` is merged."""
        page = self.get(path, params)
        data, included = list(page.get("data", [])), list(page.get("included", []))
        while page.get("links", {}).get("next"):
            page = self.get(page["links"]["next"])
            data += page.get("data", [])
            included += page.get("included", [])
        return data, included

    def upload_part(self, operation, payload):
        """PUT one part to Apple's asset storage. These URLs are pre-signed: no ASC token."""
        headers = {h["name"]: h["value"] for h in operation.get("requestHeaders") or []}
        request = urllib.request.Request(operation["url"], method=operation.get("method", "PUT"),
                                         data=payload, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=300) as response:
                response.read()
        except urllib.error.HTTPError as error:
            raise RuntimeError(f"Screenshot part upload failed ({error.code})") from None


def error_detail(error):
    text = error.read().decode(errors="replace")
    try:
        errors = json.loads(text).get("errors", [])
        return "; ".join(f"{e.get('code', '')}: {e.get('detail') or e.get('title', '')}" for e in errors)[:800]
    except (ValueError, AttributeError):
        return text[:800]


def resource(kind, attributes=None, relationships=None, id=None):
    data = {"type": kind}
    if id:
        data["id"] = id
    if attributes is not None:
        data["attributes"] = attributes
    if relationships:
        data["relationships"] = {name: {"data": {"type": t, "id": i}}
                                 for name, (t, i) in relationships.items()}
    return {"data": data}


def related_id(item, name):
    data = (item.get("relationships", {}).get(name) or {}).get("data")
    return data.get("id") if isinstance(data, dict) else None


def write_output(**values):
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a") as stream:
            for key, value in values.items():
                stream.write(f"{key}={value}\n")


# ---------------------------------------------------------------- app, artifact and builds

def find_app(client, app=None):
    app = app or apps.ios_current()
    if app["ascApp"]:
        found = client.get(f"/v1/apps/{app['ascApp']}")["data"]
    else:
        data, _ = client.all("/v1/apps", {"filter[bundleId]": app["bundleId"]})
        matches = [a for a in data if a["attributes"].get("bundleId") == app["bundleId"]]
        if not matches:
            raise SystemExit(f"No App Store Connect app has bundle id {app['bundleId']}. Create the app "
                             "record first (see asc-bundle-ids.py), then set ascApp in tools/release/apps.py.")
        found = matches[0]
        print(f"Found ASC app {found['id']} for {app['bundleId']}; set ascApp in tools/release/apps.py")
    if found["attributes"].get("bundleId") != app["bundleId"]:
        raise ValueError(f"ASC app {found['id']} has bundle id {found['attributes'].get('bundleId')}, "
                         f"expected {app['bundleId']}")
    return found


def version_key(text):
    """Numeric ordering of dotted versions and build numbers ('1.0.10' > '1.0.9')."""
    if not re.fullmatch(r"\d+(\.\d+)*", str(text)):
        raise ValueError(f"Not a numeric version: {text!r}")
    parts = [int(p) for p in str(text).split(".")]
    while len(parts) > 1 and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def load_release(directory, app_name=None):
    """release.json written by build-ios.sh, checked against the ipa and the source commit."""
    app_name = app_name or apps.ios_name()
    app = apps.IOS[app_name]
    directory = Path(directory)
    metadata = json.loads((directory / "release.json").read_text())
    for field in ("app", "bundleId", "version", "buildNumber", "commit", "sha256", "ipa"):
        if not metadata.get(field):
            raise ValueError(f"release.json lacks {field}")
    if Path(metadata["ipa"]).name != metadata["ipa"]:
        raise ValueError("release.json ipa must be a file name in the artifact directory")
    checksum = hashlib.sha256((directory / metadata["ipa"]).read_bytes()).hexdigest()
    if checksum != metadata["sha256"].lower():
        raise ValueError("Artifact checksum mismatch: the ipa is not the one described by release.json")
    # RELEASE_COMMIT names the tested commit when the job runs on a later main (production).
    commit = os.environ.get("RELEASE_COMMIT") or os.environ.get("GITHUB_SHA")
    if commit and metadata["commit"] != commit:
        raise ValueError("Artifact source commit mismatch")
    if metadata["app"] != app_name or metadata["bundleId"] != app["bundleId"]:
        raise ValueError(f"Artifact identity mismatch: {metadata['app']}/{metadata['bundleId']} "
                         f"is not {app_name}/{app['bundleId']}")
    if not re.fullmatch(r"\d+", str(metadata["buildNumber"])):
        raise ValueError("buildNumber must be a string of digits")
    version_key(metadata["version"])
    return metadata


def list_builds(client, app_id):
    """All iOS builds of the app as dicts: id, number, version, state, expired, encryption."""
    data, included = client.all("/v1/builds", {
        "filter[app]": app_id, "filter[preReleaseVersion.platform]": "IOS",
        "include": "preReleaseVersion", "sort": "-uploadedDate", "limit": "200"})
    versions = {i["id"]: i["attributes"].get("version") for i in included if i["type"] == "preReleaseVersions"}
    builds = []
    for item in data:
        attributes = item["attributes"]
        builds.append({"id": item["id"], "number": attributes.get("version"),
                       "version": versions.get(related_id(item, "preReleaseVersion")),
                       "state": attributes.get("processingState"),
                       "expired": attributes.get("expired", False),
                       "encryption": attributes.get("usesNonExemptEncryption")})
    return builds


def classify(builds, metadata):
    """Compare the artifact with ASC's builds: 'upload' or 'published'; refuses collisions."""
    number, version = metadata["buildNumber"], metadata["version"]
    same = [b for b in builds if b["number"] == number]
    other = sorted({b["version"] for b in same if b["version"] != version})
    if other:
        raise ValueError(f"Build number {number} is already used by version {', '.join(other)} in App Store "
                         "Connect; refusing to reuse it for a different upload")
    newer = [b for b in builds if b["number"] and version_key(b["number"]) > version_key(number)]
    newer += [b for b in builds if b["version"] and version_key(b["version"]) > version_key(version)]
    if newer:
        b = newer[0]
        raise ValueError(f"Candidate {version} ({number}) is stale: App Store Connect already has "
                         f"{b['version']} ({b['number']})")
    if same:
        failed = [b["state"] for b in same if b["state"] in ("INVALID", "FAILED")]
        if failed:
            raise ValueError(f"Build {version} ({number}) failed App Store Connect processing ({failed[0]}); "
                             "build a new version instead of reusing this number")
        return "published", same[0]
    return "upload", None


def exact_build(client, app_id, metadata, require_valid=True):
    """The build matching release.json exactly. Never substitutes another build."""
    matches = [b for b in list_builds(client, app_id)
               if b["number"] == metadata["buildNumber"] and b["version"] == metadata["version"]]
    label = f"{metadata['version']} ({metadata['buildNumber']})"
    if len(matches) != 1:
        raise ValueError(f"App Store Connect has {len(matches)} builds {label}; expected exactly the tested one")
    build = matches[0]
    if require_valid and build["state"] != "VALID":
        raise ValueError(f"Build {label} is {build['state']}, not VALID")
    if build["expired"]:
        raise ValueError(f"Build {label} has expired; build and test a new version")
    return build


def review_submissions(client, app_id, states):
    data, _ = client.all("/v1/reviewSubmissions", {
        "filter[app]": app_id, "filter[platform]": "IOS", "filter[state]": ",".join(states),
        "include": "appStoreVersionForReview"})
    return data


def refuse_active_review(client, app_id, allow_version=None):
    """Refuse while a review is pending, unless it is exactly `allow_version` (a retry)."""
    active = review_submissions(client, app_id, ACTIVE_REVIEW)
    others = [s for s in active if not allow_version or related_id(s, "appStoreVersionForReview") != allow_version]
    if others:
        states = ", ".join(sorted({s["attributes"].get("state", "?") for s in others}))
        raise ValueError(f"A review submission is already {states}; nothing was changed. "
                         "Wait for Apple, or resolve it in App Store Connect. A running review is never cancelled.")
    return active


def version_state(item):
    attributes = item["attributes"]
    return attributes.get("appVersionState") or attributes.get("appStoreState")


def ios_versions(client, app_id):
    data, _ = client.all(f"/v1/apps/{app_id}/appStoreVersions", {"filter[platform]": "IOS"})
    return data


# ---------------------------------------------------------------- listings

def read_text(path):
    return path.read_text(encoding="utf-8").strip() if path.is_file() else None


def keyword_bytes(text):
    return len(text.encode("utf-8"))


def check_texts(locale, texts):
    """Raise on any App Store limit or platform-specific wording."""
    problems = []
    for field, limit in LIMITS.items():
        value = texts.get(field)
        if value is not None and len(value) > limit:
            problems.append(f"{locale}/{field}.txt: {len(value)} characters (limit {limit})")
    if texts.get("name") is not None and not texts["name"]:
        problems.append(f"{locale}/name.txt is empty")
    if texts.get("keywords"):
        if keyword_bytes(texts["keywords"]) > KEYWORD_BYTES:
            problems.append(f"{locale}/keywords.txt: {keyword_bytes(texts['keywords'])} bytes (limit {KEYWORD_BYTES})")
    for field, value in texts.items():
        if value and field not in ("privacy-url", "support-url", "marketing-url") and PLATFORM_TERMS.search(value):
            problems.append(f"{locale}/{field}.txt mentions {PLATFORM_TERMS.search(value).group(0)!r}")
    for field in ("privacy-url", "support-url", "marketing-url"):
        if texts.get(field) and not re.fullmatch(r"https://\S+", texts[field]):
            problems.append(f"{locale}/{field}.txt is not an https URL")
    return problems


TEXT_FILES = ("name", "subtitle", "description", "keywords", "promotional-text", "release-notes",
              "privacy-url", "support-url", "marketing-url")


def read_listing(directory):
    return {name: read_text(directory / f"{name}.txt") for name in TEXT_FILES}


def md5(path):
    return hashlib.md5(path.read_bytes()).hexdigest()
