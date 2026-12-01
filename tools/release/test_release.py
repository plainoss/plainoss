import hashlib
import importlib.util
import json
import os
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch


def module(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


bundle = module("verify-bundle")
play = module("play-state")
apps = module("release_apps")


def elf(headers):
    data = bytearray(64 + 56 * len(headers))
    data[:6] = b"\x7fELF\x02\x01"
    struct.pack_into("<Q", data, 32, 64)
    struct.pack_into("<HH", data, 54, 56, len(headers))
    for index, values in enumerate(headers):
        struct.pack_into("<IIQQQQQQ", data, 64 + index * 56, *values)
    return bytes(data)


class NativeAlignmentTest(unittest.TestCase):
    def test_rejects_4k_load_alignment(self):
        with self.assertRaisesRegex(ValueError, "LOAD"):
            bundle.native_alignment(elf([(1, 5, 0, 0, 0, 4096, 4096, 4096)]), "bad.so")

    def test_accepts_padded_relro_separate_from_writable_load(self):
        bundle.native_alignment(elf([
            (1, 6, 0, 0, 0, 0x390, 0x390, 0x4000),
            (1, 6, 0x390, 0x4390, 0, 0, 0x10, 0x4000),
            (0x6474E552, 4, 0, 0, 0, 0x390, 0x1000, 1),
        ]), "padded.so")

    def test_rejects_relro_rounding_into_writable_data(self):
        with self.assertRaisesRegex(ValueError, "RELRO"):
            bundle.native_alignment(elf([
                (1, 6, 0, 0, 0, 0x4000, 0x4000, 0x4000),
                (0x6474E552, 4, 0, 0, 0, 0x1000, 0x1000, 1),
            ]), "overlap.so")


def manifest(permissions=(), service_type="location"):
    android = "http://schemas.android.com/apk/res/android"
    uses = "".join(f'<uses-permission android:name="{name}"/>' for name in permissions)
    return bundle.ET.fromstring(
        f'<manifest xmlns:android="{android}" package="app.plainoss.speedometer">{uses}'
        f'<application><service android:name=".service.TripService" '
        f'android:foregroundServiceType="{service_type}"/></application></manifest>')


class AppConfigTest(unittest.TestCase):
    def test_defaults_to_ar_ruler(self):
        with patch.dict(os.environ, {}, clear=True):
            config = apps.app()
        self.assertEqual(config["applicationId"], "app.plainoss.arruler")
        self.assertEqual(config["notes"], "apps/ar-ruler-mobile/androidApp/src/main/play/release-notes/en-US/internal.txt")
        self.assertEqual(config["artifact"], "ar-ruler-release")

    def test_selects_speedometer_by_argument_or_environment(self):
        with patch.dict(os.environ, {"RELEASE_APP": "speedometer"}):
            self.assertEqual(apps.app()["applicationId"], "app.plainoss.speedometer")
        self.assertEqual(apps.app("speedometer")["workflow"], "publish-speedometer-internal.yml")

    def test_every_app_has_its_project_and_release_notes(self):
        root = Path(__file__).resolve().parents[2]
        for name in apps.APPS:
            with self.subTest(app=name):
                config = apps.app(name)
                self.assertTrue((root / config["project"] / "gradlew").is_file())
                self.assertTrue((root / config["notes"]).read_text().strip())
                self.assertLessEqual(len((root / config["notes"]).read_text().strip()), 500)
                self.assertTrue((root / ".github/workflows" / config["workflow"]).is_file())
                self.assertIn(name, bundle.APP_CHECKS)

    def test_rejects_unknown_app(self):
        with self.assertRaisesRegex(ValueError, "Unknown release app"):
            apps.app("other")


class SpeedometerManifestTest(unittest.TestCase):
    def test_accepts_offline_foreground_location_app(self):
        bundle.check_speedometer(manifest(["android.permission.ACCESS_FINE_LOCATION",
                                           "android.permission.FOREGROUND_SERVICE_LOCATION"]))

    def test_rejects_network_and_background_location(self):
        for permission in ["android.permission.INTERNET", "android.permission.ACCESS_BACKGROUND_LOCATION"]:
            with self.subTest(permission=permission), self.assertRaisesRegex(ValueError, permission):
                bundle.check_speedometer(manifest([permission]))

    def test_accepts_compiled_flag_values_from_bundletool(self):
        bundle.check_speedometer(manifest(service_type="0x00000008"))
        bundle.check_speedometer(manifest(service_type="0x00000009"))

    def test_requires_location_foreground_service(self):
        for service_type in ["dataSync", "0x00000001", ""]:
            with self.subTest(type=service_type), self.assertRaisesRegex(ValueError, "foreground service"):
                bundle.check_speedometer(manifest(service_type=service_type))

    def test_ar_ruler_checks_do_not_accept_speedometer(self):
        with self.assertRaisesRegex(ValueError, "ARCore"):
            bundle.check_ar_ruler(manifest())


class Response:
    def __init__(self, value):
        self.value = value

    def __enter__(self):
        return self

    def __exit__(self, *_):
        pass

    def read(self):
        return json.dumps(self.value).encode()


class PlayRetryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.checksum = hashlib.sha256(b"verified bundle").hexdigest()
        (self.directory / "androidApp-release.aab").write_bytes(b"verified bundle")
        self.metadata = {"sha256": self.checksum, "commit": "commit", "versionCode": 100002, "versionName": "0.1.1"}
        (self.directory / "release.json").write_text(json.dumps(self.metadata))
        self.bundles = []
        self.tracks = []
        self.production = []
        self.calls = []
        environment = patch.dict(os.environ, {"GITHUB_SHA": "commit", "PLAY_ACCESS_TOKEN": "test", "PLAY_RELEASE_STATUS": "draft"})
        environment.start()
        self.addCleanup(environment.stop)

    def api(self, request, **_):
        method, url = request.get_method(), request.full_url
        self.calls.append((method, url))
        if url.endswith("/bundles"):
            return Response({"bundles": self.bundles})
        if url.endswith("/tracks"):
            return Response({"tracks": self.tracks})
        if url.endswith("/tracks/production/releases"):
            return Response({"releases": self.production})
        return Response({"id": "edit"})

    def inspect(self, verify=False, app=None):
        with patch.object(play.urllib.request, "urlopen", self.api):
            play.inspect(self.directory, verify, app)

    def test_defaults_to_ar_ruler_application(self):
        self.inspect()
        self.assertTrue(all("/applications/app.plainoss.arruler/" in url for _, url in self.calls))

    def test_speedometer_uses_its_application_and_release_notes(self):
        self.bundles = [{"versionCode": 100002, "sha256": self.checksum}]
        read = []

        def read_text(path):
            read.append(str(path))
            return json.dumps(self.metadata) if path.name == "release.json" else "Release notes"
        with patch.object(Path, "read_text", autospec=True, side_effect=read_text):
            self.inspect(app="speedometer")
        self.assertTrue(self.calls)
        self.assertTrue(all("/applications/app.plainoss.speedometer/" in url for _, url in self.calls))
        self.assertIn("apps/speedometer-mobile/androidApp/src/main/play/release-notes/en-US/default.txt", read)

    def test_new_version_needs_upload(self):
        self.inspect()
        self.assertFalse(any(method == "PUT" for method, _ in self.calls))

    def test_retry_of_same_release_does_not_change_tracks(self):
        self.bundles = [{"versionCode": 100002, "sha256": self.checksum}]
        self.tracks = [{"track": "internal", "releases": [{"versionCodes": ["100002"], "status": "draft"}]}]
        self.inspect(verify=True)
        self.assertFalse(any(method == "PUT" for method, _ in self.calls))

    def test_rejects_version_with_different_bytes(self):
        self.bundles = [{"versionCode": 100002, "sha256": "different"}]
        with self.assertRaisesRegex(ValueError, "different bytes"):
            self.inspect()

    def test_rejects_stale_candidate(self):
        self.tracks = [{"track": "internal", "releases": [{"versionCodes": ["100003"]}]}]
        with self.assertRaisesRegex(ValueError, "stale"):
            self.inspect()

    def test_orphan_upload_reuses_existing_bundle(self):
        self.bundles = [{"versionCode": 100002, "sha256": self.checksum}]
        with patch.object(Path, "read_text", autospec=True, side_effect=lambda path: json.dumps(self.metadata) if path.name == "release.json" else "Release notes"):
            self.inspect()
        self.assertTrue(any(method == "PUT" for method, _ in self.calls))
        self.assertFalse(any(method == "DELETE" for method, _ in self.calls))

    def test_artifact_tampering_fails_before_network(self):
        (self.directory / "androidApp-release.aab").write_bytes(b"tampered")
        with self.assertRaisesRegex(ValueError, "checksum"):
            self.inspect()
        self.assertEqual(self.calls, [])

    def test_internal_upload_cannot_restart_production_review(self):
        self.production = [{"releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_IN_REVIEW"}]
        with self.assertRaisesRegex(ValueError, "Production is in review"):
            self.inspect()
        self.assertFalse(any(method == "PUT" for method, _ in self.calls))

    def test_orphan_recovery_cannot_restart_production_review(self):
        self.bundles = [{"versionCode": 100002, "sha256": self.checksum}]
        self.production = [{"releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_IN_REVIEW"}]
        with self.assertRaisesRegex(ValueError, "Production is in review"):
            self.inspect()
        self.assertFalse(any(method == "PUT" for method, _ in self.calls))

    def test_noop_internal_retry_can_verify_during_production_review(self):
        self.bundles = [{"versionCode": 100002, "sha256": self.checksum}]
        self.tracks = [{"track": "internal", "releases": [{"versionCodes": ["100002"], "status": "draft"}]}]
        self.production = [{"releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_IN_REVIEW"}]
        self.inspect()
        self.assertFalse(any(method == "PUT" for method, _ in self.calls))


if __name__ == "__main__":
    unittest.main()
