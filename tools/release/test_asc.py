import base64
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import urllib.error
import urllib.parse
from unittest.mock import patch

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import asc  # noqa: E402
import apps  # noqa: E402


def module(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / (name + ".py"))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


state = module("asc-state")
testflight = module("asc-testflight")
submit = module("asc-submit")
listing = module("asc-upload-listing")
bundle_ids = module("asc-bundle-ids")
generator = module("asc-listings-from-play")
validate = module("asc-validate-listings")

try:
    import cryptography  # noqa: F401
    HAVE_CRYPTOGRAPHY = True
except ImportError:
    HAVE_CRYPTOGRAPHY = False


def unb64(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


class Response:
    def __init__(self, value):
        self.value = value

    def __enter__(self):
        return self

    def __exit__(self, *_):
        pass

    def read(self):
        return json.dumps(self.value).encode() if self.value is not None else b""


class FakeASC:
    """Routes urllib requests to in-memory App Store Connect state and records them."""

    def __init__(self):
        self.app = {"type": "apps", "id": "app1", "attributes": {"bundleId": "app.plainoss.speedometer"}}
        self.builds = []  # (id, number, version, processingState, usesNonExemptEncryption)
        self.versions = []
        self.submissions = []
        self.items = {}
        self.attached = {}
        self.groups = []
        self.beta_localizations = []
        self.infos = [{"type": "appInfos", "id": "info1", "attributes": {"state": "PREPARE_FOR_SUBMISSION"}}]
        self.info_localizations = []
        self.version_localizations = []
        self.sets = {}
        self.screenshots = {}
        self.bundle_ids = {}
        self.bundle_capabilities = {}
        self.calls = []
        self.uploads = []

    def build(self, number, version, processing="VALID", encryption=False, id=None):
        self.builds.append((id or f"b{number}", number, version, processing, encryption))

    def version(self, string, state="PREPARE_FOR_SUBMISSION", id=None):
        self.versions.append({"type": "appStoreVersions", "id": id or f"v{string}",
                              "attributes": {"versionString": string, "appVersionState": state, "platform": "IOS"}})

    def submission(self, state, version_id, id=None):
        self.submissions.append({"type": "reviewSubmissions", "id": id or f"s{len(self.submissions)}",
            "attributes": {"state": state, "platform": "IOS"},
            "relationships": {"appStoreVersionForReview": {"data": {"type": "appStoreVersions", "id": version_id}}}})

    def writes(self, method=None):
        return [(m, p, b) for m, p, b in self.calls if m != "GET" and (method is None or m == method)]

    def __call__(self, request, timeout=None):
        url = urllib.parse.urlsplit(request.full_url)
        if url.netloc != "api.appstoreconnect.apple.com":
            assert "Authorization" not in request.headers, "upload URLs must not receive the ASC token"
            self.uploads.append((request.full_url, request.data))
            return Response(None)
        assert request.headers["Authorization"] == "Bearer test-token"
        method, path = request.get_method(), url.path
        query = dict(urllib.parse.parse_qsl(url.query))
        body = json.loads(request.data) if request.data else None
        self.calls.append((method, path, body))
        if method == "GET":
            return Response(self.get(path, query))
        if method == "POST":
            kind = body["data"]["type"] if isinstance(body.get("data"), dict) else "linkage"
            attributes = dict(body["data"].get("attributes") or {}) if kind != "linkage" else {}
            if kind == "bundleIds":
                bid = f"bid-{len(self.bundle_ids) + 1}"
                self.bundle_ids[attributes["identifier"]] = {"type": "bundleIds", "id": bid, "attributes": attributes}
                return Response({"data": self.bundle_ids[attributes["identifier"]]})
            if kind == "bundleIdCapabilities":
                bid_rel = body["data"]["relationships"]["bundleId"]["data"]["id"]
                cap = {"type": "bundleIdCapabilities", "id": f"cap-{len(self.bundle_capabilities.get(bid_rel, [])) + 1}",
                       "attributes": attributes}
                self.bundle_capabilities.setdefault(bid_rel, []).append(cap)
                return Response({"data": cap})
            if kind == "appScreenshots":
                attributes["uploadOperations"] = [
                    {"method": "PUT", "url": "https://upload.example/part1", "offset": 0, "length": 3,
                     "requestHeaders": [{"name": "Content-Type", "value": "image/png"}]},
                    {"method": "PUT", "url": "https://upload.example/part2", "offset": 3,
                     "length": attributes["fileSize"] - 3, "requestHeaders": []}]
            return Response({"data": {"type": kind, "id": f"new-{kind}", "attributes": attributes}})
        return Response(None)

    def get(self, path, query):
        parts = path.strip("/").split("/")[1:]
        if parts == ["apps"]:
            return {"data": [self.app] if query.get("filter[bundleId]") == self.app["attributes"]["bundleId"] else []}
        if parts == ["apps", "app1"]:
            return {"data": self.app}
        if parts == ["builds"]:
            data, included = [], []
            for id, number, version, processing, encryption in self.builds:
                data.append({"type": "builds", "id": id, "attributes": {
                    "version": number, "processingState": processing, "expired": False,
                    "usesNonExemptEncryption": encryption},
                    "relationships": {"preReleaseVersion": {"data": {"type": "preReleaseVersions", "id": "p" + version}}}})
                included.append({"type": "preReleaseVersions", "id": "p" + version, "attributes": {"version": version}})
            # Exercise pagination: one build per page.
            page = int(query.get("page", "0"))
            next_link = (f"https://api.appstoreconnect.apple.com/v1/builds?page={page + 1}"
                         if page + 1 < len(data) else None)
            return {"data": data[page:page + 1], "included": included, "links": {"next": next_link}}
        if parts == ["apps", "app1", "appStoreVersions"]:
            return {"data": self.versions}
        if parts == ["reviewSubmissions"]:
            states = query.get("filter[state]", "").split(",")
            return {"data": [s for s in self.submissions if s["attributes"]["state"] in states]}
        if parts[0] == "reviewSubmissions" and parts[-1] == "items":
            return {"data": self.items.get(parts[1], [])}
        if parts[0] == "appStoreVersions" and parts[-1] == "build":
            build = self.attached.get(parts[1])
            return {"data": {"type": "builds", "id": build} if build else None}
        if parts[0] == "builds" and parts[-1] == "betaBuildLocalizations":
            return {"data": self.beta_localizations}
        if parts == ["apps", "app1", "betaGroups"]:
            return {"data": self.groups}
        if parts == ["apps", "app1", "appInfos"]:
            return {"data": self.infos}
        if parts[0] == "appInfos" and parts[-1] == "appInfoLocalizations":
            return {"data": self.info_localizations}
        if parts[0] == "appStoreVersions" and parts[-1] == "appStoreVersionLocalizations":
            return {"data": self.version_localizations}
        if parts[0] == "appStoreVersionLocalizations" and parts[-1] == "appScreenshotSets":
            return {"data": self.sets.get(parts[1], [])}
        if parts[0] == "appScreenshotSets" and parts[-1] == "appScreenshots":
            return {"data": self.screenshots.get(parts[1], [])}
        if parts == ["bundleIds"]:
            identifier = query.get("filter[identifier]")
            if identifier:
                item = self.bundle_ids.get(identifier)
                return {"data": [item] if item else []}
            return {"data": list(self.bundle_ids.values())}
        if len(parts) == 3 and parts[0] == "bundleIds" and parts[2] == "bundleIdCapabilities":
            return {"data": self.bundle_capabilities.get(parts[1], [])}
        raise AssertionError(f"unexpected GET {path}")


class AscCase(unittest.TestCase):
    app = "speedometer"

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        (self.directory / "Speedometer.ipa").write_bytes(b"tested ipa")
        self.metadata = {"app": self.app, "bundleId": "app.plainoss.speedometer", "version": "1.0.5",
                         "buildNumber": "5", "commit": "commit", "ipa": "Speedometer.ipa",
                         "sha256": hashlib.sha256(b"tested ipa").hexdigest()}
        self.write_metadata()
        self.fake = FakeASC()
        for patcher in [patch.dict(os.environ, {"RELEASE_APP": self.app, "GITHUB_SHA": "commit",
                                                "GITHUB_OUTPUT": "", "GITHUB_STEP_SUMMARY": "",
                                                "ASC_BETA_GROUP": "", "ASC_VERIFY_TIMEOUT": "1800"}),
                        patch.object(asc.urllib.request, "urlopen", self.fake)]:
            patcher.start()
            self.addCleanup(patcher.stop)

    def write_metadata(self, **changes):
        (self.directory / "release.json").write_text(json.dumps({**self.metadata, **changes}))

    def client(self):
        return asc.Client(lambda: "test-token")


class AuthTest(unittest.TestCase):
    @unittest.skipUnless(HAVE_CRYPTOGRAPHY, "cryptography is not installed")
    def test_token_claims_and_es256_signature(self):
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec
        from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature
        key = ec.generate_private_key(ec.SECP256R1())
        pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                serialization.NoEncryption()).decode()
        token = asc.make_token("KEY123", "issuer-uuid", pem, now=1_700_000_000)
        header, claims, signature = token.split(".")
        self.assertEqual(json.loads(unb64(header)), {"alg": "ES256", "kid": "KEY123", "typ": "JWT"})
        self.assertEqual(json.loads(unb64(claims)), {"iss": "issuer-uuid", "iat": 1_700_000_000,
                                                     "exp": 1_700_000_000 + 900, "aud": "appstoreconnect-v1"})
        raw = unb64(signature)
        self.assertEqual(len(raw), 64)
        der = encode_dss_signature(int.from_bytes(raw[:32], "big"), int.from_bytes(raw[32:], "big"))
        key.public_key().verify(der, f"{header}.{claims}".encode(), ec.ECDSA(hashes.SHA256()))

    @unittest.skipUnless(HAVE_CRYPTOGRAPHY, "cryptography is not installed")
    def test_unreadable_key_fails_without_echoing_it(self):
        with self.assertRaises(SystemExit) as raised:
            asc.make_token("KEY", "issuer", "-----BEGIN PRIVATE KEY-----\nc2VjcmV0LWtleQ==\n-----END PRIVATE KEY-----")
        self.assertNotIn("c2VjcmV0", str(raised.exception))

    def test_missing_credentials_fail_clearly(self):
        with patch.dict(os.environ, {"ASC_KEY_ID": "KEY"}, clear=True), self.assertRaises(SystemExit) as raised:
            asc.credentials()
        self.assertIn("ASC_ISSUER_ID", str(raised.exception))
        self.assertIn("ASC_KEY_P8 or ASC_KEY_PATH", str(raised.exception))
        self.assertNotIn("ASC_KEY_ID,", str(raised.exception))

    def test_key_path_is_read(self):
        with tempfile.NamedTemporaryFile("w", suffix=".p8") as key:
            key.write("pem contents")
            key.flush()
            with patch.dict(os.environ, {"ASC_KEY_ID": "K", "ASC_ISSUER_ID": "I", "ASC_KEY_PATH": key.name}, clear=True):
                self.assertEqual(asc.credentials(), ("K", "I", "pem contents"))

    def test_api_errors_show_apple_detail_but_never_the_token(self):
        def fail(request, timeout=None):
            raise urllib.error.HTTPError(request.full_url, 409, "Conflict", {}, io.BytesIO(json.dumps(
                {"errors": [{"code": "ENTITY_ERROR", "detail": "The build is invalid"}]}).encode()))
        with patch.object(asc.urllib.request, "urlopen", fail), self.assertRaises(RuntimeError) as raised:
            asc.Client(lambda: "secret-token").get("/v1/builds", {"filter[app]": "1"})
        self.assertIn("The build is invalid", str(raised.exception))
        self.assertIn("409", str(raised.exception))
        self.assertNotIn("secret-token", str(raised.exception))


class ReleaseCommitTest(AscCase):
    def test_production_checks_the_tested_commit_not_todays_main(self):
        with patch.dict(os.environ, {"GITHUB_SHA": "later-main", "RELEASE_COMMIT": "commit"}):
            asc.load_release(self.directory)
        with patch.dict(os.environ, {"GITHUB_SHA": "commit", "RELEASE_COMMIT": "other"}):
            with self.assertRaisesRegex(ValueError, "commit mismatch"):
                asc.load_release(self.directory)


class StateTest(AscCase):
    def inspect(self, verify=False, **kwargs):
        return state.inspect(self.directory, verify, client=self.client(), **kwargs)

    def test_new_build_needs_upload(self):
        self.fake.build("4", "1.0.4")
        self.assertEqual(self.inspect(), "upload")
        self.assertEqual(self.fake.writes(), [])

    def test_retry_of_same_version_and_build_is_published(self):
        self.fake.build("4", "1.0.4")
        self.fake.build("5", "1.0.5", processing="PROCESSING")
        self.assertEqual(self.inspect(), "published")

    def test_build_number_of_another_version_is_refused(self):
        self.fake.build("5", "1.0.4")
        with self.assertRaisesRegex(ValueError, "already used by version 1.0.4"):
            self.inspect()

    def test_newer_build_or_version_is_stale(self):
        for number, version in [("6", "1.0.4"), ("3", "1.1.0")]:
            with self.subTest(number=number, version=version):
                self.fake.builds = [(f"x{number}", number, version, "VALID", False)]
                with self.assertRaisesRegex(ValueError, "stale"):
                    self.inspect()

    def test_numeric_ordering_of_versions(self):
        self.fake.build("4", "1.0.10")
        self.write_metadata(version="1.0.9")
        with self.assertRaisesRegex(ValueError, "stale"):
            self.inspect()

    def test_failed_build_with_same_number_is_refused(self):
        self.fake.build("5", "1.0.5", processing="INVALID")
        with self.assertRaisesRegex(ValueError, "failed App Store Connect processing"):
            self.inspect()

    def test_tampering_and_wrong_identity_fail_before_network(self):
        cases = [("tamper", {}), ("commit", {"commit": "other"}), ("bundle", {"bundleId": "app.plainoss.tuner"}),
                 ("app", {"app": "guitar-tuner"}), ("number", {"buildNumber": "5a"})]
        for name, changes in cases:
            with self.subTest(case=name):
                self.write_metadata(**changes)
                if name == "tamper":
                    (self.directory / "Speedometer.ipa").write_bytes(b"other bytes")
                with self.assertRaises(ValueError):
                    self.inspect()
                self.assertEqual(self.fake.calls, [])
                (self.directory / "Speedometer.ipa").write_bytes(b"tested ipa")

    def test_verify_polls_until_valid(self):
        polls = []

        def sleep(_):
            polls.append(1)
            self.fake.builds = [("b5", "5", "1.0.5", "VALID" if len(polls) > 1 else "PROCESSING", None)]
        output = self.directory / "output"
        with patch.dict(os.environ, {"GITHUB_OUTPUT": str(output)}):
            self.assertEqual(self.inspect(verify=True, sleep=sleep), "published")
        self.assertEqual(len(polls), 2)
        self.assertEqual(output.read_text(), "state=published\n")

    def test_verify_fails_on_invalid_and_times_out(self):
        self.fake.build("5", "1.0.5", processing="PROCESSING")
        clock = iter(range(0, 10_000, 600))
        with patch.dict(os.environ, {"ASC_VERIFY_TIMEOUT": "1800"}), self.assertRaises(TimeoutError):
            self.inspect(verify=True, sleep=lambda _: None, clock=lambda: next(clock))
        self.fake.builds = [("b5", "5", "1.0.5", "INVALID", None)]
        with self.assertRaisesRegex(ValueError, "INVALID"):
            self.inspect(verify=True, sleep=lambda _: None)

    def test_app_is_found_by_bundle_id(self):
        self.fake.app["attributes"]["bundleId"] = "app.plainoss.other"
        with self.assertRaises(SystemExit):
            self.inspect()


class TestFlightTest(AscCase):
    def setUp(self):
        super().setUp()
        self.fake.build("5", "1.0.5", encryption=None)

    def distribute(self, dry_run=False):
        return testflight.distribute(self.directory, dry_run, client=self.client())

    def test_sets_compliance_notes_and_creates_internal_group(self):
        self.distribute()
        writes = self.fake.writes()
        self.assertEqual(writes[0], ("PATCH", "/v1/builds/b5", {"data": {
            "type": "builds", "id": "b5", "attributes": {"usesNonExemptEncryption": False}}}))
        notes = next(b for m, p, b in writes if p == "/v1/betaBuildLocalizations")
        self.assertEqual(notes["data"]["attributes"]["locale"], "en-US")
        self.assertTrue(notes["data"]["attributes"]["whatsNew"])
        group = next(b for m, p, b in writes if p == "/v1/betaGroups")
        self.assertEqual(group["data"]["attributes"]["name"], "Internal")
        self.assertTrue(group["data"]["attributes"]["isInternalGroup"])
        self.assertIn(("POST", "/v1/betaGroups/new-betaGroups/relationships/builds",
                       {"data": [{"type": "builds", "id": "b5"}]}), writes)

    def test_existing_group_and_answered_compliance_are_reused(self):
        self.fake.builds = [("b5", "5", "1.0.5", "VALID", False)]
        self.fake.groups = [{"type": "betaGroups", "id": "g1", "attributes": {"name": "QA", "isInternalGroup": True}}]
        with patch.dict(os.environ, {"ASC_BETA_GROUP": "QA"}):
            self.distribute()
        paths = [p for _, p, _ in self.fake.writes()]
        self.assertNotIn("/v1/builds/b5", paths)
        self.assertNotIn("/v1/betaGroups", paths)
        self.assertIn("/v1/betaGroups/g1/relationships/builds", paths)

    def test_refuses_unprocessed_and_encrypting_builds(self):
        for build in [("b5", "5", "1.0.5", "PROCESSING", False), ("b5", "5", "1.0.5", "VALID", True)]:
            with self.subTest(build=build):
                self.fake.builds = [build]
                with self.assertRaises(ValueError):
                    self.distribute()
                self.assertEqual(self.fake.writes(), [])

    def test_dry_run_changes_nothing(self):
        self.assertTrue(self.distribute(dry_run=True))
        self.assertEqual(self.fake.writes(), [])


class SubmitTest(AscCase):
    def setUp(self):
        super().setUp()
        self.fake.build("5", "1.0.5")
        self.fake.build("6", "1.0.6")  # a newer TestFlight build must not be substituted
        self.fake.version("1.0.4", "READY_FOR_SALE")
        self.fake.version("1.0.5")

    def submit(self, dry_run=False):
        return submit.submit(self.directory, dry_run, client=self.client())

    def test_attaches_exact_build_and_submits(self):
        self.assertEqual(self.submit(), "submitted")
        writes = self.fake.writes()
        self.assertEqual(writes[0], ("PATCH", "/v1/appStoreVersions/v1.0.5/relationships/build",
                                     {"data": {"type": "builds", "id": "b5"}}))
        self.assertEqual(writes[1][1], "/v1/reviewSubmissions")
        self.assertEqual(writes[1][2]["data"]["attributes"], {"platform": "IOS"})
        item = writes[2][2]["data"]["relationships"]
        self.assertEqual(item["appStoreVersion"]["data"]["id"], "v1.0.5")
        self.assertEqual(item["reviewSubmission"]["data"]["id"], "new-reviewSubmissions")
        self.assertEqual(writes[3], ("PATCH", "/v1/reviewSubmissions/new-reviewSubmissions", {"data": {
            "type": "reviewSubmissions", "id": "new-reviewSubmissions", "attributes": {"submitted": True}}}))

    def test_refuses_while_another_review_is_pending(self):
        for review_state in ("WAITING_FOR_REVIEW", "IN_REVIEW", "UNRESOLVED_ISSUES"):
            with self.subTest(state=review_state):
                self.fake.submissions, self.fake.calls = [], []
                self.fake.submission(review_state, "v1.0.4")
                with self.assertRaisesRegex(ValueError, "never cancelled"):
                    self.submit()
                self.assertEqual(self.fake.writes(), [])

    def test_retry_after_submission_is_a_noop(self):
        self.fake.submission("WAITING_FOR_REVIEW", "v1.0.5")
        self.fake.attached["v1.0.5"] = "b5"
        self.assertEqual(self.submit(), "already-submitted")
        self.assertEqual(self.fake.writes(), [])

    def test_version_in_review_with_another_build_is_refused(self):
        self.fake.submission("IN_REVIEW", "v1.0.5")
        self.fake.attached["v1.0.5"] = "b6"
        with self.assertRaisesRegex(ValueError, "different build"):
            self.submit()

    def test_dry_run_validates_without_writing(self):
        self.assertEqual(self.submit(dry_run=True), "dry-run")
        self.assertEqual(self.fake.writes(), [])

    def test_refuses_unprocessed_missing_or_older_candidates(self):
        cases = {"processing": lambda: setattr(self.fake, "builds", [("b5", "5", "1.0.5", "PROCESSING", False)]),
                 "no build": lambda: setattr(self.fake, "builds", [("b6", "6", "1.0.6", "VALID", False)]),
                 "no version": lambda: setattr(self.fake, "versions", []),
                 "newer live": lambda: self.fake.version("1.1.0", "READY_FOR_SALE")}
        for name, arrange in cases.items():
            with self.subTest(case=name):
                self.setUp()
                arrange()
                with self.assertRaises(ValueError):
                    self.submit()
                self.assertEqual(self.fake.writes(), [])

    def test_interrupted_draft_submission_is_reused(self):
        self.fake.submission("READY_FOR_REVIEW", "v1.0.5", id="draft")
        self.fake.items["draft"] = [{"type": "reviewSubmissionItems", "id": "i1", "relationships": {
            "appStoreVersion": {"data": {"type": "appStoreVersions", "id": "v1.0.5"}}}}]
        self.fake.attached["v1.0.5"] = "b5"
        self.assertEqual(self.submit(), "submitted")
        self.assertEqual([(m, p) for m, p, _ in self.fake.writes()], [("PATCH", "/v1/reviewSubmissions/draft")])

    def test_foreign_draft_submission_stops_the_run(self):
        self.fake.submission("READY_FOR_REVIEW", "v1.0.4", id="draft")
        self.fake.items["draft"] = [{"type": "reviewSubmissionItems", "id": "i1", "relationships": {
            "appStoreVersion": {"data": {"type": "appStoreVersions", "id": "other"}}}}]
        with self.assertRaisesRegex(ValueError, "draft"):
            self.submit()
        self.assertEqual(self.fake.writes(), [])


class ListingTest(AscCase):
    def setUp(self):
        super().setUp()
        self.root = self.directory / "appstore"
        english = self.root / "en-US"
        (english / "screenshots" / "iphone-6.9").mkdir(parents=True)
        for name, text in {"name": "Speedometer", "subtitle": "GPS speed", "description": "Shows your speed.",
                           "keywords": "speed,gps", "release-notes": "Faster.",
                           "privacy-url": "https://example.com/privacy", "support-url": "https://example.com"}.items():
            (english / f"{name}.txt").write_text(text + "\n")
        self.shots = []
        for index in range(2):
            path = english / "screenshots" / "iphone-6.9" / f"0{index}.png"
            path.write_bytes(b"png-%d-bytes" % index)
            self.shots.append(path)
        (self.root / "xx-XX").mkdir()
        patcher = patch.object(asc, "appstore_dir", lambda app=None: self.root)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.fake.version("1.0.4", "READY_FOR_SALE")
        self.fake.version("1.0.5")
        self.fake.version_localizations = [{"type": "appStoreVersionLocalizations", "id": "loc1",
                                            "attributes": {"locale": "en-US", "description": "Old"}}]
        self.fake.sets["loc1"] = [{"type": "appScreenshotSets", "id": "set1",
                                   "attributes": {"screenshotDisplayType": "APP_IPHONE_67"}}]

    def remote_shots(self, checksums):
        self.fake.screenshots["set1"] = [{"type": "appScreenshots", "id": f"shot{i}",
            "attributes": {"sourceFileChecksum": c, "fileName": f"{i}.png"}} for i, c in enumerate(checksums)]

    def upload(self, version=None, dry_run=False):
        return listing.upload(version, dry_run, client=self.client())

    def test_unchanged_screenshots_are_skipped(self):
        self.remote_shots([asc.md5(p) for p in self.shots])
        self.upload()
        paths = [p for _, p, _ in self.fake.writes()]
        self.assertFalse(any("appScreenshot" in p for p in paths))
        self.assertEqual(self.fake.uploads, [])
        update = next(b for m, p, b in self.fake.writes() if p == "/v1/appStoreVersionLocalizations/loc1")
        self.assertEqual(update["data"]["attributes"]["description"], "Shows your speed.")
        self.assertEqual(update["data"]["attributes"]["whatsNew"], "Faster.")

    def test_changed_screenshots_replace_the_set(self):
        self.remote_shots([asc.md5(self.shots[0]), "stale"])
        self.upload()
        writes = self.fake.writes()
        self.assertEqual([p for m, p, _ in writes if m == "DELETE"], ["/v1/appScreenshots/shot0", "/v1/appScreenshots/shot1"])
        commits = [b["data"]["attributes"] for m, p, b in writes if m == "PATCH" and p.startswith("/v1/appScreenshots/")]
        self.assertEqual(commits, [{"uploaded": True, "sourceFileChecksum": asc.md5(p)} for p in self.shots])
        self.assertEqual(b"".join(data for _, data in self.fake.uploads[:2]), self.shots[0].read_bytes())

    def test_first_version_gets_no_whats_new(self):
        self.fake.versions = self.fake.versions[1:]
        self.remote_shots([asc.md5(p) for p in self.shots])
        self.upload()
        update = next(b for m, p, b in self.fake.writes() if p == "/v1/appStoreVersionLocalizations/loc1")
        self.assertNotIn("whatsNew", update["data"]["attributes"])

    def test_version_is_never_invented_or_renamed(self):
        with self.assertRaisesRegex(ValueError, "not 1.0.6"):
            self.upload("1.0.6")
        self.fake.versions = self.fake.versions[:1]
        with self.assertRaisesRegex(ValueError, "--version"):
            self.upload()
        with self.assertRaisesRegex(ValueError, "must be higher"):
            self.upload("1.0.4")
        self.assertEqual(self.fake.writes(), [])

    def test_creates_missing_version_when_asked(self):
        self.fake.versions = self.fake.versions[:1]
        self.fake.version_localizations = []
        self.upload("1.0.5")
        created = self.fake.writes()[0]
        self.assertEqual(created[1], "/v1/appStoreVersions")
        self.assertEqual(created[2]["data"]["attributes"], {"platform": "IOS", "versionString": "1.0.5"})

    def test_refuses_while_review_is_pending(self):
        self.fake.submission("IN_REVIEW", "v1.0.4")
        with self.assertRaisesRegex(ValueError, "never cancelled"):
            self.upload()
        self.assertEqual(self.fake.writes(), [])

    def test_dry_run_changes_nothing(self):
        self.assertTrue(self.upload(dry_run=True))
        self.assertEqual(self.fake.writes(), [])
        self.assertEqual(self.fake.uploads, [])

    def test_invalid_text_stops_before_network(self):
        for name, text in [("name", "x" * 31), ("description", "Works on Android phones."),
                           ("keywords", "ä" * 51), ("privacy-url", "TODO: privacy policy")]:
            with self.subTest(field=name):
                path = self.root / "en-US" / f"{name}.txt"
                original = path.read_text() if path.exists() else None
                path.write_text(text)
                with self.assertRaises(SystemExit):
                    self.upload()
                self.assertEqual(self.fake.calls, [])
                path.write_text(original) if original is not None else path.unlink()


class LocaleTest(unittest.TestCase):
    def test_every_mapped_locale_is_supported(self):
        for play, store in asc.PLAY_TO_ASC.items():
            self.assertIn(store, asc.ASC_LOCALES, play)
        self.assertEqual(asc.PLAY_TO_ASC["es-419"], "es-MX")
        self.assertEqual(asc.PLAY_TO_ASC["zh-CN"], "zh-Hans")
        self.assertEqual(asc.PLAY_TO_ASC["zh-TW"], "zh-Hant")
        self.assertEqual(asc.PLAY_TO_ASC["ur"], "ur-PK")
        self.assertEqual(asc.PLAY_TO_ASC["hi-IN"], "hi")

    def test_every_play_locale_in_the_repository_is_mapped(self):
        for name, app in apps.IOS.items():
            listings = asc.ROOT / app["project"] / "androidApp/src/main/play/listings"
            for directory in listings.iterdir() if listings.is_dir() else []:
                self.assertIn(directory.name, asc.PLAY_TO_ASC, f"{name}: {directory.name}")

    def test_limits(self):
        ok = {"name": "x" * 30, "subtitle": "x" * 30, "promotional-text": "x" * 170,
              "description": "x" * 4000, "keywords": "a" * 100}
        self.assertEqual(asc.check_texts("en-US", ok), [])
        for field, value in [("name", "x" * 31), ("subtitle", "x" * 31), ("promotional-text", "x" * 171),
                             ("description", "x" * 4001), ("keywords", "é" * 51)]:
            with self.subTest(field=field):
                self.assertEqual(len(asc.check_texts("en-US", {**ok, field: value})), 1)

    def test_subtitle_is_never_truncated(self):
        self.assertEqual(generator.subtitle_for("Simple AR measuring. Free and open source.", "AR Ruler"),
                         "Simple AR measuring")
        self.assertIsNone(generator.subtitle_for("Floating speedometer over your maps, HUD and alert.", "X"))
        self.assertEqual(generator.subtitle_for("ギター用チューナー。無料。", "Tuner"), "ギター用チューナー")

    def test_keywords_fit_skip_name_and_negations(self):
        keywords, _ = generator.keywords_for("Guitar and ukulele tuner. Free, offline, no ads.",
                                             "Plain Tuner", "Guitar tuner")
        self.assertEqual(keywords, "ukulele,free,offline")
        keywords, dropped = generator.keywords_for(" ".join(f"word{i:03d}" for i in range(40)), "N", None)
        self.assertLessEqual(len(keywords.encode()), 100)
        self.assertTrue(dropped)

    def test_checked_in_listings_are_valid(self):
        # Limits, banned Android/Google wording, required fields and keyword rules.
        for name, app in apps.IOS.items():
            with self.subTest(app=name):
                self.assertEqual(validate.problems_for(app), [])

    def test_missing_appstore_dir_only_allowed_when_unconfigured(self):
        with tempfile.TemporaryDirectory() as temp:
            missing_dir = Path(temp) / "missing"
            with patch.object(asc, "appstore_dir", lambda app=None: missing_dir):
                self.assertEqual(validate.problems_for({"project": "x", "hasAppstoreListing": False}), [])
                self.assertTrue(validate.problems_for({"project": "x"}))

    def test_validator_catches_banned_words_and_name_keywords(self):
        with tempfile.TemporaryDirectory() as temp:
            english = Path(temp) / "en-US"
            english.mkdir()
            for field, text in {"name": "Sun Tracker", "subtitle": "Sunrise", "description": "Uses Google Maps.",
                                "keywords": "sun,dawn", "promotional-text": "x", "release-notes": "x",
                                "privacy-url": "https://e.com", "support-url": "https://e.com"}.items():
                (english / f"{field}.txt").write_text(text)
            with patch.object(asc, "appstore_dir", lambda app=None: Path(temp)):
                problems = validate.problems_for(apps.IOS["sun-tracker"])
        self.assertEqual(len(problems), 2, problems)
        self.assertTrue(any("Google Maps" in p for p in problems))
        self.assertTrue(any("repeats the app name: sun" in p for p in problems))

    def test_generator_keeps_hand_edited_files(self):
        with tempfile.TemporaryDirectory() as temp:
            subtitle = Path(temp) / "en-US" / "subtitle.txt"
            subtitle.parent.mkdir()
            subtitle.write_text("Hand written\n")
            with patch.object(asc, "appstore_dir", lambda app=None: Path(temp)):
                report = {}
                generator.generate("guitar-tuner", report)
                self.assertEqual(subtitle.read_text(), "Hand written\n")
                self.assertTrue((Path(temp) / "en-US" / "description.txt").is_file())
                generator.generate("guitar-tuner", {}, force=True)
                self.assertNotEqual(subtitle.read_text(), "Hand written\n")


class IosConfigTest(unittest.TestCase):
    def test_every_ios_app_points_at_real_files(self):
        for name, app in apps.IOS.items():
            with self.subTest(app=name):
                project = asc.ROOT / app["project"]
                if app.get("needsXcodegen"):
                    self.assertTrue((project / "iosApp/project.yml").is_file())
                else:
                    self.assertTrue((project / app["xcodeProject"]).is_dir())
                if app.get("preBuildScript"):
                    self.assertTrue((project / app["preBuildScript"]).is_file())
                self.assertIn(f"PRODUCT_BUNDLE_IDENTIFIER: {app['bundleId']}", (project / "iosApp/project.yml").read_text())
                self.assertTrue(app["bundleId"].startswith("app.plainoss."))
                if name in apps.APPS:
                    self.assertEqual(app["versionPrefix"], apps.APPS[name]["versionPrefix"])

    def test_ios_selection_requires_release_app(self):
        with patch.dict(os.environ, {}, clear=True), self.assertRaises(ValueError):
            apps.ios_current()
        with patch.dict(os.environ, {"RELEASE_APP": "sun-tracker"}):
            self.assertEqual(apps.ios_current()["bundleId"], "app.plainoss.suntracker")

    def test_cli_prints_ios_fields(self):
        result = subprocess.run([sys.executable, str(HERE / "apps.py"), "--ios", "scheme"], capture_output=True,
                                text=True, env={**os.environ, "RELEASE_APP": "guitar-tuner"}, check=True)
        self.assertEqual(result.stdout, "PlainTuner\n")
        result = subprocess.run([sys.executable, str(HERE / "apps.py"), "--ios", "ascApp"], capture_output=True,
                                text=True, env={**os.environ, "RELEASE_APP": "guitar-tuner"}, check=True)
        self.assertEqual(result.stdout, "\n")


class BundleIdsTest(unittest.TestCase):
    def test_registers_missing_ios_bundle_ids_and_capabilities(self):
        fake = FakeASC()
        with patch.object(asc.urllib.request, "urlopen", fake):
            created = bundle_ids.register(client=asc.Client(lambda: "test-token"))
        self.assertEqual(
            set(created),
            set(apps.IOS) | {"app.plainoss.babymonitor.LiveActivity"},
        )
        bid_posts = [b["data"]["attributes"] for m, p, b in fake.writes("POST") if p == "/v1/bundleIds"]
        expected_ids = {a["bundleId"] for a in apps.IOS.values()} | {"app.plainoss.babymonitor.LiveActivity"}
        self.assertEqual({b["identifier"] for b in bid_posts}, expected_ids)
        self.assertTrue(all(b["platform"] == "IOS" for b in bid_posts))

        cap_posts = [b for m, p, b in fake.writes("POST") if p == "/v1/bundleIdCapabilities"]
        bm_id = fake.bundle_ids["app.plainoss.babymonitor"]["id"]
        self.assertEqual(
            {c["data"]["attributes"]["capabilityType"] for c in cap_posts},
            {"PUSH_NOTIFICATIONS", "ASSOCIATED_DOMAINS", "USERNOTIFICATIONS_TIMESENSITIVE"},
        )
        self.assertTrue(all(c["data"]["relationships"]["bundleId"]["data"]["id"] == bm_id for c in cap_posts))

        # Second run is an idempotent no-op.
        before = len(fake.writes())
        with patch.object(asc.urllib.request, "urlopen", fake):
            again = bundle_ids.register(client=asc.Client(lambda: "test-token"))
        self.assertEqual(again, [])
        self.assertEqual(len(fake.writes()), before)

    def test_dry_run_registers_nothing(self):
        fake = FakeASC()
        with patch.object(asc.urllib.request, "urlopen", fake):
            bundle_ids.register(dry_run=True, client=asc.Client(lambda: "test-token"))
        self.assertEqual(fake.writes(), [])


if __name__ == "__main__":
    unittest.main()
