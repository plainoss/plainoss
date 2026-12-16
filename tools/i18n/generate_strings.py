#!/usr/bin/env python3
"""Canonical localization generator and drift gate for PlainOSS mobile apps.

Reads `apps/<app>-mobile/i18n/en.json` and `<locale>.json`, validates schema,
placeholders, CLDR plurals, array lengths, and platform-specific wording, and
generates:
  - Android `androidApp/src/main/res/values*/<androidFile>.xml`
  - Apple `iosApp/<Target>/Localizable.xcstrings` & `InfoPlist.xcstrings`
  - Apple `iosApp/<Target>/GeneratedStringArrays.swift` (when array entries exist)

Usage:
  python3 tools/i18n/generate_strings.py --app <app-or-path> [--check]
  python3 tools/i18n/generate_strings.py --all [--check]
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[2]

VALID_KINDS = frozenset({"string", "plural", "array"})
VALID_PLATFORMS = frozenset({"android", "ios"})
VALID_TABLES = frozenset({"Localizable", "InfoPlist"})
CLDR_PLURAL_CATEGORIES = ("zero", "one", "two", "few", "many", "other")

# Format specifier tokens in canonical strings (stored with unescaped literal '%').
FORMAT_SPEC_RE = re.compile(r"%(?P<arg>\d+\$)?(?P<flags>[-#+ 0,(]*)(?P<width>\d*)(?P<prec>\.\d+)?(?P<conv>[sdfxXc])")

ANDROID_ONLY_TERMS = re.compile(r"\b(Android|Google Play|Play Store|ARCore|Google Maps|AMOLED)\b", re.IGNORECASE)
IOS_ONLY_TERMS = re.compile(r"\b(iOS|App Store|ARKit|iPhone|iPadOS)\b", re.IGNORECASE)

# Canonical locale -> (Android values suffix or "" for base, Apple .xcstrings locale code)
LOCALE_MAP: dict[str, tuple[str, str]] = {
    "en": ("", "en"),
    "ar": ("ar", "ar"),
    "bn": ("bn", "bn"),
    "de": ("de", "de"),
    "es": ("es", "es"),
    "es-419": ("b+es+419", "es-419"),
    "es-ES": ("es-rES", "es-ES"),
    "fr": ("fr", "fr"),
    "hi": ("hi", "hi"),
    "id": ("in", "id"),
    "in": ("in", "id"),
    "it": ("it", "it"),
    "ja": ("ja", "ja"),
    "ko": ("ko", "ko"),
    "mr": ("mr", "mr"),
    "pt": ("pt", "pt"),
    "pt-BR": ("pt-rBR", "pt-BR"),
    "pt-PT": ("pt-rPT", "pt-PT"),
    "ru": ("ru", "ru"),
    "ta": ("ta", "ta"),
    "te": ("te", "te"),
    "tr": ("tr", "tr"),
    "ur": ("ur", "ur"),
    "vi": ("vi", "vi"),
    "zh-CN": ("zh-rCN", "zh-Hans"),
    "zh-Hans": ("zh-rCN", "zh-Hans"),
    "zh-TW": ("zh-rTW", "zh-Hant"),
    "zh-Hant": ("zh-rTW", "zh-Hant"),
}

REGIONAL_PARENT: dict[str, str] = {
    "pt-BR": "pt",
    "pt-PT": "pt",
    "es-419": "es",
    "es-ES": "es",
}


@dataclass(frozen=True)
class CanonicalEntry:
    key: str
    kind: str
    platforms: tuple[str, ...]
    translatable: bool
    table: str
    android_file: str
    count_arg: int | None
    common: object | None
    android: object | None
    ios: object | None


def resolve_app_dir(app_arg: str) -> Path:
    candidate = Path(app_arg)
    if candidate.is_dir():
        return candidate.resolve()
    by_name = ROOT / "apps" / f"{app_arg}-mobile"
    if by_name.is_dir():
        return by_name.resolve()
    by_raw = ROOT / "apps" / app_arg
    if by_raw.is_dir():
        return by_raw.resolve()
    raise FileNotFoundError(f"App directory not found for {app_arg!r}")


def tokenize_format_string(text: str) -> list[tuple[str, str | None]]:
    """Splits a canonical string into [('lit', text) | ('spec', specifier_text), ...].

    Note: canonical strings store literal '%' unescaped. In sequences like '%%1$d'
    (Turkish '%<num>'), index 0 is a literal '%' and index 1 starts '%1$d'.
    """
    tokens: list[tuple[str, str | None]] = []
    buf: list[str] = []
    i = 0
    n = len(text)
    while i < n:
        if text[i] == "%":
            match = FORMAT_SPEC_RE.match(text, i)
            if match:
                if buf:
                    tokens.append(("lit", "".join(buf)))
                    buf.clear()
                tokens.append(("spec", match.group(0)))
                i = match.end()
                continue
        buf.append(text[i])
        i += 1
    if buf:
        tokens.append(("lit", "".join(buf)))
    return tokens


def extract_placeholders(text: str) -> list[str]:
    return sorted(spec for kind, spec in tokenize_format_string(text) if kind == "spec" and spec is not None)


def has_placeholders(text: str) -> bool:
    return any(kind == "spec" for kind, _ in tokenize_format_string(text))


def max_placeholder_index(text: str) -> int:
    highest = 0
    positional_count = 0
    for kind, spec in tokenize_format_string(text):
        if kind != "spec" or spec is None:
            continue
        positional_count += 1
        m = FORMAT_SPEC_RE.match(spec)
        if m and m.group("arg"):
            highest = max(highest, int(m.group("arg")[:-1]))
    return max(highest, positional_count)


def format_android_text(text: str) -> tuple[str, bool]:
    """Converts canonical string into Android XML text and returns (xml_text, formatted_flag)."""
    tokens = tokenize_format_string(text)
    formatted = any(kind == "spec" for kind, _ in tokens)
    has_literal_percent = any(kind == "lit" and "%" in part for kind, part in tokens if part)

    parts: list[str] = []
    for kind, part in tokens:
        if part is None:
            continue
        if kind == "spec":
            parts.append(part)
        else:
            chunk = part.replace("%", "%%") if formatted else part
            parts.append(chunk)
    joined = "".join(parts)

    # Escape XML & Android resource special sequences while preserving Unicode chars.
    joined = joined.replace("\\", "\\\\")
    joined = joined.replace("\n", "\\n").replace("\t", "\\t")
    joined = joined.replace("'", "\\'").replace('"', '\\"')
    joined = escape(joined)
    if joined.startswith(" ") or joined.endswith(" "):
        joined = f'"{joined}"'
    # If there is a literal '%' with no format placeholders, aapt2 requires formatted="false"
    # so e.g. "100% safe" is not parsed as "% s".
    needs_unformatted_attr = (not formatted) and has_literal_percent
    return joined, not needs_unformatted_attr


def _convert_spec_to_apple(spec: str) -> str:
    match = FORMAT_SPEC_RE.match(spec)
    assert match is not None
    arg = match.group("arg") or ""
    flags = match.group("flags") or ""
    width = match.group("width") or ""
    prec = match.group("prec") or ""
    conv = match.group("conv")
    if conv == "s":
        apple_conv = "@"
    elif conv == "d":
        apple_conv = "lld"
    else:
        apple_conv = conv
    return f"%{arg}{flags}{width}{prec}{apple_conv}"


def format_ios_text(text: str) -> str:
    """Converts canonical string into Apple .xcstrings format string."""
    tokens = tokenize_format_string(text)
    formatted = any(kind == "spec" for kind, _ in tokens)
    parts: list[str] = []
    for kind, part in tokens:
        if part is None:
            continue
        if kind == "spec":
            parts.append(_convert_spec_to_apple(part))
        else:
            parts.append(part.replace("%", "%%") if formatted else part)
    return "".join(parts)


def _iter_strings_in_value(value: object) -> list[str]:
    if isinstance(value, str):
        return [value]
    if isinstance(value, list):
        return [item for item in value if isinstance(item, str)]
    if isinstance(value, dict):
        return [v for v in value.values() if isinstance(v, str)]
    return []


def check_platform_terms(key: str, locale: str, scope: str, value: object) -> list[str]:
    problems: list[str] = []
    for text in _iter_strings_in_value(value):
        if scope in ("common", "ios"):
            m = ANDROID_ONLY_TERMS.search(text)
            if m:
                problems.append(f"{locale}.{key} ({scope}): contains Android-only term {m.group(0)!r}")
        if scope in ("common", "android"):
            m = IOS_ONLY_TERMS.search(text)
            if m:
                problems.append(f"{locale}.{key} ({scope}): contains iOS-only term {m.group(0)!r}")
    return problems


def parse_en_entries(data: dict) -> tuple[dict[str, CanonicalEntry], list[str]]:
    problems: list[str] = []
    raw_entries = data.get("entries")
    if not isinstance(raw_entries, dict) or not raw_entries:
        return {}, ["en.json must contain a non-empty 'entries' object"]

    entries: dict[str, CanonicalEntry] = {}
    for key, raw in raw_entries.items():
        if isinstance(raw, str):
            raw = {"kind": "string", "common": raw}
        if not isinstance(raw, dict):
            problems.append(f"en.{key}: entry must be an object or string")
            continue

        kind = raw.get("kind", "string")
        if kind not in VALID_KINDS:
            problems.append(f"en.{key}: invalid kind {kind!r}")
            continue

        table = raw.get("table", "Localizable")
        if table not in VALID_TABLES:
            problems.append(f"en.{key}: invalid table {table!r}")
            continue

        default_platforms = ["ios"] if table == "InfoPlist" else ["android", "ios"]
        platforms_raw = raw.get("platforms", default_platforms)
        if not isinstance(platforms_raw, list) or not platforms_raw or not set(platforms_raw).issubset(VALID_PLATFORMS):
            problems.append(f"en.{key}: invalid platforms {platforms_raw!r}")
            continue
        platforms = tuple(platforms_raw)

        translatable = bool(raw.get("translatable", True))
        android_file = raw.get("androidFile", "strings.xml")
        if not isinstance(android_file, str) or not android_file.endswith(".xml"):
            problems.append(f"en.{key}: invalid androidFile {android_file!r}")
            continue

        count_arg = raw.get("countArg")
        if count_arg is not None and (not isinstance(count_arg, int) or count_arg < 1):
            problems.append(f"en.{key}: countArg must be a positive integer")
            continue

        common = raw.get("common")
        android = raw.get("android")
        ios = raw.get("ios")
        if common is None and android is None and ios is None:
            problems.append(f"en.{key}: must provide 'common' or platform-specific 'android'/'ios' value")
            continue
        if common is None:
            if "android" in platforms and android is None:
                problems.append(f"en.{key}: missing 'android' value for platform 'android'")
            if "ios" in platforms and ios is None:
                problems.append(f"en.{key}: missing 'ios' value for platform 'ios'")

        for scope_name, val in (("common", common), ("android", android), ("ios", ios)):
            if val is None:
                continue
            problems.extend(_validate_entry_value("en", key, kind, val))
            problems.extend(check_platform_terms(key, "en", scope_name, val))

        entries[key] = CanonicalEntry(
            key=key,
            kind=kind,
            platforms=platforms,
            translatable=translatable,
            table=table,
            android_file=android_file,
            count_arg=count_arg,
            common=common,
            android=android,
            ios=ios,
        )
    return entries, problems


def _validate_entry_value(locale: str, key: str, kind: str, value: object) -> list[str]:
    problems: list[str] = []
    if kind == "string":
        if not isinstance(value, str):
            problems.append(f"{locale}.{key}: expected string, got {type(value).__name__}")
        elif not value.strip():
            problems.append(f"{locale}.{key}: string value is empty")
    elif kind == "array":
        if not isinstance(value, list) or not value or not all(isinstance(item, str) for item in value):
            problems.append(f"{locale}.{key}: expected non-empty list of strings")
        elif any(not item.strip() for item in value):
            problems.append(f"{locale}.{key}: array contains empty item")
    elif kind == "plural":
        if not isinstance(value, dict):
            problems.append(f"{locale}.{key}: expected plural object")
        else:
            bad_cats = set(value.keys()) - set(CLDR_PLURAL_CATEGORIES)
            if bad_cats:
                problems.append(f"{locale}.{key}: invalid plural category {sorted(bad_cats)}")
            if "other" not in value:
                problems.append(f"{locale}.{key}: plural missing required 'other' category")
            for cat, text in value.items():
                if not isinstance(text, str) or not text.strip():
                    problems.append(f"{locale}.{key}[{cat}]: plural value must be a non-empty string")
    return problems


def _extract_translation_variants(raw_val: object) -> tuple[object | None, object | None, object | None, bool]:
    """Returns (common, android, ios, is_variant_dict)."""
    if isinstance(raw_val, dict) and any(k in raw_val for k in ("common", "android", "ios")):
        return raw_val.get("common"), raw_val.get("android"), raw_val.get("ios"), True
    return raw_val, None, None, False


def _resolve_platform_value(entry_or_variants: tuple[object | None, object | None, object | None], platform: str) -> object | None:
    common, android, ios = entry_or_variants
    specific = android if platform == "android" else ios
    return specific if specific is not None else common


def load_locale_bundle(i18n_dir: Path) -> tuple[dict[str, CanonicalEntry], dict[str, dict[str, tuple[object | None, object | None, object | None]]], list[str]]:
    problems: list[str] = []
    en_path = i18n_dir / "en.json"
    if not en_path.is_file():
        return {}, {}, [f"Missing {en_path}"]
    en_data = json.loads(en_path.read_text(encoding="utf-8"))
    en_entries, en_problems = parse_en_entries(en_data)
    problems.extend(en_problems)

    translations: dict[str, dict[str, tuple[object | None, object | None, object | None]]] = {}
    locale_files = sorted(p for p in i18n_dir.glob("*.json") if p.name not in ("en.json", "config.json"))
    raw_by_locale: dict[str, dict] = {}
    for path in locale_files:
        locale = path.stem
        if locale not in LOCALE_MAP:
            problems.append(f"{path.name}: unsupported locale {locale!r}")
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        raw_entries = data.get("entries")
        if not isinstance(raw_entries, dict):
            problems.append(f"{path.name}: must contain 'entries' object")
            continue
        raw_by_locale[locale] = raw_entries

    # Validate non-regional locales first, then regional overrides.
    ordered_locales = sorted(raw_by_locale.keys(), key=lambda l: (1 if l in REGIONAL_PARENT else 0, l))
    for locale in ordered_locales:
        raw_entries = raw_by_locale[locale]
        parent = REGIONAL_PARENT.get(locale)
        is_regional_override = parent is not None and parent in translations
        parsed: dict[str, tuple[object | None, object | None, object | None]] = {}

        for key in sorted(raw_entries.keys()):
            if key not in en_entries:
                problems.append(f"{locale}.json: extra key {key!r} not in en.json")
                continue
            en_entry = en_entries[key]
            common, android, ios, is_dict = _extract_translation_variants(raw_entries[key])
            parsed[key] = (common, android, ios)

            scopes = [("common", common), ("android", android), ("ios", ios)] if is_dict else [("common", common)]
            for scope_name, val in scopes:
                if val is None:
                    continue
                problems.extend(_validate_entry_value(locale, key, en_entry.kind, val))
                problems.extend(check_platform_terms(key, locale, scope_name, val))

            for platform in en_entry.platforms:
                tr_val = _resolve_platform_value((common, android, ios), platform)
                en_val = _resolve_platform_value((en_entry.common, en_entry.android, en_entry.ios), platform)
                if tr_val is None or en_val is None:
                    if is_dict and platform in en_entry.platforms:
                        problems.append(f"{locale}.{key}: missing value for platform {platform!r}")
                    continue
                if en_entry.kind == "string" and isinstance(tr_val, str) and isinstance(en_val, str):
                    if extract_placeholders(tr_val) != extract_placeholders(en_val):
                        problems.append(
                            f"{locale}.{key} ({platform}): placeholders {extract_placeholders(tr_val)} != {extract_placeholders(en_val)}"
                        )
                elif en_entry.kind == "array" and isinstance(tr_val, list) and isinstance(en_val, list):
                    if len(tr_val) != len(en_val):
                        problems.append(f"{locale}.{key} ({platform}): array length {len(tr_val)} != {len(en_val)}")
                elif en_entry.kind == "plural" and isinstance(tr_val, dict) and isinstance(en_val, dict):
                    en_ph = extract_placeholders(en_val.get("other", ""))
                    for cat, txt in tr_val.items():
                        if isinstance(txt, str) and extract_placeholders(txt) != en_ph:
                            problems.append(
                                f"{locale}.{key}[{cat}] ({platform}): placeholders {extract_placeholders(txt)} != {en_ph}"
                            )

        if not is_regional_override:
            for key, en_entry in en_entries.items():
                if en_entry.translatable and key not in parsed:
                    problems.append(f"{locale}.json: missing translatable key {key!r}")

        translations[locale] = parsed

    return en_entries, translations, problems


def _render_android_xml(
    entries: list[CanonicalEntry],
    locale: str,
    locale_translations: dict[str, tuple[object | None, object | None, object | None]],
    parent_translations: dict[str, tuple[object | None, object | None, object | None]] | None,
) -> str:
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Generated by tools/i18n/generate_strings.py; do not edit directly. -->", "<resources>"]
    for entry in entries:
        if locale != "en" and not entry.translatable:
            continue
        if locale == "en":
            val = _resolve_platform_value((entry.common, entry.android, entry.ios), "android")
        else:
            variants = locale_translations.get(entry.key)
            if variants is None and parent_translations is not None:
                variants = parent_translations.get(entry.key)
            val = _resolve_platform_value(variants, "android") if variants is not None else None
        if val is None:
            continue

        translatable_attr = ' translatable="false"' if (locale == "en" and not entry.translatable) else ""
        if entry.kind == "string":
            assert isinstance(val, str)
            xml_text, formatted_flag = format_android_text(val)
            fmt_attr = ' formatted="false"' if not formatted_flag else ""
            lines.append(f'    <string name="{entry.key}"{translatable_attr}{fmt_attr}>{xml_text}</string>')
        elif entry.kind == "array":
            assert isinstance(val, list)
            lines.append(f'    <string-array name="{entry.key}"{translatable_attr}>')
            for item in val:
                xml_item, _ = format_android_text(item)
                lines.append(f"        <item>{xml_item}</item>")
            lines.append("    </string-array>")
        elif entry.kind == "plural":
            assert isinstance(val, dict)
            lines.append(f'    <plurals name="{entry.key}"{translatable_attr}>')
            for cat in CLDR_PLURAL_CATEGORIES:
                if cat in val:
                    xml_item, _ = format_android_text(val[cat])
                    lines.append(f'        <item quantity="{cat}">{xml_item}</item>')
            lines.append("    </plurals>")
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def _ios_plural_localization(en_entry: CanonicalEntry, val: dict[str, str]) -> dict:
    sample = val.get("other", "")
    converted_variations = {
        cat: {"stringUnit": {"state": "translated", "value": format_ios_text(val[cat])}}
        for cat in CLDR_PLURAL_CATEGORIES
        if cat in val
    }
    # Determine whether plural needs substitutions (%#@count@) because count is formatted as %s
    # (like AR Ruler's %1$s/%2$s plurals and Speedometer's %1$s plurals) vs direct integer %d.
    tokens = tokenize_format_string(sample)
    has_int_spec = any(
        kind == "spec" and spec is not None and spec.endswith("d")
        for kind, spec in tokens
    )
    use_substitutions = (en_entry.count_arg is not None and not has_int_spec) or not has_int_spec
    if use_substitutions:
        arg_num = max_placeholder_index(sample) + 1
        return {
            "stringUnit": {"state": "translated", "value": "%#@count@"},
            "substitutions": {
                "count": {
                    "argNum": arg_num,
                    "formatSpecifier": "lld",
                    "variations": {
                        "plural": converted_variations,
                    },
                }
            },
        }
    return {
        "variations": {
            "plural": converted_variations,
        }
    }


def _build_xcstrings(
    entries: list[CanonicalEntry],
    translations: dict[str, dict[str, tuple[object | None, object | None, object | None]]],
) -> dict:
    strings_obj: dict[str, dict] = {}
    for entry in entries:
        en_val = _resolve_platform_value((entry.common, entry.android, entry.ios), "ios")
        if en_val is None:
            continue

        if entry.kind == "array":
            assert isinstance(en_val, list)
            for idx, item in enumerate(en_val):
                indexed_key = f"{entry.key}_{idx}"
                locs: dict[str, dict] = {
                    "en": {"stringUnit": {"state": "translated", "value": format_ios_text(item)}}
                }
                if entry.translatable:
                    for locale, loc_entries in sorted(translations.items()):
                        parent = REGIONAL_PARENT.get(locale)
                        variants = loc_entries.get(entry.key)
                        if variants is None and parent and parent in translations:
                            variants = translations[parent].get(entry.key)
                        if variants is None:
                            continue
                        tr_val = _resolve_platform_value(variants, "ios")
                        if isinstance(tr_val, list) and idx < len(tr_val):
                            _, apple_loc = LOCALE_MAP[locale]
                            locs[apple_loc] = {
                                "stringUnit": {"state": "translated", "value": format_ios_text(tr_val[idx])}
                            }
                strings_obj[indexed_key] = _xcstrings_entry(locs, entry.translatable)
            continue

        locs = {}
        if entry.kind == "string":
            assert isinstance(en_val, str)
            locs["en"] = {"stringUnit": {"state": "translated", "value": format_ios_text(en_val)}}
        elif entry.kind == "plural":
            assert isinstance(en_val, dict)
            locs["en"] = _ios_plural_localization(entry, en_val)

        if entry.translatable:
            for locale, loc_entries in sorted(translations.items()):
                parent = REGIONAL_PARENT.get(locale)
                variants = loc_entries.get(entry.key)
                if variants is None and parent and parent in translations:
                    variants = translations[parent].get(entry.key)
                if variants is None:
                    continue
                tr_val = _resolve_platform_value(variants, "ios")
                if tr_val is None:
                    continue
                _, apple_loc = LOCALE_MAP[locale]
                if entry.kind == "string" and isinstance(tr_val, str):
                    locs[apple_loc] = {"stringUnit": {"state": "translated", "value": format_ios_text(tr_val)}}
                elif entry.kind == "plural" and isinstance(tr_val, dict):
                    locs[apple_loc] = _ios_plural_localization(entry, tr_val)

        strings_obj[entry.key] = _xcstrings_entry(locs, entry.translatable)

    return {
        "sourceLanguage": "en",
        "strings": strings_obj,
        "version": "1.0",
    }


def _xcstrings_entry(localizations: dict, translatable: bool) -> dict:
    obj: dict[str, object] = {}
    if not translatable:
        obj["shouldTranslate"] = False
    obj["localizations"] = localizations
    return obj


def _to_camel_case(snake: str) -> str:
    parts = [p for p in re.split(r"[_\-.]+", snake) if p]
    if not parts:
        return snake
    return parts[0] + "".join(p[:1].upper() + p[1:] for p in parts[1:])


def _render_swift_arrays(entries: list[CanonicalEntry]) -> str:
    array_entries = [e for e in entries if e.kind == "array" and "ios" in e.platforms]
    if not array_entries:
        return ""
    lines = [
        "// Generated by tools/i18n/generate_strings.py; do not edit directly.",
        "import Foundation",
        "",
        "public enum GeneratedStringArrays {",
    ]
    for entry in array_entries:
        en_val = _resolve_platform_value((entry.common, entry.android, entry.ios), "ios")
        assert isinstance(en_val, list)
        prop_name = _to_camel_case(entry.key)
        lines.append(f"    public static var {prop_name}: [String] {{")
        lines.append("        [")
        for idx, item in enumerate(en_val):
            escaped_default = item.replace("\\", "\\\\").replace('"', '\\"')
            lines.append(
                f'            String(localized: "{entry.key}_{idx}", defaultValue: "{escaped_default}", table: "{entry.table}", bundle: .main),'
            )
        lines.append("        ]")
        lines.append("    }")
    lines.append("}")
    return "\n".join(lines) + "\n"


def resolve_ios_resources_dir(app_dir: Path) -> Path | None:
    i18n_cfg = app_dir / "i18n/config.json"
    if i18n_cfg.is_file():
        cfg = json.loads(i18n_cfg.read_text(encoding="utf-8"))
        if cfg.get("iosResourcesDir"):
            return app_dir / cfg["iosResourcesDir"]
    ios_dir = app_dir / "iosApp"
    if not ios_dir.is_dir():
        return None
    plists = sorted(ios_dir.glob("*/Info.plist"))
    if plists:
        return plists[0].parent
    for child in sorted(ios_dir.iterdir()):
        if child.is_dir() and not child.name.endswith((".xcodeproj", "Tests")) and child.name not in ("appstore", "scripts", "Vendor"):
            return child
    return None


def compute_expected_files(app_dir: Path) -> tuple[dict[Path, str], list[str]]:
    i18n_dir = app_dir / "i18n"
    en_entries, translations, problems = load_locale_bundle(i18n_dir)
    if problems:
        return {}, problems

    expected: dict[Path, str] = {}
    res_dir = app_dir / "androidApp/src/main/res"

    # Group Android entries by androidFile
    android_by_file: dict[str, list[CanonicalEntry]] = {}
    for entry in en_entries.values():
        if "android" in entry.platforms:
            android_by_file.setdefault(entry.android_file, []).append(entry)

    for android_file, file_entries in sorted(android_by_file.items()):
        expected[res_dir / "values" / android_file] = _render_android_xml(file_entries, "en", {}, None)
        for locale, loc_entries in sorted(translations.items()):
            parent = REGIONAL_PARENT.get(locale)
            parent_entries = translations.get(parent) if parent else None
            # Only emit regional override Android file if it actually overrides an Android key in this file.
            if parent and parent_entries is not None:
                overrides_android = any(
                    e.key in loc_entries and "android" in e.platforms and _resolve_platform_value(loc_entries[e.key], "android") is not None
                    for e in file_entries
                )
                if not overrides_android:
                    continue
            has_translatable = any(e.translatable for e in file_entries)
            if not has_translatable:
                continue
            android_suffix, _ = LOCALE_MAP[locale]
            folder = f"values-{android_suffix}" if android_suffix else "values"
            expected[res_dir / folder / android_file] = _render_android_xml(
                file_entries, locale, loc_entries, parent_entries
            )

    ios_target_dir = resolve_ios_resources_dir(app_dir)
    if ios_target_dir is not None:
        ios_entries = [e for e in en_entries.values() if "ios" in e.platforms]
        for table in ("Localizable", "InfoPlist"):
            table_entries = [e for e in ios_entries if e.table == table]
            if table_entries:
                catalog = _build_xcstrings(table_entries, translations)
                expected[ios_target_dir / f"{table}.xcstrings"] = (
                    json.dumps(catalog, indent=2, ensure_ascii=False) + "\n"
                )
        arrays_swift = _render_swift_arrays(ios_entries)
        if arrays_swift:
            expected[ios_target_dir / "GeneratedStringArrays.swift"] = arrays_swift

    return expected, []


def process_app(app_dir: Path, check: bool) -> list[str]:
    expected, problems = compute_expected_files(app_dir)
    if problems:
        return problems
    drift: list[str] = []
    for path, content in sorted(expected.items()):
        rel = path.relative_to(app_dir)
        if check:
            if not path.is_file():
                drift.append(f"{rel}: missing generated file (run generate_strings.py)")
            else:
                actual = path.read_text(encoding="utf-8")
                if actual != content:
                    drift.append(f"{rel}: out of sync with i18n/ (run generate_strings.py)")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
            # Validate generated Android XML parses cleanly.
            if path.suffix == ".xml":
                ET.fromstring(content)
    return drift


def discover_i18n_apps() -> list[Path]:
    apps_dir = ROOT / "apps"
    if not apps_dir.is_dir():
        return []
    return sorted(p for p in apps_dir.glob("*-mobile") if (p / "i18n/en.json").is_file())


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--app", help="App name (e.g. ar-ruler) or path (e.g. apps/ar-ruler-mobile)")
    group.add_argument("--all", action="store_true", help="Check/generate all apps that have an i18n/ directory")
    parser.add_argument("--check", action="store_true", help="Verify generated files match i18n/ without writing")
    args = parser.parse_args(argv)

    app_dirs = discover_i18n_apps() if args.all else [resolve_app_dir(args.app)]
    if not app_dirs:
        print("No apps with i18n/en.json found; skipping.")
        return 0

    total_problems = 0
    for app_dir in app_dirs:
        problems = process_app(app_dir, check=args.check)
        label = app_dir.name
        if problems:
            total_problems += len(problems)
            print(f"{label}: {len(problems)} problem(s)")
            for problem in problems:
                print(f"  {problem}")
        else:
            action = "ok" if args.check else "generated"
            print(f"{label}: {action}")
    return 1 if total_problems else 0


if __name__ == "__main__":
    sys.exit(main())
