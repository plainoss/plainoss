#!/usr/bin/env python3
"""Push an app's App Store listing (text and screenshots) to its editable App Store version.

Usage: asc-upload-listing.py [--dry-run] [--version X]

Reads <project>/iosApp/appstore/<asc-locale>/ for RELEASE_APP:
  name.txt, subtitle.txt, privacy-url.txt          -> app info localization
  description.txt, keywords.txt, promotional-text.txt, release-notes.txt (What's New, not
  sent for the first version), support-url.txt, marketing-url.txt
                                                  -> App Store version localization
  screenshots/iphone-6.9/*.png, screenshots/ipad-13/*.png (sorted by file name)
                                                  -> screenshot sets APP_IPHONE_67 and
                                                     APP_IPAD_PRO_3GEN_129

The editable version (PREPARE_FOR_SUBMISSION or rejected) is used. When there is none,
--version is required and the version is created; a version string is never changed or
invented. --version must match an existing editable version. Every file is validated
(limits, https URLs, no Android/Google Play wording) before anything is sent. Locales App
Store Connect does not support are skipped with a warning. A screenshot set is replaced
only when its files' MD5 checksums differ from what ASC has. Nothing changes while a review
is pending. --dry-run reads ASC and prints the changes without making them.
"""

import argparse
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import asc  # noqa: E402

INFO_FIELDS = {"name": "name", "subtitle": "subtitle", "privacy-url": "privacyPolicyUrl"}
VERSION_FIELDS = {"description": "description", "keywords": "keywords", "promotional-text": "promotionalText",
                  "release-notes": "whatsNew", "support-url": "supportUrl", "marketing-url": "marketingUrl"}


def local_content(root):
    if not root.is_dir():
        raise SystemExit(f"No App Store listing at {root}; run asc-listings-from-play.py first")
    content, problems = {}, []
    for directory in sorted(p for p in root.iterdir() if p.is_dir()):
        locale = directory.name
        if locale not in asc.ASC_LOCALES:
            print(f"warning: skipping {locale}: App Store Connect does not support this locale")
            continue
        texts = asc.read_listing(directory)
        problems += asc.check_texts(locale, texts)
        shots = {}
        for folder, display in asc.SCREENSHOT_TYPES.items():
            files = sorted(p for p in (directory / "screenshots" / folder).glob("*")
                           if p.suffix.lower() in (".png", ".jpg", ".jpeg"))
            if len(files) > 10:
                problems.append(f"{locale}/screenshots/{folder}: {len(files)} files (limit 10)")
            if files:
                shots[display] = files
        content[locale] = (texts, shots)
    if "en-US" not in content:
        problems.append("en-US listing is missing")
    if problems:
        raise SystemExit("Listing problems, nothing was sent:\n  " + "\n  ".join(problems))
    return content


def pick_version(client, app_id, requested):
    versions = asc.ios_versions(client, app_id)
    editable = [v for v in versions if asc.version_state(v) in asc.EDITABLE_VERSION]
    if len(editable) > 1:
        raise ValueError("More than one editable App Store version; inspect App Store Connect")
    if editable:
        current = editable[0]["attributes"]["versionString"]
        if requested and requested != current:
            raise ValueError(f"The editable App Store version is {current}, not {requested}; "
                             "refusing to rename or replace it")
        return editable[0], len(versions) == 1
    if not requested:
        raise ValueError("No editable App Store version exists; pass --version X to create one")
    asc.version_key(requested)
    for v in versions:
        other = v["attributes"]["versionString"]
        if asc.version_key(other) >= asc.version_key(requested):
            raise ValueError(f"App Store version {other} already exists; {requested} must be higher")
    return None, not versions


class Plan:
    def __init__(self, client, dry_run):
        self.client, self.dry_run, self.changes = client, dry_run, []

    def call(self, description, method, path, body=None):
        self.changes.append(description)
        print(("dry run, would " if self.dry_run else "") + description)
        if self.dry_run:
            return {"data": {"id": f"(new {path.rsplit('/', 1)[-1]})", "attributes": {}}}
        return self.client.call(method, path, body)


def sync_localizations(plan, kind, parent_kind, parent_id, existing, content, fields, skip=()):
    by_locale = {item["attributes"]["locale"]: item for item in existing}
    ids = {}
    for locale, (texts, _) in content.items():
        wanted = {api: texts[name] for name, api in fields.items() if texts.get(name) is not None and name not in skip}
        item = by_locale.get(locale)
        if item is None:
            if "name" in fields and not wanted.get("name"):
                continue
            created = plan.call(f"create {kind} {locale}", "POST", f"/v1/{kind}", asc.resource(
                kind, {"locale": locale, **wanted}, {parent_kind.rstrip("s"): (parent_kind, parent_id)}))
            ids[locale] = created["data"]["id"]
            continue
        ids[locale] = item["id"]
        changed = {k: v for k, v in wanted.items() if (item["attributes"].get(k) or "") != v}
        if changed:
            plan.call(f"update {kind} {locale}: {', '.join(sorted(changed))}", "PATCH",
                      f"/v1/{kind}/{item['id']}", asc.resource(kind, changed, id=item["id"]))
    return ids


def sync_screenshots(plan, client, localization_id, locale, shots):
    existing = {}
    if not localization_id.startswith("(new"):
        sets, _ = client.all(f"/v1/appStoreVersionLocalizations/{localization_id}/appScreenshotSets")
        existing = {s["attributes"]["screenshotDisplayType"]: s for s in sets}
    for display, files in shots.items():
        local = [asc.md5(f) for f in files]
        current_set = existing.get(display)
        remote = []
        if current_set:
            remote, _ = client.all(f"/v1/appScreenshotSets/{current_set['id']}/appScreenshots")
            if [s["attributes"].get("sourceFileChecksum") for s in remote] == local:
                print(f"{locale} {display}: {len(files)} screenshots unchanged")
                continue
        else:
            current_set = plan.call(f"create screenshot set {locale} {display}", "POST", "/v1/appScreenshotSets",
                asc.resource("appScreenshotSets", {"screenshotDisplayType": display},
                             {"appStoreVersionLocalization": ("appStoreVersionLocalizations", localization_id)}))["data"]
        for old in remote:
            plan.call(f"delete screenshot {locale} {display} {old['attributes'].get('fileName')}",
                      "DELETE", f"/v1/appScreenshots/{old['id']}")
        for path, checksum in zip(files, local):
            data = path.read_bytes()
            reserved = plan.call(f"upload screenshot {locale} {display} {path.name}", "POST", "/v1/appScreenshots",
                asc.resource("appScreenshots", {"fileName": path.name, "fileSize": len(data)},
                             {"appScreenshotSet": ("appScreenshotSets", current_set["id"])}))["data"]
            if plan.dry_run:
                continue
            for operation in reserved["attributes"].get("uploadOperations") or []:
                start = operation["offset"]
                client.upload_part(operation, data[start:start + operation["length"]])
            client.call("PATCH", f"/v1/appScreenshots/{reserved['id']}", asc.resource(
                "appScreenshots", {"uploaded": True, "sourceFileChecksum": checksum}, id=reserved["id"]))


def upload(requested_version=None, dry_run=False, client=None):
    content = local_content(asc.appstore_dir())
    client = client or asc.Client()
    plan = Plan(client, dry_run)
    app_id = asc.find_app(client)["id"]
    asc.refuse_active_review(client, app_id)

    version, first = pick_version(client, app_id, requested_version)
    if version is None:
        version = plan.call(f"create App Store version {requested_version}", "POST", "/v1/appStoreVersions",
            asc.resource("appStoreVersions", {"platform": "IOS", "versionString": requested_version},
                         {"app": ("apps", app_id)}))["data"]
    print(f"App Store version {version['attributes'].get('versionString', requested_version)}"
          f"{' (first version: no What’s New)' if first else ''}")

    infos, _ = client.all(f"/v1/apps/{app_id}/appInfos")
    editable_info = [i for i in infos if (i["attributes"].get("state") or i["attributes"].get("appStoreState"))
                     in asc.EDITABLE_INFO]
    if editable_info:
        info = editable_info[0]
        existing, _ = client.all(f"/v1/appInfos/{info['id']}/appInfoLocalizations")
        sync_localizations(plan, "appInfoLocalizations", "appInfos", info["id"], existing, content, INFO_FIELDS)
    else:
        # ASC opens a new editable app info together with a new version.
        print("warning: no editable app info; name, subtitle and privacy URL were left unchanged")

    existing = []
    if not version["id"].startswith("(new"):
        existing, _ = client.all(f"/v1/appStoreVersions/{version['id']}/appStoreVersionLocalizations")
    ids = sync_localizations(plan, "appStoreVersionLocalizations", "appStoreVersions", version["id"], existing,
                             content, VERSION_FIELDS, skip=("release-notes",) if first else ())
    for locale, (_, shots) in content.items():
        if shots and locale in ids:
            sync_screenshots(plan, client, ids[locale], locale, shots)
    print(f"{len(plan.changes)} change(s) {'planned' if dry_run else 'made'}")
    return plan.changes


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--version", help="App Store version string to create or check, e.g. 1.0.3")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    upload(args.version, args.dry_run)
