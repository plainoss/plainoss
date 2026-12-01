import importlib.util
import os
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("apps", Path(__file__).with_name("apps.py"))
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

    def test_every_app_points_at_real_files(self):
        for name, app in apps.APPS.items():
            with self.subTest(app=name), patch.dict(os.environ, {"RELEASE_APP": name}):
                self.assertTrue((ROOT / app["project"] / "gradlew").exists())
                self.assertTrue((ROOT / ".github/workflows" / app["workflow"]).exists())
                self.assertTrue((ROOT / apps.notes_path()).exists())
                workflow = (ROOT / ".github/workflows" / app["workflow"]).read_text()
                self.assertIn(f"RELEASE_APP: {name}", workflow)
                self.assertIn(app["artifact"], workflow)
                self.assertIn(app["project"], workflow)
                self.assertTrue(apps.api_base().endswith("/" + app["applicationId"]))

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


if __name__ == "__main__":
    unittest.main()
