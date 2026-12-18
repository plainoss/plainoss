#!/usr/bin/env python3
"""One-time setup: register the iOS bundle IDs, then list the steps only the website can do.

Usage: asc-bundle-ids.py [--dry-run]

Registers every bundle ID in apps.IOS (platform IOS) that the developer account does not
have yet. Existing IDs are left alone. Needs an App Store Connect API key with the Admin or
App Manager role, in ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_P8 or ASC_KEY_PATH.
"""

import argparse
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402
import asc  # noqa: E402


def _ensure_capabilities(client, bundle_resource_id, identifier, capabilities, dry_run):
    if not capabilities:
        return
    if bundle_resource_id is None:
        print(f"  {identifier}: would enable capabilities {', '.join(capabilities)}")
        return
    existing_data, _ = client.all(f"/v1/bundleIds/{bundle_resource_id}/bundleIdCapabilities")
    existing = {item["attributes"].get("capabilityType") for item in existing_data}
    for cap in capabilities:
        if cap in existing:
            print(f"  {identifier}: capability {cap} already enabled")
            continue
        if dry_run:
            print(f"  {identifier}: missing capability {cap}; would enable")
            continue
        client.call(
            "POST",
            "/v1/bundleIdCapabilities",
            asc.resource(
                "bundleIdCapabilities",
                {"capabilityType": cap},
                {"bundleId": ("bundleIds", bundle_resource_id)},
            ),
        )
        print(f"  {identifier}: enabled capability {cap}")


def register(dry_run=False, client=None):
    client = client or asc.Client()
    created = []
    for name, app in apps.IOS.items():
        targets = [(app["bundleId"], f"PlainOSS {app['name']}", app.get("capabilities", []), name)]
        for extra in app.get("extraBundleIds", []):
            targets.append((extra["bundleId"], extra["name"], extra.get("capabilities", []), None))
        for identifier, label, capabilities, created_key in targets:
            data, _ = client.all("/v1/bundleIds", {"filter[identifier]": identifier})
            found = [b for b in data if b["attributes"].get("identifier") == identifier]
            resource_id = None
            if found:
                resource_id = found[0]["id"]
                platform = found[0]["attributes"].get("platform")
                print(f"{identifier}: registered ({platform})")
            elif dry_run:
                print(f"{identifier}: missing; would register as '{label}'")
                created.append(created_key or identifier)
            else:
                res = client.call(
                    "POST",
                    "/v1/bundleIds",
                    asc.resource("bundleIds", {"identifier": identifier, "name": label, "platform": "IOS"}),
                )
                resource_id = res["data"]["id"]
                print(f"{identifier}: registered")
                created.append(created_key or identifier)
            _ensure_capabilities(client, resource_id, identifier, capabilities, dry_run)

    print("\nRemaining steps on the website (the API cannot create apps or answer App Privacy):")
    for name, app in apps.IOS.items():
        record = (f"https://appstoreconnect.apple.com/apps/{app['ascApp']}/distribution" if app["ascApp"]
                  else "https://appstoreconnect.apple.com/apps (+ → New App)")
        print(f"\n{app['name']} ({app['bundleId']})")
        if not app["ascApp"]:
            print(f"  1. Create the app record: {record}\n"
                  f"     Platform iOS, name from iosApp/appstore/en-US/name.txt, primary language English (U.S.),\n"
                  f"     bundle ID {app['bundleId']}, SKU {app['bundleId']}, user access as needed.\n"
                  f"     Then set IOS[{name!r}]['ascApp'] in tools/release/apps.py to the numeric Apple ID.")
        print("  2. App Privacy: App Store Connect → the app → App Privacy. Declare data collection to match\n"
              f"     docs/{name}-privacy.md and set the privacy policy URL.\n"
              "  3. Age rating, category, price (free) and availability: App Store Connect → the app →\n"
              "     App Information and Pricing and Availability.\n"
              "  4. App Review contact details and notes: on the App Store version page, before the first submission.")
    print("\nCertificates and provisioning: https://developer.apple.com/account/resources/identifiers/list")
    return created


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    register(args.dry_run)
