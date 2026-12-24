#!/usr/bin/env python3
"""Per-app release configuration, selected by RELEASE_APP (default: ar-ruler).

`python3 tools/release/apps.py <field>` prints one field for shell scripts.
`python3 tools/release/apps.py --ios <field>` prints one field of the iOS entry (IOS below).
"""

import os
import sys

APPS = {
    "baby-monitor": {
        "applicationId": "app.plainoss.babymonitor",
        "project": "apps/baby-monitor-mobile",
        "workflow": "publish-baby-monitor-internal.yml",
        "artifact": "baby-monitor-release",
        "gradleChecks": ":shared:jvmTest :ui:jvmTest :androidApp:testDebugUnitTest",
        "requiresArCore": False,
        # Explicitly allowlisted to catch transitive manifest drift (e.g. litert -> ai-delivery).
        "permissions": [
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.ACCESS_WIFI_STATE",
            "android.permission.CAMERA",
            "android.permission.CHANGE_NETWORK_STATE",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_CAMERA",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE",
            "android.permission.INTERNET",
            "android.permission.MODIFY_AUDIO_SETTINGS",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECORD_AUDIO",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "android.permission.USE_FULL_SCREEN_INTENT",
            "android.permission.VIBRATE",
            "android.permission.WAKE_LOCK",
        ],
        "consoleApp": "4974782095272702285",
        "notes": "default.txt",
        "versionPrefix": "1.1",
        "minSdk": "26",
        "targetSdk": "37",
    },
    "sun-tracker": {
        "applicationId": "app.plainoss.suntracker",
        "project": "apps/sun-tracker-mobile",
        "workflow": "publish-sun-tracker-internal.yml",
        "artifact": "sun-tracker-release",
        "gradleChecks": ":shared:jvmTest :ui:testAndroidHostTest :androidApp:testDebugUnitTest",
        "requiresArCore": False,
        # Explicitly allowlisted to catch transitive manifest drift.
        "permissions": [
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CAMERA",
            "android.permission.INTERNET",
        ],
        "consoleApp": "4973922105319983718",
        "notes": "default.txt",
        "versionPrefix": "1.2",
        "minSdk": "26",
        "targetSdk": "36",
    },
    "ar-ruler": {
        "applicationId": "app.plainoss.arruler",
        "project": "apps/ar-ruler-mobile",
        "workflow": "publish-ar-ruler-internal.yml",
        "artifact": "ar-ruler-release",
        "gradleChecks": ":shared:jvmTest :ui:testAndroidHostTest",
        "requiresArCore": True,
        "permissions": ["android.permission.CAMERA"],
        "consoleApp": "4974369210017680707",
        "notes": "internal.txt",
        "versionPrefix": "0.1",
        "minSdk": "26",
        "targetSdk": "36",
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
        "consoleApp": "4974174693314674629",
        # GPP reads default.txt for every track, so one file serves internal and production.
        "notes": "default.txt",
        "versionPrefix": "1.0",
        "minSdk": "26",
        "targetSdk": "36",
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
        "targetSdk": "36",
    },
}

DEVELOPER = "4770520382078237373"

# iOS (App Store Connect) releases. Kept apart from APPS so Android behaviour and its
# defaults are untouched. ascApp is the numeric App Store Connect app id: None until the
# app record exists (the ASC helpers then look the app up by bundle id). xcodeProject is
# relative to project.
IOS = {
    "baby-monitor": {
        "bundleId": "app.plainoss.babymonitor",
        "name": "Baby Monitor",
        "project": "apps/baby-monitor-mobile",
        "xcodeProject": "iosApp/BabyMonitor.xcodeproj",
        "scheme": "BabyMonitor",
        "ascApp": None,
        "versionPrefix": "1.1",
        "gradleFlags": "-Pbm.ios=true",
        "embeddedFrameworks": ["WebRTC.framework"],
        "needsXcodegen": True,
        "preBuildScript": "iosApp/scripts/fetch-tflite.sh",
        "hasAppstoreListing": False,
    },
    "sun-tracker": {
        "bundleId": "app.plainoss.suntracker",
        "name": "Sun Tracker",
        "project": "apps/sun-tracker-mobile",
        "xcodeProject": "iosApp/SunTracker.xcodeproj",
        "scheme": "SunTracker",
        "ascApp": None,
        "versionPrefix": "1.2",
        "gradleFlags": "",
        "embeddedFrameworks": [],
        "needsXcodegen": False,
        "preBuildScript": None,
    },
    "ar-ruler": {
        "bundleId": "app.plainoss.arruler",
        "name": "AR Ruler",
        "project": "apps/ar-ruler-mobile",
        "xcodeProject": "iosApp/ArRuler.xcodeproj",
        "scheme": "ArRuler",
        "ascApp": None,
        "versionPrefix": "0.1",
        "gradleFlags": "",
        "embeddedFrameworks": [],
        "needsXcodegen": False,
        "preBuildScript": None,
    },
    "guitar-tuner": {
        "bundleId": "app.plainoss.tuner",
        "name": "Plain Tuner",
        "project": "apps/guitar-tuner-mobile",
        "xcodeProject": "iosApp/iosApp.xcodeproj",
        "scheme": "iosApp",
        "ascApp": None,
        "versionPrefix": "1.0",
        "gradleFlags": "-Ptuner.ios=true",
        "embeddedFrameworks": [],
        "needsXcodegen": False,
        "preBuildScript": None,
    },
    "speedometer": {
        "bundleId": "app.plainoss.speedometer",
        "name": "Speedometer",
        "project": "apps/speedometer-mobile",
        "xcodeProject": "iosApp/Speedometer.xcodeproj",
        "scheme": "Speedometer",
        "ascApp": None,
        "versionPrefix": "1.0",
        "gradleFlags": "",
        "embeddedFrameworks": [],
        "needsXcodegen": False,
        "preBuildScript": None,
    },
}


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


def ios_name():
    # No default: an iOS release must say which app it is.
    name = os.environ.get("RELEASE_APP")
    if name not in IOS:
        raise ValueError(f"Set RELEASE_APP to one of {', '.join(IOS)} for iOS (got {name!r})")
    return name


def ios_current():
    return IOS[ios_name()]


def format_cli_value(value):
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, list):
        return " ".join(str(item) for item in value)
    return str(value)


if __name__ == "__main__":
    if sys.argv[1] == "--ios":
        print(format_cli_value(ios_current()[sys.argv[2]]))
    else:
        print(format_cli_value(current()[sys.argv[1]]))
