#!/usr/bin/env python3
"""Bootstraps canonical `apps/<app>-mobile/i18n/*.json` from existing XML and InfoPlist.strings.

Reads:
  - `androidApp/src/main/res/values*/strings*.xml`
  - `ui/src/commonMain/composeResources/values*/strings*.xml`
  - `iosApp/*/*.lproj/InfoPlist.strings`

Usage:
  python3 tools/i18n/migrate_from_compose_resources.py --app <app-or-path>
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate_strings as gen  # noqa: E402

ANDROID_DIR_TO_CANONICAL = {
    "": "en",
    "ar": "ar",
    "bn": "bn",
    "de": "de",
    "es": "es",
    "b+es+419": "es-419",
    "es-rES": "es-ES",
    "fr": "fr",
    "hi": "hi",
    "in": "id",
    "id": "id",
    "it": "it",
    "ja": "ja",
    "ko": "ko",
    "mr": "mr",
    "pt": "pt",
    "pt-rBR": "pt-BR",
    "pt-rPT": "pt-PT",
    "ru": "ru",
    "ta": "ta",
    "te": "te",
    "tr": "tr",
    "ur": "ur",
    "vi": "vi",
    "zh": "zh-CN",
    "zh-rCN": "zh-CN",
    "zh-rTW": "zh-TW",
}

LPROJ_TO_CANONICAL = {
    "en": "en",
    "ar": "ar",
    "bn": "bn",
    "de": "de",
    "es": "es",
    "es-419": "es-419",
    "es-ES": "es-ES",
    "fr": "fr",
    "hi": "hi",
    "id": "id",
    "it": "it",
    "ja": "ja",
    "ko": "ko",
    "mr": "mr",
    "pt": "pt",
    "pt-BR": "pt-BR",
    "pt-PT": "pt-PT",
    "ru": "ru",
    "ta": "ta",
    "te": "te",
    "tr": "tr",
    "ur": "ur",
    "vi": "vi",
    "zh-Hans": "zh-CN",
    "zh-Hant": "zh-TW",
}

STRINGS_LINE_RE = re.compile(r'"((?:[^"\\]|\\.)*)"\s*=\s*"((?:[^"\\]|\\.)*)"\s*;')


def _decode_android_text(text: str, is_android_res: bool) -> str:
    if is_android_res:
        text = text.replace("\\'", "'").replace('\\"', '"')
        text = text.replace("%%", "%")
    text = text.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\")
    return text


def _parse_xml_file(path: Path, is_android_res: bool) -> dict[str, dict]:
    root = ET.parse(path).getroot()
    out: dict[str, dict] = {}
    for el in root:
        name = el.get("name")
        if not name:
            continue
        translatable = el.get("translatable") != "false"
        if el.tag == "string":
            raw = "".join(el.itertext())
            out[name] = {
                "kind": "string",
                "value": _decode_android_text(raw, is_android_res),
                "translatable": translatable,
            }
        elif el.tag == "string-array":
            items = [_decode_android_text("".join(i.itertext()), is_android_res) for i in el.findall("item")]
            out[name] = {
                "kind": "array",
                "value": items,
                "translatable": translatable,
            }
        elif el.tag == "plurals":
            cats = {
                i.get("quantity"): _decode_android_text("".join(i.itertext()), is_android_res)
                for i in el.findall("item")
                if i.get("quantity")
            }
            out[name] = {
                "kind": "plural",
                "value": cats,
                "translatable": translatable,
            }
    return out


def _parse_lproj_strings(path: Path) -> dict[str, str]:
    raw = re.sub(r"/\*.*?\*/", "", path.read_text(encoding="utf-8"), flags=re.S)
    raw = re.sub(r"(?m)^\s*//.*$", "", raw)
    out: dict[str, str] = {}
    for m in STRINGS_LINE_RE.finditer(raw):
        k = m.group(1).replace('\\"', '"')
        v = m.group(2).replace('\\"', '"').replace("\\n", "\n")
        out[k] = v
    return out


def migrate_app(app_dir: Path) -> Path:
    i18n_dir = app_dir / "i18n"
    i18n_dir.mkdir(parents=True, exist_ok=True)

    en_entries: dict[str, dict] = {}
    by_locale: dict[str, dict[str, object]] = {}

    def ingest_xml_tree(res_root: Path, is_android_res: bool, platforms: list[str]) -> None:
        if not (res_root / "values").is_dir():
            return
        for xml_file in sorted((res_root / "values").glob("strings*.xml")):
            parsed = _parse_xml_file(xml_file, is_android_res=is_android_res)
            for key, info in parsed.items():
                entry: dict[str, object] = {
                    "kind": info["kind"],
                    "common": info["value"],
                    "platforms": list(platforms),
                    "androidFile": xml_file.name,
                }
                if not info["translatable"]:
                    entry["translatable"] = False
                if info["kind"] == "plural":
                    other = info["value"].get("other", "")
                    if not any(
                        kind == "spec" and spec is not None and spec.endswith("d")
                        for kind, spec in gen.tokenize_format_string(other)
                    ):
                        entry["countArg"] = max(1, gen.max_placeholder_index(other))
                en_entries[key] = entry

        for val_dir in sorted(res_root.glob("values-*")):
            if val_dir.name == "values-night":
                continue
            suffix = val_dir.name[len("values-") :]
            locale = ANDROID_DIR_TO_CANONICAL.get(suffix)
            if not locale:
                continue
            loc_map = by_locale.setdefault(locale, {})
            for xml_file in sorted(val_dir.glob("strings*.xml")):
                parsed = _parse_xml_file(xml_file, is_android_res=is_android_res)
                for key, info in parsed.items():
                    loc_map[key] = info["value"]

    ingest_xml_tree(app_dir / "androidApp/src/main/res", is_android_res=True, platforms=["android"])
    ingest_xml_tree(app_dir / "ui/src/commonMain/composeResources", is_android_res=False, platforms=["android", "ios"])

    ios_target = gen.resolve_ios_resources_dir(app_dir)
    if ios_target is not None:
        for lproj in sorted(ios_target.glob("*.lproj")):
            lproj_name = lproj.name[:-6]
            locale = LPROJ_TO_CANONICAL.get(lproj_name)
            strings_path = lproj / "InfoPlist.strings"
            if not locale or not strings_path.is_file():
                continue
            parsed_plist = _parse_lproj_strings(strings_path)
            if locale == "en":
                for key, val in parsed_plist.items():
                    en_entries[key] = {
                        "kind": "string",
                        "ios": val,
                        "platforms": ["ios"],
                        "table": "InfoPlist",
                    }
            else:
                loc_map = by_locale.setdefault(locale, {})
                for key, val in parsed_plist.items():
                    loc_map[key] = {"ios": val}

    (i18n_dir / "en.json").write_text(
        json.dumps({"locale": "en", "entries": en_entries}, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    for locale, loc_entries in sorted(by_locale.items()):
        (i18n_dir / f"{locale}.json").write_text(
            json.dumps({"locale": locale, "entries": loc_entries}, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
    return i18n_dir


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--app", required=True, help="App name or path")
    args = parser.parse_args(argv)
    app_dir = gen.resolve_app_dir(args.app)
    out = migrate_app(app_dir)
    print(f"Bootstrapped {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
