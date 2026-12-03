#!/usr/bin/env python3
"""Make a processed build available in TestFlight.

Usage: asc-testflight.py <dir> [--dry-run]

Finds exactly the build described by <dir>/release.json (it must be VALID), then:
  - export compliance: sets usesNonExemptEncryption=false when the build left it unset
    (Info.plist ITSAppUsesNonExemptEncryption=NO normally answers it already); a build that
    declares non-exempt encryption is refused, since that needs a documented answer in ASC;
  - "What to Test": the en-US text from iosApp/appstore/en-US/release-notes.txt;
  - adds the build to the beta group ASC_BETA_GROUP (default "Internal"), creating that
    group as an internal group when it does not exist.
Every step is idempotent, so a rerun is safe. --dry-run only reads and reports.
"""

import argparse
import os
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import asc  # noqa: E402


def what_to_test():
    text = asc.read_text(asc.appstore_dir() / "en-US" / "release-notes.txt")
    if not text:
        raise ValueError("iosApp/appstore/en-US/release-notes.txt is missing or empty")
    if len(text) > 4000:
        raise ValueError("What to Test text is longer than 4000 characters")
    return text


def distribute(directory, dry_run=False, client=None):
    metadata = asc.load_release(directory)
    notes = what_to_test()
    group_name = os.environ.get("ASC_BETA_GROUP") or "Internal"
    client = client or asc.Client()
    app_id = asc.find_app(client)["id"]
    build = asc.exact_build(client, app_id, metadata)
    label = f"{metadata['version']} ({metadata['buildNumber']})"
    actions = []

    if build["encryption"] is True:
        raise ValueError(f"Build {label} declares non-exempt encryption; answer export compliance in "
                         "App Store Connect, or set ITSAppUsesNonExemptEncryption=NO if that is correct")
    if build["encryption"] is None:
        actions.append("set usesNonExemptEncryption=false")
        if not dry_run:
            client.call("PATCH", f"/v1/builds/{build['id']}", asc.resource(
                "builds", {"usesNonExemptEncryption": False}, id=build["id"]))

    localizations, _ = client.all(f"/v1/builds/{build['id']}/betaBuildLocalizations")
    english = next((loc for loc in localizations if loc["attributes"].get("locale") == "en-US"), None)
    if english is None:
        actions.append("create What to Test (en-US)")
        if not dry_run:
            client.call("POST", "/v1/betaBuildLocalizations", asc.resource(
                "betaBuildLocalizations", {"locale": "en-US", "whatsNew": notes},
                {"build": ("builds", build["id"])}))
    elif (english["attributes"].get("whatsNew") or "").strip() != notes:
        actions.append("update What to Test (en-US)")
        if not dry_run:
            client.call("PATCH", f"/v1/betaBuildLocalizations/{english['id']}", asc.resource(
                "betaBuildLocalizations", {"whatsNew": notes}, id=english["id"]))

    groups, _ = client.all(f"/v1/apps/{app_id}/betaGroups")
    group = next((g for g in groups if g["attributes"].get("name") == group_name), None)
    if group is None:
        actions.append(f"create internal beta group {group_name!r}")
        if not dry_run:
            group = client.call("POST", "/v1/betaGroups", asc.resource(
                "betaGroups", {"name": group_name, "isInternalGroup": True, "hasAccessToAllBuilds": False},
                {"app": ("apps", app_id)}))["data"]
    if group is not None and not group["attributes"].get("isInternalGroup"):
        print(f"Note: {group_name!r} is an external group; Apple's beta review applies before testers get it")
    if group is not None and group["attributes"].get("hasAccessToAllBuilds"):
        print(f"{group_name!r} already receives every build")
    else:
        actions.append(f"add build to {group_name!r}")
        if not dry_run:
            # Adding a build that is already in the group is a no-op for ASC.
            client.call("POST", f"/v1/betaGroups/{group['id']}/relationships/builds",
                        {"data": [{"type": "builds", "id": build["id"]}]})

    prefix = "dry run, would " if dry_run else ""
    for action in actions:
        print(f"{prefix}{action}")
    print(f"TestFlight build {label}: {'checked' if dry_run else 'available'} in {group_name!r}")
    asc.write_output(build_id=build["id"])
    return actions


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    distribute(args.directory, args.dry_run)
