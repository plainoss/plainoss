import importlib.util
import os
from pathlib import Path
import re
import subprocess
import sys
import unittest
from unittest.mock import patch

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("apps", HERE / "apps.py")
apps = importlib.util.module_from_spec(spec)
spec.loader.exec_module(apps)
ROOT = Path(__file__).resolve().parents[2]


class AppsTest(unittest.TestCase):
    def test_defaults_to_ar_ruler(self):
        with patch.dict(os.environ, {}, clear=True):
            self.assertEqual(apps.current()["applicationId"], "app.plainoss.arruler")

    def test_rejects_unknown_app(self):
        with patch.dict(os.environ, {"RELEASE_APP": "nope"}), self.assertRaises(ValueError):
            apps.current()

    def test_all_five_apps_registered(self):
        expected = {"baby-monitor", "sun-tracker", "ar-ruler", "guitar-tuner", "speedometer"}
        self.assertEqual(set(apps.APPS), expected)
        self.assertEqual(set(apps.IOS), expected)

    def test_every_app_points_at_real_files(self):
        reusable = (ROOT / ".github/workflows/android-internal.yml").read_text()
        self.assertIn("RELEASE_APP: ${{ inputs.app }}", reusable)
        self.assertIn("${{ inputs.app }}-release-${{ github.run_id }}", reusable)
        for name, app in apps.APPS.items():
            with self.subTest(app=name), patch.dict(os.environ, {"RELEASE_APP": name}):
                self.assertTrue((ROOT / app["project"] / "gradlew").exists())
                self.assertTrue((ROOT / apps.notes_path()).exists())
                self.assertTrue(apps.api_base().endswith("/" + app["applicationId"]))
                settings_gradle = (ROOT / app["project"] / "settings.gradle.kts").read_text()
                for task in app["gradleChecks"].split():
                    module = task.rsplit(":", 1)[0]
                    self.assertIn(f'"{module}"', settings_gradle)
                gradle = (ROOT / app["project"] / "androidApp/build.gradle.kts").read_text()
                match = re.search(r"targetSdk\s*=\s*(\d+)", gradle)
                self.assertIsNotNone(match)
                self.assertEqual(app["targetSdk"], match.group(1))
                if app["workflow"]:
                    workflow_path = ROOT / ".github/workflows" / app["workflow"]
                    self.assertTrue(workflow_path.exists())
                    workflow = workflow_path.read_text()
                    self.assertIn(f"app: {name}", workflow)
                    self.assertIn("uses: ./.github/workflows/android-internal.yml", workflow)
                    self.assertIn(app["project"], workflow)
                    self.assertTrue(app["artifact"].startswith(name))

    def test_baby_monitor_permissions_allowlist_blocks_transitive_drift(self):
        permissions = apps.APPS["baby-monitor"]["permissions"]
        self.assertIsNotNone(permissions)
        self.assertNotIn("android.permission.FOREGROUND_SERVICE_DATA_SYNC", permissions)
        self.assertNotIn("android.permission.RECEIVE_BOOT_COMPLETED", permissions)
        manifest = (ROOT / "apps/baby-monitor-mobile/androidApp/src/main/AndroidManifest.xml").read_text()
        for permission in permissions:
            self.assertIn(permission, manifest)

    def test_sun_tracker_permissions_allowlist_matches_manifest(self):
        permissions = apps.APPS["sun-tracker"]["permissions"]
        self.assertIsNotNone(permissions)
        self.assertNotIn("android.permission.ACCESS_BACKGROUND_LOCATION", permissions)
        manifest = (ROOT / "apps/sun-tracker-mobile/androidApp/src/main/AndroidManifest.xml").read_text()
        for permission in permissions:
            self.assertIn(permission, manifest)

    def test_ar_ruler_allows_only_the_camera(self):
        self.assertEqual(apps.APPS["ar-ruler"]["permissions"], ["android.permission.CAMERA"])
        manifest = (ROOT / "apps/ar-ruler-mobile/androidApp/src/main/AndroidManifest.xml").read_text()
        self.assertIn("android.permission.CAMERA", manifest)
        self.assertNotIn("android.permission.INTERNET", manifest)

    def test_guitar_tuner_allows_only_the_microphone(self):
        self.assertEqual(apps.APPS["guitar-tuner"]["permissions"], ["android.permission.RECORD_AUDIO"])
        manifest = (ROOT / "apps/guitar-tuner-mobile/androidApp/src/main/AndroidManifest.xml").read_text()
        self.assertNotIn("android.permission.INTERNET", manifest)

    def test_speedometer_stays_offline_with_foreground_location(self):
        permissions = apps.APPS["speedometer"]["permissions"]
        self.assertNotIn("android.permission.INTERNET", permissions)
        self.assertNotIn("android.permission.ACCESS_BACKGROUND_LOCATION", permissions)
        manifest = (ROOT / "apps/speedometer-mobile/androidApp/src/main/AndroidManifest.xml").read_text()
        for permission in permissions:
            self.assertIn(permission, manifest)
        self.assertNotIn("android.permission.INTERNET", manifest)
        self.assertIn('foregroundServiceType="location"', manifest)

    def test_ios_cli_formats_baby_monitor_fields(self):
        checks = [
            ("baby-monitor", "gradleFlags", "\n"),
            ("baby-monitor", "embeddedFrameworks", "LiveKitWebRTC.framework\n"),
            ("baby-monitor", "needsXcodegen", "true\n"),
            ("baby-monitor", "preBuildScript", "iosApp/scripts/fetch-tflite.sh\n"),
            ("baby-monitor", "pureSwift", "true\n"),
            ("guitar-tuner", "gradleFlags", "\n"),
            ("guitar-tuner", "xcodeProject", "iosApp/PlainTuner.xcodeproj\n"),
            ("guitar-tuner", "scheme", "PlainTuner\n"),
            ("ar-ruler", "needsXcodegen", "false\n"),
            ("ar-ruler", "embeddedFrameworks", "\n"),
            ("ar-ruler", "preBuildScript", "\n"),
            ("guitar-tuner", "pureSwift", "true\n"),
        ]
        for app_name, field, expected in checks:
            with self.subTest(app=app_name, field=field):
                result = subprocess.run(
                    [sys.executable, str(HERE / "apps.py"), "--ios", field],
                    capture_output=True, text=True, env={**os.environ, "RELEASE_APP": app_name}, check=True,
                )
                self.assertEqual(result.stdout, expected)


if __name__ == "__main__":
    unittest.main()
