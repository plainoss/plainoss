#!/usr/bin/env python3
"""Per-app identity for the Android release helpers. AR Ruler is the default."""

import argparse
import os

PLAY_DEVELOPER = "https://play.google.com/console/u/0/developers/4770520382078237373"
NOTES = "androidApp/src/main/play/release-notes/en-US"

APPS = {
    "ar-ruler": {
        "project": "apps/ar-ruler-mobile",
        "applicationId": "app.plainoss.arruler",
        "artifact": "ar-ruler-release",
        "workflow": "publish-ar-ruler-internal.yml",
        "notes": f"apps/ar-ruler-mobile/{NOTES}/internal.txt",
        "tests": ":shared:jvmTest :ui:testAndroidHostTest",
        "console": f"{PLAY_DEVELOPER}/app/4974369210017680707/publishing",
        "minSdk": "26",
    },
    "speedometer": {
        "project": "apps/speedometer-mobile",
        "applicationId": "app.plainoss.speedometer",
        "artifact": "speedometer-release",
        "workflow": "publish-speedometer-internal.yml",
        # GPP uses default.txt for every track when no track-specific file exists.
        "notes": f"apps/speedometer-mobile/{NOTES}/default.txt",
        "tests": ":shared:jvmTest :androidApp:testDebugUnitTest",
        # Replace with the app's Publishing overview link once the Console app exists.
        "console": f"{PLAY_DEVELOPER}/app-list",
        "minSdk": "31",
    },
}


def app(name=None):
    """Return the configuration for `name`, `$RELEASE_APP`, or AR Ruler."""
    name = name or os.environ.get("RELEASE_APP") or "ar-ruler"
    if name not in APPS:
        raise ValueError(f"Unknown release app {name!r}; expected one of {', '.join(APPS)}")
    return {"name": name, **APPS[name]}


def add_argument(parser):
    parser.add_argument("--app", choices=sorted(APPS), default=None,
                        help="App to release (default: $RELEASE_APP or ar-ruler)")


if __name__ == "__main__":
    # Shell access for build.sh: release_apps.py <app> <key>
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app")
    parser.add_argument("key")
    args = parser.parse_args()
    print(app(args.app)[args.key])
