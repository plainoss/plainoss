import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate_strings as gen  # noqa: E402
import migrate_from_compose_resources as mig  # noqa: E402


class GenerateStringsTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="plainoss-i18n-"))
        self.app_dir = self.tmp / "apps/demo-mobile"
        (self.app_dir / "i18n").mkdir(parents=True)
        (self.app_dir / "androidApp/src/main/res").mkdir(parents=True)
        (self.app_dir / "iosApp/DemoApp").mkdir(parents=True)
        (self.app_dir / "iosApp/DemoApp/Info.plist").write_text(
            '<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict></dict></plist>\n',
            encoding="utf-8",
        )

    def tearDown(self) -> None:
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _write_json(self, rel: str, data: dict) -> None:
        (self.app_dir / rel).write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    def test_percent_escaping_and_turkish_prefix_and_unicode(self) -> None:
        self._write_json(
            "i18n/en.json",
            {
                "locale": "en",
                "entries": {
                    "app_name": {"common": "Demo\u00a0App", "translatable": False, "androidFile": "strings_app.xml"},
                    "nursery_battery": {"common": "%1$d% battery"},
                    "unformatted_pct": {"common": "100% private"},
                },
            },
        )
        self._write_json(
            "i18n/tr.json",
            {
                "locale": "tr",
                "entries": {
                    "nursery_battery": "Pil %%1$d",
                    "unformatted_pct": "%100 gizli",
                },
            },
        )

        problems = gen.process_app(self.app_dir, check=False)
        self.assertEqual(problems, [])
        self.assertEqual(gen.process_app(self.app_dir, check=True), [])

        en_xml = (self.app_dir / "androidApp/src/main/res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn("%1$d%% battery", en_xml)
        self.assertIn('formatted="false">100% private</string>', en_xml)

        en_app_xml = (self.app_dir / "androidApp/src/main/res/values/strings_app.xml").read_text(encoding="utf-8")
        self.assertIn('translatable="false">Demo\u00a0App</string>', en_app_xml)

        tr_xml = (self.app_dir / "androidApp/src/main/res/values-tr/strings.xml").read_text(encoding="utf-8")
        self.assertIn("Pil %%%1$d", tr_xml)

        xc = json.loads((self.app_dir / "iosApp/DemoApp/Localizable.xcstrings").read_text(encoding="utf-8"))
        self.assertEqual(
            xc["strings"]["nursery_battery"]["localizations"]["en"]["stringUnit"]["value"],
            "%1$lld%% battery",
        )
        self.assertEqual(
            xc["strings"]["nursery_battery"]["localizations"]["tr"]["stringUnit"]["value"],
            "Pil %%%1$lld",
        )
        self.assertEqual(
            xc["strings"]["unformatted_pct"]["localizations"]["en"]["stringUnit"]["value"],
            "100% private",
        )

    def test_plurals_arrays_regional_and_infoplist(self) -> None:
        self._write_json(
            "i18n/en.json",
            {
                "locale": "en",
                "entries": {
                    "history_record_summary": {
                        "kind": "plural",
                        "common": {"one": "%1$s · %2$s point", "other": "%1$s · %2$s points"},
                        "countArg": 2,
                    },
                    "compass_points": {"kind": "array", "common": ["N", "E", "S", "W"]},
                    "NSCameraUsageDescription": {
                        "kind": "string",
                        "ios": "Measures distances with your camera.",
                        "platforms": ["ios"],
                        "table": "InfoPlist",
                    },
                },
            },
        )
        self._write_json(
            "i18n/pt.json",
            {
                "locale": "pt",
                "entries": {
                    "history_record_summary": {"one": "%1$s · %2$s ponto", "other": "%1$s · %2$s pontos"},
                    "compass_points": ["N", "E", "S", "O"],
                    "NSCameraUsageDescription": "Mede distâncias com a câmara.",
                },
            },
        )
        self._write_json(
            "i18n/pt-BR.json",
            {
                "locale": "pt-BR",
                "entries": {
                    "NSCameraUsageDescription": "Mede distâncias com a câmera.",
                },
            },
        )

        self.assertEqual(gen.process_app(self.app_dir, check=False), [])
        self.assertEqual(gen.process_app(self.app_dir, check=True), [])

        xc = json.loads((self.app_dir / "iosApp/DemoApp/Localizable.xcstrings").read_text(encoding="utf-8"))
        summary = xc["strings"]["history_record_summary"]["localizations"]["en"]
        self.assertEqual(summary["stringUnit"]["value"], "%#@count@")
        self.assertEqual(summary["substitutions"]["count"]["argNum"], 3)
        self.assertEqual(
            summary["substitutions"]["count"]["variations"]["plural"]["one"]["stringUnit"]["value"],
            "%1$@ · %2$@ point",
        )

        info_xc = json.loads((self.app_dir / "iosApp/DemoApp/InfoPlist.xcstrings").read_text(encoding="utf-8"))
        self.assertEqual(
            info_xc["strings"]["NSCameraUsageDescription"]["localizations"]["pt-BR"]["stringUnit"]["value"],
            "Mede distâncias com a câmera.",
        )
        # Regional override only changed InfoPlist (iOS), so no redundant Android values-pt-rBR file is created.
        self.assertFalse((self.app_dir / "androidApp/src/main/res/values-pt-rBR").exists())

        swift_arrays = (self.app_dir / "iosApp/DemoApp/GeneratedStringArrays.swift").read_text(encoding="utf-8")
        self.assertIn("public static var compassPoints: [String]", swift_arrays)
        self.assertIn("compass_points_3", swift_arrays)

        # Verify xcstringstool compiles our generated catalog cleanly if available on macOS.
        xcstringstool = shutil.which("xcstringstool")
        if not xcstringstool and shutil.which("xcrun"):
            res = subprocess.run(["xcrun", "--find", "xcstringstool"], capture_output=True, text=True)
            if res.returncode == 0:
                xcstringstool = res.stdout.strip()
        if xcstringstool:
            out_dir = self.tmp / "compiled"
            subprocess.run(
                [xcstringstool, "compile", str(self.app_dir / "iosApp/DemoApp/Localizable.xcstrings"), "--output-directory", str(out_dir)],
                check=True,
                capture_output=True,
            )
            self.assertTrue((out_dir / "en.lproj/Localizable.stringsdict").is_file())

    def test_rejects_platform_leaks_and_drift_and_mismatches(self) -> None:
        self._write_json(
            "i18n/en.json",
            {
                "locale": "en",
                "entries": {
                    "bad_common": {"common": "Open Google Play settings"},
                    "bad_android": {"android": "Open App Store", "platforms": ["android"]},
                    "ok_split": {
                        "android": "Open Android Settings",
                        "ios": "Open iPhone Settings",
                    },
                },
            },
        )
        problems = gen.process_app(self.app_dir, check=True)
        self.assertTrue(any("Google Play" in p for p in problems))
        self.assertTrue(any("App Store" in p for p in problems))
        self.assertFalse(any("ok_split" in p for p in problems))

    def test_migration_round_trip(self) -> None:
        compose_val = self.app_dir / "ui/src/commonMain/composeResources/values"
        compose_de = self.app_dir / "ui/src/commonMain/composeResources/values-de"
        compose_val.mkdir(parents=True)
        compose_de.mkdir(parents=True)
        (compose_val / "strings_ui.xml").write_text(
            '<resources><string name="hello">Hello %1$s</string></resources>\n',
            encoding="utf-8",
        )
        (compose_de / "strings_ui.xml").write_text(
            '<resources><string name="hello">Hallo %1$s</string></resources>\n',
            encoding="utf-8",
        )

        mig.migrate_app(self.app_dir)
        self.assertEqual(gen.process_app(self.app_dir, check=False), [])
        self.assertEqual(gen.process_app(self.app_dir, check=True), [])
        de_xml = ET.parse(self.app_dir / "androidApp/src/main/res/values-de/strings_ui.xml").getroot()
        self.assertEqual(de_xml.find("string").text, "Hallo %1$s")

    def test_ios_plural_respects_explicit_count_arg_with_int_specifier(self) -> None:
        self._write_json(
            "i18n/en.json",
            {
                "locale": "en",
                "entries": {
                    "items_in_groups": {
                        "kind": "plural",
                        "countArg": 2,
                        "common": {
                            "one": "%1$d group, %2$d item",
                            "other": "%1$d groups, %2$d items",
                        },
                    }
                },
            },
        )
        self.assertEqual(gen.process_app(self.app_dir, check=False), [])
        xc = json.loads((self.app_dir / "iosApp/DemoApp/Localizable.xcstrings").read_text(encoding="utf-8"))
        en_loc = xc["strings"]["items_in_groups"]["localizations"]["en"]
        self.assertEqual(en_loc["stringUnit"]["value"], "%#@count@")
        self.assertEqual(en_loc["substitutions"]["count"]["argNum"], 3)


if __name__ == "__main__":
    unittest.main()
