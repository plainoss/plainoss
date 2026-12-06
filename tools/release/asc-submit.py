#!/usr/bin/env python3
"""Submit an already-tested build for App Store review, without uploading or rebuilding.

Usage: asc-submit.py <dir> [--dry-run]

<dir>/release.json names the exact build that was tested in TestFlight. It must be VALID in
App Store Connect under the same version and build number; another build is never
substituted. The App Store version with the same version string must already exist and be
editable (asc-upload-listing.py --version <version> creates it with its listing).

Refuses while any review submission of the app is WAITING_FOR_REVIEW, IN_REVIEW or
UNRESOLVED_ISSUES: a running review is never cancelled or raced. If that submission is this
exact version and build, the run is a successful no-op (already-submitted), so a rerun after
a timeout is safe. Otherwise the build is attached to the version, a review submission with
that version as its item is created and submitted. --dry-run validates and changes nothing.
Writes state=submitted|already-submitted|dry-run to $GITHUB_OUTPUT.
"""

import argparse
import os
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402
import asc  # noqa: E402

LIVE = ("READY_FOR_SALE", "READY_FOR_DISTRIBUTION", "PENDING_DEVELOPER_RELEASE",
        "PENDING_APPLE_RELEASE", "PROCESSING_FOR_APP_STORE", "PROCESSING_FOR_DISTRIBUTION", "ACCEPTED")


def attached_build(client, version_id):
    return (client.get(f"/v1/appStoreVersions/{version_id}/build").get("data") or {}).get("id")


def submit(directory, dry_run=False, client=None):
    metadata = asc.load_release(directory)
    label = f"{metadata['version']} ({metadata['buildNumber']})"
    client = client or asc.Client()
    app_id = asc.find_app(client)["id"]
    build = asc.exact_build(client, app_id, metadata)

    versions = asc.ios_versions(client, app_id)
    for item in versions:
        other = item["attributes"].get("versionString")
        if asc.version_state(item) in LIVE and asc.version_key(other) > asc.version_key(metadata["version"]):
            raise ValueError(f"App Store already has newer version {other}; refusing a downgrade")
    matching = [v for v in versions if v["attributes"].get("versionString") == metadata["version"]]
    if len(matching) != 1:
        raise ValueError(f"Expected one App Store version {metadata['version']}, found {len(matching)}. "
                         f"Create it with: RELEASE_APP={apps.ios_name()} python3 tools/release/"
                         f"asc-upload-listing.py --version {metadata['version']}")
    version = matching[0]

    active = asc.review_submissions(client, app_id, asc.ACTIVE_REVIEW)
    ours = [s for s in active if asc.related_id(s, "appStoreVersionForReview") == version["id"]]
    if ours and len(ours) == len(active):
        if attached_build(client, version["id"]) != build["id"]:
            raise ValueError(f"Version {metadata['version']} is in review with a different build; "
                             "inspect App Store Connect")
        state = "already-submitted"
        print(f"App Store version {label}: already submitted ({ours[0]['attributes'].get('state')})")
        asc.write_output(state=state)
        return state
    asc.refuse_active_review(client, app_id)

    if asc.version_state(version) not in asc.EDITABLE_VERSION:
        raise ValueError(f"App Store version {metadata['version']} is {asc.version_state(version)}, "
                         "not editable; inspect App Store Connect")

    # A draft submission (READY_FOR_REVIEW) from an interrupted run is reused when it holds
    # only this version; anything else in it is somebody else's change and stops the run.
    drafts = asc.review_submissions(client, app_id, ["READY_FOR_REVIEW"])
    draft = None
    for submission in drafts:
        items, _ = client.all(f"/v1/reviewSubmissions/{submission['id']}/items", {"include": "appStoreVersion"})
        targets = {asc.related_id(i, "appStoreVersion") for i in items}
        if targets <= {version["id"]}:
            draft = (submission, bool(items))
        else:
            raise ValueError("A draft review submission with other items exists; "
                             "finish or remove it in App Store Connect first")

    if dry_run:
        print(f"dry run: build {label} is VALID, version {metadata['version']} is editable and no review "
              "is pending; nothing was changed")
        asc.write_output(state="dry-run")
        return "dry-run"

    if attached_build(client, version["id"]) != build["id"]:
        client.call("PATCH", f"/v1/appStoreVersions/{version['id']}/relationships/build",
                    {"data": {"type": "builds", "id": build["id"]}})
        print(f"attached build {label} to version {metadata['version']}")
    if draft:
        submission, has_item = draft
    else:
        submission = client.call("POST", "/v1/reviewSubmissions", asc.resource(
            "reviewSubmissions", {"platform": "IOS"}, {"app": ("apps", app_id)}))["data"]
        has_item = False
    if not has_item:
        client.call("POST", "/v1/reviewSubmissionItems", asc.resource(
            "reviewSubmissionItems", None, {"reviewSubmission": ("reviewSubmissions", submission["id"]),
                                            "appStoreVersion": ("appStoreVersions", version["id"])}))
    client.call("PATCH", f"/v1/reviewSubmissions/{submission['id']}", asc.resource(
        "reviewSubmissions", {"submitted": True}, id=submission["id"]))
    state = "submitted"
    print(f"App Store version {label}: submitted for review")
    asc.write_output(state=state)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as stream:
            stream.write(f"### App Store version {label}: {state}\n\n"
                         "A submission is not proof of approval or availability.\n\n"
                         f"Commit: `{metadata['commit']}`\n\nSHA-256: `{metadata['sha256']}`\n\n"
                         f"[App Store Connect](https://appstoreconnect.apple.com/apps/{app_id}/distribution)\n")
    return state


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    submit(args.directory, args.dry_run)
