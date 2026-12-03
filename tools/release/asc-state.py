#!/usr/bin/env python3
"""Reconcile an iOS upload with App Store Connect; never silently change build numbers.

Usage: asc-state.py <dir> [--verify]

<dir> holds build-ios.sh's output: release.json, the ipa and SHA256SUMS. The ipa must match
release.json and, when GITHUB_SHA is set, the commit. Then App Store Connect's builds decide:

  state=upload     this build number is new: upload the ipa
  state=published  the same version and build number is already in ASC (a retry): do not
                   upload again; ASC exposes no checksum, so run --verify next

A build number used by another version, or any newer build or version, fails (stale or
colliding candidates are never published). With --verify, wait until the build has finished
processing (VALID); INVALID or FAILED processing, or a timeout (ASC_VERIFY_TIMEOUT seconds,
default 1800), fails. Writes state=... to $GITHUB_OUTPUT.
"""

import argparse
import os
from pathlib import Path
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parent))
import asc  # noqa: E402


def wait_valid(client, app_id, metadata, timeout, interval=30, sleep=time.sleep, clock=time.monotonic):
    label = f"{metadata['version']} ({metadata['buildNumber']})"
    deadline = clock() + timeout
    while True:
        state, build = asc.classify(asc.list_builds(client, app_id), metadata)
        if build and build["state"] == "VALID":
            print(f"Build {label} processed: VALID")
            return build
        if build and build["state"] in ("INVALID", "FAILED"):
            raise ValueError(f"Build {label} failed App Store Connect processing ({build['state']})")
        if clock() >= deadline:
            seen = build["state"] if build else "not listed yet"
            raise TimeoutError(f"Build {label} still {seen} after {timeout // 60} minutes; "
                               "rerun --verify later (do not upload again)")
        print(f"Build {label}: {build['state'] if build else 'not listed yet'}; waiting")
        sleep(interval)


def inspect(directory, verify=False, client=None, sleep=time.sleep, clock=time.monotonic):
    metadata = asc.load_release(directory)  # before any network access
    client = client or asc.Client()
    app_id = asc.find_app(client)["id"]
    state, _ = asc.classify(asc.list_builds(client, app_id), metadata)
    if verify:
        wait_valid(client, app_id, metadata, int(os.environ.get("ASC_VERIFY_TIMEOUT", "1800")),
                   sleep=sleep, clock=clock)
        state = "published"
    asc.write_output(state=state)
    print(f"App Store Connect build {metadata['version']} ({metadata['buildNumber']}): {state}")
    return state


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--verify", action="store_true", help="wait for processing to finish (VALID)")
    args = parser.parse_args()
    inspect(args.directory, args.verify)
