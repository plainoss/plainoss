import importlib.util
import json
from pathlib import Path
import plistlib
import shutil
import struct
import tempfile
import unittest
import zlib


def _load_compliance():
    path = Path(__file__).with_name("check-store-compliance.py")
    spec = importlib.util.spec_from_file_location("check_store_compliance", path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


compliance = _load_compliance()


def _make_png(path: Path, width: int, height: int, color_type: int = 2, blank: bool = False) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    bpp = 4 if color_type == 6 else 3
    rows = bytearray()
    for y in range(height):
        rows.append(0)  # filter type 0
        if blank:
            rows.extend(b"\xff" * (width * bpp))
        else:
            row = bytearray()
            for x in range(width):
                r = (x * 7 + y) % 256
                g = (y * 5) % 256
                b = 128
                if bpp == 4:
                    row.extend((r, g, b, 255))
                else:
                    row.extend((r, g, b))
            rows.extend(row)

    def chunk(ctype: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + ctype + data + struct.pack(">I", zlib.crc32(ctype + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, color_type, 0, 0, 0)
    idat = zlib.compress(bytes(rows))
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b""))


class StoreComplianceTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="plainoss-comp-"))
        self.app_dir = self.tmp / "apps/demo-mobile"
        self.target = self.app_dir / "iosApp/Demo"
        self.target.mkdir(parents=True)
        (self.target / "PrivacyInfo.xcprivacy").write_bytes(
            plistlib.dumps(
                {
                    "NSPrivacyAccessedAPITypes": [
                        {
                            "NSPrivacyAccessedAPIType": "NSPrivacyAccessedAPICategoryUserDefaults",
                            "NSPrivacyAccessedAPITypeReasons": ["CA92.1"],
                        }
                    ],
                    "NSPrivacyCollectedDataTypes": [],
                    "NSPrivacyTracking": False,
                    "NSPrivacyTrackingDomains": [],
                }
            )
        )
        (self.target / "Info.plist").write_bytes(
            plistlib.dumps(
                {
                    "ITSAppUsesNonExemptEncryption": False,
                    "CFBundleLocalizations": ["en", "de"],
                    "NSCameraUsageDescription": "Uses the camera to measure real-world surfaces on this device.",
                    "UISupportedInterfaceOrientations~ipad": sorted(compliance.IPAD_ORIENTATIONS),
                }
            )
        )
        (self.target / "InfoPlist.xcstrings").write_text(
            json.dumps(
                {
                    "sourceLanguage": "en",
                    "version": "1.0",
                    "strings": {
                        "NSCameraUsageDescription": {
                            "localizations": {
                                "en": {"stringUnit": {"state": "translated", "value": "Uses the camera to measure real-world surfaces on this device."}},
                                "de": {"stringUnit": {"state": "translated", "value": "Nutzt die Kamera zur Messung auf diesem Gerät."}},
                            }
                        }
                    },
                }
            )
        )
        _make_png(self.app_dir / "iosApp/appstore/en-US/screenshots/iphone-6.9/01.png", 1320, 2868)
        _make_png(self.app_dir / "iosApp/appstore/en-US/screenshots/ipad-13/01.png", 2064, 2752)

    def tearDown(self) -> None:
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_detects_silent_keepalive_and_alpha_legacy_icon_and_blank_screenshot(self) -> None:
        (self.target / "Audio.swift").write_text("final class SilentKeepAlive {}\n", encoding="utf-8")
        _make_png(self.target / "Assets.xcassets/AppIcon.appiconset/AppIcon.png", 64, 64, color_type=6)
        _make_png(self.app_dir / "iosApp/appstore/en-US/screenshots/iphone-6.9/02_blank.png", 1320, 2868, blank=True)

        info_problems = compliance.check_info_plist_and_keepalive(self.app_dir)
        self.assertTrue(any("SilentKeepAlive" in p for p in info_problems))

        icon_problems = compliance.check_icons(self.app_dir, None)
        self.assertTrue(any("alpha channel" in p for p in icon_problems))

        shot_problems = compliance.check_screenshots(self.app_dir)
        self.assertTrue(any("blank" in p for p in shot_problems))

    def test_valid_screenshots_and_infoplist_pass(self) -> None:
        self.assertEqual(compliance.check_info_plist_and_keepalive(self.app_dir), [])
        self.assertEqual(compliance.check_screenshots(self.app_dir), [])

    def test_privacy_manifest_collected_data_rules(self) -> None:
        # Offline apps must keep NSPrivacyCollectedDataTypes empty.
        self.assertEqual(compliance.check_privacy_manifest(self.app_dir, None), [])

        device_id_entry = [
            {
                "NSPrivacyCollectedDataType": "NSPrivacyCollectedDataTypeDeviceID",
                "NSPrivacyCollectedDataTypeLinked": False,
                "NSPrivacyCollectedDataTypeTracking": False,
                "NSPrivacyCollectedDataTypePurposes": [
                    "NSPrivacyCollectedDataTypePurposeAppFunctionality",
                ],
            }
        ]
        (self.target / "PrivacyInfo.xcprivacy").write_bytes(
            plistlib.dumps(
                {
                    "NSPrivacyAccessedAPITypes": [],
                    "NSPrivacyCollectedDataTypes": device_id_entry,
                    "NSPrivacyTracking": False,
                    "NSPrivacyTrackingDomains": [],
                }
            )
        )
        # Non-baby-monitor apps reject DeviceID declaration.
        offline_problems = compliance.check_privacy_manifest(self.app_dir, None)
        self.assertTrue(any("NSPrivacyCollectedDataTypes must be empty" in p for p in offline_problems))

        # baby-monitor requires DeviceID (App Functionality, Linked=false, Tracking=false).
        self.assertEqual(compliance.check_privacy_manifest(self.app_dir, None, app_name="baby-monitor"), [])

        # baby-monitor rejects empty or linked/tracking DeviceID declarations.
        (self.target / "PrivacyInfo.xcprivacy").write_bytes(
            plistlib.dumps(
                {
                    "NSPrivacyAccessedAPITypes": [],
                    "NSPrivacyCollectedDataTypes": [],
                    "NSPrivacyTracking": False,
                    "NSPrivacyTrackingDomains": [],
                }
            )
        )
        bm_problems = compliance.check_privacy_manifest(self.app_dir, None, app_name="baby-monitor")
        self.assertTrue(any("NSPrivacyCollectedDataTypeDeviceID" in p for p in bm_problems))

    def test_run_compliance_skips_screenshots_when_has_appstore_listing_false(self) -> None:
        bm_dir = self.tmp / "apps/baby-monitor-mobile"
        bm_target = bm_dir / "iosApp/BabyMonitor"
        bm_target.mkdir(parents=True)
        (bm_target / "PrivacyInfo.xcprivacy").write_bytes(
            plistlib.dumps(
                {
                    "NSPrivacyAccessedAPITypes": [],
                    "NSPrivacyCollectedDataTypes": [
                        {
                            "NSPrivacyCollectedDataType": "NSPrivacyCollectedDataTypeDeviceID",
                            "NSPrivacyCollectedDataTypeLinked": False,
                            "NSPrivacyCollectedDataTypeTracking": False,
                            "NSPrivacyCollectedDataTypePurposes": [
                                "NSPrivacyCollectedDataTypePurposeAppFunctionality",
                            ],
                        }
                    ],
                    "NSPrivacyTracking": False,
                    "NSPrivacyTrackingDomains": [],
                }
            )
        )
        (bm_target / "Info.plist").write_bytes(
            plistlib.dumps(
                {
                    "ITSAppUsesNonExemptEncryption": False,
                    "CFBundleLocalizations": ["en"],
                    "UISupportedInterfaceOrientations~ipad": sorted(compliance.IPAD_ORIENTATIONS),
                }
            )
        )
        _make_png(bm_target / "Assets.xcassets/AppIcon.appiconset/AppIcon.png", 64, 64, color_type=2)
        # Note: zero screenshots exist under bm_dir/iosApp/appstore/en-US/screenshots.
        args = compliance.argparse.Namespace(
            app=str(bm_dir),
            archive=None,
            skip_archive=True,
            skip_screenshots=False,
            json=False,
        )
        # Stub external gates so the test stays self-contained in temp dir.
        orig_ext = compliance.check_external_gates
        compliance.check_external_gates = lambda _name, _dir: []
        try:
            result = compliance.run_compliance(args)
        finally:
            compliance.check_external_gates = orig_ext
        self.assertTrue(result["passed"], f"Expected compliance pass without screenshots, got {result['problems']}")


if __name__ == "__main__":
    unittest.main()
