#!/usr/bin/env python3
"""Per-app release configuration, selected by RELEASE_APP (default: ar-ruler).

`python3 tools/release/apps.py <field>` prints one field for shell scripts.
"""

import os
import sys

APPS = {
    "ar-ruler": {
        "applicationId": "app.plainoss.arruler",
        "project": "apps/ar-ruler-mobile",
        "workflow": "publish-ar-ruler-internal.yml",
        "artifact": "ar-ruler-release",
        "gradleChecks": ":shared:jvmTest :ui:testAndroidHostTest",
        "requiresArCore": True,
        "permissions": None,
        "consoleApp": "4974369210017680707",
        "notes": "internal.txt",
        "versionPrefix": "0.1",
        "minSdk": "26",
    },
    "guitar-tuner": {
        "applicationId": "app.plainoss.tuner",
        "project": "apps/guitar-tuner-mobile",
        "workflow": "publish-guitar-tuner-internal.yml",
        "artifact": "guitar-tuner-release",
        "gradleChecks": ":shared:jvmTest :ui:jvmTest :androidApp:testDebugUnitTest",
        "requiresArCore": False,
        # The privacy promise: microphone only, and no network access at all.
        "permissions": ["android.permission.RECORD_AUDIO"],
        "consoleApp": None,
        # GPP reads default.txt for every track, so one file serves internal and production.
        "notes": "default.txt",
        "versionPrefix": "1.0",
        "minSdk": "26",
    },
    "speedometer": {
        "applicationId": "app.plainoss.speedometer",
        "project": "apps/speedometer-mobile",
        "workflow": "publish-speedometer-internal.yml",
        "artifact": "speedometer-release",
        "gradleChecks": ":shared:jvmTest :ui:testAndroidHostTest :androidApp:testDebugUnitTest",
        "requiresArCore": False,
        # The privacy promise: foreground location only, and no network access at all.
        "permissions": [
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.VIBRATE",
        ],
        "consoleApp": "4973121036815163337",
        "notes": "default.txt",
        "versionPrefix": "1.0",
        "minSdk": "31",
    },
}

DEVELOPER = "4770520382078237373"


def current():
    name = os.environ.get("RELEASE_APP", "ar-ruler")
    if name not in APPS:
        raise ValueError(f"Unknown RELEASE_APP {name!r}; expected one of {', '.join(APPS)}")
    return APPS[name]


def api_base():
    return "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + current()["applicationId"]


def notes_path():
    app = current()
    return f"{app['project']}/androidApp/src/main/play/release-notes/en-US/{app['notes']}"


def publishing_url():
    app = current()["consoleApp"]
    if app:
        return f"https://play.google.com/console/u/0/developers/{DEVELOPER}/app/{app}/publishing"
    return f"https://play.google.com/console/u/0/developers/{DEVELOPER}/app-list"


if __name__ == "__main__":
    print(current()[sys.argv[1]])
