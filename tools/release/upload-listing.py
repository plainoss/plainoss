#!/usr/bin/env python3
"""Push an app's Play store listing (text and graphics), optionally with a first bundle.

Uses the files under <project>/androidApp/src/main/play/ for RELEASE_APP:
  listings/<locale>/{title,short-description,full-description}.txt
  listings/<locale>/graphics/{icon,feature-graphic,phone-screenshots}/*.png
  release-notes/<locale>/<notes file>   (only with --bundle)

Locales without their own graphics use Play's fallback to the default language.
With --bundle, the AAB is uploaded and put on the internal track as a draft release
(the only status Play accepts while the app itself is still a draft).

Authentication: PLAY_ACCESS_TOKEN, or --key <service-account.json> (needs google-auth).
The commit uses ERROR_IF_IN_REVIEW, so it never cancels a running review. Nothing is
committed with --dry-run; the edit is validated and then deleted.
"""

import argparse
import json
import os
from pathlib import Path
import sys
import time
import urllib.error
import urllib.request

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
IMAGES = {"icon": "icon", "feature-graphic": "featureGraphic", "phone-screenshots": "phoneScreenshots"}
LIMITS = {"title.txt": 30, "short-description.txt": 80, "full-description.txt": 4000}


def token(key):
    if os.environ.get("PLAY_ACCESS_TOKEN"):
        return os.environ["PLAY_ACCESS_TOKEN"]
    if not key:
        raise SystemExit("Set PLAY_ACCESS_TOKEN or pass --key")
    from google.auth.transport.requests import Request
    from google.oauth2 import service_account
    creds = service_account.Credentials.from_service_account_file(
        key, scopes=["https://www.googleapis.com/auth/androidpublisher"])
    creds.refresh(Request())
    return creds.token


class Play:
    def __init__(self, bearer):
        self.bearer = bearer
        self.base = apps.api_base()
        self.upload = self.base.replace("/androidpublisher/v3/", "/upload/androidpublisher/v3/")

    def call(self, method, path, body=None, data=None, content_type="application/json", upload=False,
             sleep=time.sleep):
        for attempt in range(6):
            try:
                return self._call(method, path, body, data, content_type, upload)
            except RuntimeError as error:
                if "failed (5" not in str(error) or attempt == 5:
                    raise
                sleep(2 * (attempt + 1))

    def _call(self, method, path, body=None, data=None, content_type="application/json", upload=False):
        url = (self.upload if upload else self.base) + path
        payload = data if data is not None else (json.dumps(body).encode() if body is not None else None)
        request = urllib.request.Request(url, method=method, data=payload, headers={
            "Authorization": "Bearer " + self.bearer, "Content-Type": content_type})
        try:
            with urllib.request.urlopen(request, timeout=300) as response:
                text = response.read()
                return json.loads(text) if text else {}
        except urllib.error.HTTPError as error:
            raise RuntimeError(f"{method} {path.split('?')[0]} failed ({error.code}): {error.read().decode()[:600]}") from None


def listings(play_dir):
    result = {}
    for directory in sorted(p for p in (play_dir / "listings").iterdir() if p.is_dir()):
        texts = {}
        for name, limit in LIMITS.items():
            text = (directory / name).read_text(encoding="utf-8").strip()
            if not text or len(text) > limit:
                raise ValueError(f"{directory.name}/{name}: {len(text)} characters (limit {limit})")
            texts[name] = text
        graphics = {kind: sorted((directory / "graphics" / folder).glob("*.png"))
                    for folder, kind in IMAGES.items() if (directory / "graphics" / folder).is_dir()}
        result[directory.name] = (texts, graphics)
    return result


def notes(play_dir, name):
    found = []
    for directory in sorted(p for p in (play_dir / "release-notes").iterdir() if p.is_dir()):
        text = (directory / name).read_text(encoding="utf-8").strip()
        if not text or len(text) > 500:
            raise ValueError(f"release-notes/{directory.name}/{name}: 1–500 characters required")
        found.append({"language": directory.name, "text": text})
    return found


def ensure_production_not_in_review(play):
    production = play.call("GET", "/tracks/production/releases").get("releases", [])
    busy = [r.get("releaseLifecycleState") for r in production
            if r.get("releaseLifecycleState") in (
                "RELEASE_LIFECYCLE_STATE_IN_REVIEW",
                "RELEASE_LIFECYCLE_STATE_NOT_SENT_FOR_REVIEW",
            )]
    if busy:
        raise SystemExit(f"Production review is active ({busy[0]}); nothing was changed. Retry after Google finishes.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--key", help="service-account JSON key (otherwise PLAY_ACCESS_TOKEN)")
    parser.add_argument("--bundle", type=Path, help="AAB to upload as a draft internal release")
    parser.add_argument("--dry-run", action="store_true", help="validate the edit, then discard it")
    args = parser.parse_args()
    app = apps.current()
    play_dir = ROOT / app["project"] / "androidApp/src/main/play"
    content = listings(play_dir)
    release_notes = notes(play_dir, app["notes"]) if args.bundle else None
    play = Play(token(args.key))

    ensure_production_not_in_review(play)

    edit = play.call("POST", "/edits", {})["id"]
    committed = False
    try:
        details = play.call("GET", f"/edits/{edit}/details")
        default = details.get("defaultLanguage", "en-US")
        expected = (play_dir / "default-language.txt").read_text().strip()
        if default != expected:
            play.call("PATCH", f"/edits/{edit}/details", {"defaultLanguage": expected})
        for locale, (texts, graphics) in content.items():
            play.call("PUT", f"/edits/{edit}/listings/{locale}", {
                "language": locale, "title": texts["title.txt"],
                "shortDescription": texts["short-description.txt"],
                "fullDescription": texts["full-description.txt"]})
            for kind, files in graphics.items():
                play.call("DELETE", f"/edits/{edit}/listings/{locale}/{kind}")
                for image in files:
                    play.call("POST", f"/edits/{edit}/listings/{locale}/{kind}?uploadType=media",
                              data=image.read_bytes(), content_type="image/png", upload=True)
            shots = len(graphics.get("phoneScreenshots", []))
            print(f"{locale}: listing" + (f", {shots} screenshots" if shots else "") +
                  (", icon and feature graphic" if "icon" in graphics else ""))
        if args.bundle:
            uploaded = play.call("POST", f"/edits/{edit}/bundles?uploadType=media",
                                 data=args.bundle.read_bytes(), content_type="application/octet-stream", upload=True)
            code = uploaded["versionCode"]
            play.call("PUT", f"/edits/{edit}/tracks/internal", {"track": "internal", "releases": [{
                "versionCodes": [str(code)], "status": "draft", "releaseNotes": release_notes}]})
            print(f"bundle {code} (sha256 {uploaded.get('sha256')}) as a draft internal release")
        play.call("POST", f"/edits/{edit}:validate")
        if args.dry_run:
            print("dry run: edit validated and discarded")
            return
        play.call("POST", f"/edits/{edit}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW")
        committed = True
        print(f"committed edit {edit}")
    finally:
        if not committed:
            try:
                play.call("DELETE", f"/edits/{edit}")
            except Exception as error:  # keep the original error visible
                print(f"edit cleanup failed: {error}")


if __name__ == "__main__":
    main()
