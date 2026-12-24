import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import struct
import tempfile
import unittest
import urllib.error
from unittest.mock import patch
import xml.etree.ElementTree as ET


def module(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + ".py"))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


bundle = module("verify-bundle")
play = module("play-state")
upload_listing = module("upload-listing")


def setUpModule():
    # The fixtures below are AR Ruler's. Each app's release workflow runs these tests with its
    # own RELEASE_APP, which must not change what they check.
    selected = patch.dict(os.environ, {"RELEASE_APP": "ar-ruler"})
    selected.start()
    unittest.addModuleCleanup(selected.stop)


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

    def inspect(self, verify=False):
        with patch.object(play.urllib.request, "urlopen", self.api):
            play.inspect(self.directory, verify)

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


class UploadListingTest(unittest.TestCase):
    def test_retries_http_5xx_up_to_six_attempts_with_backoff(self):
        attempts = []
        sleeps = []

        def fake_urlopen(request, timeout=300):
            attempts.append(request.full_url)
            if len(attempts) < 6:
                raise urllib.error.HTTPError(request.full_url, 503, "Unavailable", {}, io.BytesIO(b"busy"))
            return Response({"ok": True})

        client = upload_listing.Play("token")
        with patch.object(upload_listing.urllib.request, "urlopen", fake_urlopen):
            result = client.call("GET", "/edits", sleep=sleeps.append)
        self.assertEqual(result, {"ok": True})
        self.assertEqual(len(attempts), 6)
        self.assertEqual(sleeps, [2, 4, 6, 8, 10])

    def test_does_not_retry_http_4xx_or_exhaust_past_six_attempts(self):
        for status, expected_attempts in [(400, 1), (502, 6)]:
            with self.subTest(status=status):
                attempts = []

                def fake_urlopen(request, timeout=300):
                    attempts.append(1)
                    raise urllib.error.HTTPError(request.full_url, status, "Err", {}, io.BytesIO(b"fail"))

                client = upload_listing.Play("token")
                with patch.object(upload_listing.urllib.request, "urlopen", fake_urlopen):
                    with self.assertRaisesRegex(RuntimeError, f"failed \\({status}\\)"):
                        client.call("GET", "/edits", sleep=lambda _: None)
                self.assertEqual(len(attempts), expected_attempts)

    def test_blocks_both_in_review_and_not_sent_for_review(self):
        class FakePlay:
            def __init__(self, releases):
                self.releases = releases

            def call(self, *_):
                return {"releases": self.releases}

        for state in ("RELEASE_LIFECYCLE_STATE_IN_REVIEW", "RELEASE_LIFECYCLE_STATE_NOT_SENT_FOR_REVIEW"):
            with self.subTest(state=state), self.assertRaises(SystemExit):
                upload_listing.ensure_production_not_in_review(FakePlay([{"releaseLifecycleState": state}]))
        upload_listing.ensure_production_not_in_review(FakePlay([{"releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_LIVE"}]))

    def test_listings_and_notes_ignore_non_directories_like_ds_store(self):
        with tempfile.TemporaryDirectory() as temp:
            play_dir = Path(temp)
            en = play_dir / "listings/en-US"
            en.mkdir(parents=True)
            (en / "title.txt").write_text("Title")
            (en / "short-description.txt").write_text("Short")
            (en / "full-description.txt").write_text("Full")
            (play_dir / "listings/.DS_Store").write_bytes(b"junk")
            notes_en = play_dir / "release-notes/en-US"
            notes_en.mkdir(parents=True)
            (notes_en / "default.txt").write_text("Notes")
            (play_dir / "release-notes/.DS_Store").write_bytes(b"junk")
            parsed_listings = upload_listing.listings(play_dir)
            parsed_notes = upload_listing.notes(play_dir, "default.txt")
        self.assertEqual(list(parsed_listings), ["en-US"])
        self.assertEqual(parsed_notes, [{"language": "en-US", "text": "Notes"}])


class VerifyBundleHelpersTest(unittest.TestCase):
    def test_find_zipalign_picks_highest_build_tools_version(self):
        with tempfile.TemporaryDirectory() as temp:
            sdk = Path(temp)
            for version in ("35.0.1", "36.0.0", "37.0.0-rc1", "37.0.0", "38.0.0-empty"):
                d = sdk / "build-tools" / version
                d.mkdir(parents=True)
                if version != "38.0.0-empty":
                    (d / "zipalign").write_text("")
            self.assertEqual(bundle.find_zipalign(sdk), sdk / "build-tools/37.0.0/zipalign")
            with self.assertRaises(FileNotFoundError):
                bundle.find_zipalign(sdk / "missing")

    def test_check_manifest_uses_app_target_sdk_and_permissions(self):
        apps_mod = module("apps")
        bm_perms = "\n".join(
            f'<uses-permission android:name="{name}" />'
            for name in apps_mod.APPS["baby-monitor"]["permissions"]
        )
        xml = ET.fromstring(f"""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="app.plainoss.babymonitor"
                android:versionCode="100001"
                android:versionName="1.0.0">
                <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="37" />
                {bm_perms}
                <uses-permission android:name="app.plainoss.babymonitor.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" />
                <application android:debuggable="false" />
            </manifest>
        """)
        bundle.check_manifest(xml, apps_mod.APPS["baby-monitor"], 100001, "1.0.0")
        drifted = ET.fromstring(f"""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="app.plainoss.babymonitor"
                android:versionCode="100001"
                android:versionName="1.0.0">
                <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="37" />
                {bm_perms}
                <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
                <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
                <application android:debuggable="false" />
            </manifest>
        """)
        with self.assertRaisesRegex(ValueError, "Unexpected permissions"):
            bundle.check_manifest(drifted, apps_mod.APPS["baby-monitor"], 100001, "1.0.0")
        wrong_target = ET.fromstring(f"""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="app.plainoss.babymonitor"
                android:versionCode="100001"
                android:versionName="1.0.0">
                <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
                {bm_perms}
                <application android:debuggable="false" />
            </manifest>
        """)
        with self.assertRaisesRegex(ValueError, "targetSdkVersion"):
            bundle.check_manifest(wrong_target, apps_mod.APPS["baby-monitor"], 100001, "1.0.0")


if __name__ == "__main__":
    unittest.main()
