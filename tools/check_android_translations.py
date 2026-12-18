#!/usr/bin/env python3
"""Checks translated string resources against the English ones.

For every values-<locale>/strings*.xml file it reports missing or extra keys, placeholder
mismatches (%1$s, %d, ...), string-array size mismatches, apostrophe escaping and XML errors.
It covers Android resources (androidApp/src/main/res, apostrophes escaped as \\', Java
String.format placeholders) and Compose Multiplatform resources
(ui/src/commonMain/composeResources, plain apostrophes and Compose %<n>$[ds] placeholders,
since Compose shows a backslash literally and uses its own simple formatter). The ui module's
build adds the values-id and values-b+zh+Hant copies Compose needs, so they are not required in
the source tree.

It also checks every Play store listing and release note against Google Play's length limits,
and with --check-ios-lproj checks iOS <locale>.lproj/InfoPlist.strings against
CFBundleLocalizations in Info.plist.

Usage: python3 tools/check_android_translations.py [--check-ios-lproj] <app dir> [locale ...]
       e.g. python3 tools/check_android_translations.py apps/ar-ruler-mobile de fr
Exit code 1 on any problem.
"""
import argparse
import json
import plistlib
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

PLAY_LIMITS = {
    "title.txt": 30,
    "short-description.txt": 80,
    "full-description.txt": 4000,
    "default.txt": 500,
    "internal.txt": 500,
}
JAVA_PLACEHOLDER = re.compile(r"%(\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXc%]")
COMPOSE_PLACEHOLDER = re.compile(r"%(\d+)\$[ds]")
STRINGS_ENTRY = re.compile(r'"((?:[^"\\]|\\.)*)"\s*=\s*"((?:[^"\\]|\\.)*)"\s*;')


def load(path: Path) -> dict:
    root = ET.parse(path).getroot()
    out = {}
    for el in root:
        name = el.get("name")
        if el.get("translatable") == "false":
            continue
        if el.tag == "string":
            out[name] = ("string", "".join(el.itertext()))
        elif el.tag == "string-array":
            out[name] = ("array", ["".join(i.itertext()) for i in el.findall("item")])
        elif el.tag == "plurals":
            out[name] = ("plurals", {i.get("quantity"): "".join(i.itertext()) for i in el.findall("item")})
    return out


def placeholders(text: str, pattern: re.Pattern) -> list:
    return sorted(m.group(0) for m in pattern.finditer(text) if m.group(0) != "%%")


def raw_apostrophe_problems(path: Path, escaped: bool) -> list:
    problems = []
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        body = re.sub(r"<[^>]+>", "", line)
        if line.strip().startswith("<!--"):
            continue
        if escaped and re.search(r"(?<!\\)'", body):
            problems.append(f"line {n}: unescaped apostrophe (use \\')")
        if not escaped and "\\'" in body:
            problems.append(f"line {n}: escaped apostrophe (Compose resources take a plain ')")
        if not escaped and re.search(r'>"[^<]*"</(string|item)>', line):
            problems.append(f"line {n}: value in double quotes (Compose shows them; spaces are kept without quotes)")
    return problems


def check(res: Path, locale: str, is_android_res: bool) -> list:
    problems = []
    escaped = is_android_res
    pattern = JAVA_PLACEHOLDER if is_android_res else COMPOSE_PLACEHOLDER
    for src in sorted(res.glob("values/strings*.xml")):
        dst = res / f"values-{locale}" / src.name
        if not dst.exists():
            problems.append(f"{dst.relative_to(res)}: missing file")
            continue
        try:
            en, tr = load(src), load(dst)
        except ET.ParseError as e:
            problems.append(f"{dst.relative_to(res)}: XML error {e}")
            continue
        where = dst.relative_to(res)
        problems += [f"{where}: {p}" for p in raw_apostrophe_problems(dst, escaped)]
        for key in en.keys() - tr.keys():
            problems.append(f"{where}: missing {key}")
        for key in tr.keys() - en.keys():
            problems.append(f"{where}: extra {key}")
        for key in en.keys() & tr.keys():
            kind, value = en[key]
            tkind, tvalue = tr[key]
            if kind != tkind:
                problems.append(f"{where}: {key} is a {tkind}, expected {kind}")
            elif kind == "string":
                if not tvalue.strip():
                    problems.append(f"{where}: {key} is empty")
                if placeholders(value, pattern) != placeholders(tvalue, pattern):
                    problems.append(
                        f"{where}: {key} placeholders {placeholders(tvalue, pattern)} != {placeholders(value, pattern)}"
                    )
            elif kind == "array" and len(value) != len(tvalue):
                problems.append(f"{where}: {key} has {len(tvalue)} items, expected {len(value)}")
            elif kind == "plurals":
                want = placeholders(value.get("other", ""), pattern)
                for q, t in tvalue.items():
                    if placeholders(t, pattern) != want:
                        problems.append(f"{where}: {key}[{q}] placeholders {placeholders(t, pattern)} != {want}")
    return problems


def check_play(play: Path) -> list:
    problems = []
    for path in sorted(play.glob("*/*/*.txt")):
        limit = PLAY_LIMITS.get(path.name)
        if limit is None:
            continue
        length = len(path.read_text(encoding="utf-8").strip())
        if length > limit:
            problems.append(f"{path.relative_to(play)}: {length} characters, limit {limit}")
    return problems


def _strip_strings_comments(text: str) -> str:
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return re.sub(r"(?m)^\s*//.*$", "", text)


def parse_ios_strings(path: Path) -> tuple[dict[str, str], list[str]]:
    raw = _strip_strings_comments(path.read_text(encoding="utf-8"))
    entries: dict[str, str] = {}
    pos = 0
    problems = []
    for match in STRINGS_ENTRY.finditer(raw):
        between = raw[pos:match.start()].strip()
        if between:
            problems.append(f"unparseable content before {match.group(1)!r}: {between[:40]!r}")
        key, val = match.group(1), match.group(2)
        if key in entries:
            problems.append(f"duplicate key {key}")
        entries[key] = val
        pos = match.end()
    trailing = raw[pos:].strip()
    if trailing:
        problems.append(f"unparseable trailing content: {trailing[:40]!r}")
    return entries, problems


def _check_xcstrings_file(xc_path: Path, app: Path, cf_locales: list[str], locales_filter: list[str]) -> list[str]:
    problems = []
    try:
        doc = json.loads(xc_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{xc_path.relative_to(app)}: invalid xcstrings JSON ({exc})"]
    strings = doc.get("strings") or {}
    if not isinstance(strings, dict):
        return [f"{xc_path.relative_to(app)}: missing 'strings' object"]
    target_locales = [loc for loc in cf_locales if not locales_filter or loc in locales_filter]
    where = xc_path.relative_to(app)
    for key, entry in sorted(strings.items()):
        if not isinstance(entry, dict):
            continue
        if entry.get("shouldTranslate") is False:
            continue
        locs = entry.get("localizations") or {}
        if "en" not in locs:
            problems.append(f"{where}: {key} missing 'en' localization")
            continue
        for loc in target_locales:
            if loc not in locs:
                problems.append(f"{where}: {key} missing localization for {loc!r}")
                continue
            loc_obj = locs[loc]
            unit_val = ((loc_obj.get("stringUnit") or {}).get("value") or "").strip()
            variations = (loc_obj.get("variations") or {}).get("plural") or {}
            substitutions = loc_obj.get("substitutions") or {}
            if not unit_val and not variations and not substitutions:
                problems.append(f"{where}: {key}[{loc}] is empty")
    return problems


def check_ios_lproj(app: Path, locales_filter: list[str]) -> list:
    problems = []
    ios_dir = app / "iosApp"
    if not ios_dir.is_dir():
        return problems
    plists = sorted(ios_dir.glob("*/Info.plist"))
    if not plists:
        return problems
    for plist_path in plists:
        target_dir = plist_path.parent
        plist = plistlib.loads(plist_path.read_bytes())
        cf_locales = plist.get("CFBundleLocalizations") or []
        if not isinstance(cf_locales, list) or not all(isinstance(loc, str) for loc in cf_locales):
            problems.append(f"{plist_path.relative_to(app)}: invalid CFBundleLocalizations")
            continue
        if not cf_locales:
            problems.append(f"{plist_path.relative_to(app)}: missing CFBundleLocalizations")
            continue

        info_xc = target_dir / "InfoPlist.xcstrings"
        localizable_xc = target_dir / "Localizable.xcstrings"
        if info_xc.is_file() or localizable_xc.is_file():
            if info_xc.is_file():
                problems += _check_xcstrings_file(info_xc, app, cf_locales, locales_filter)
            if localizable_xc.is_file():
                problems += _check_xcstrings_file(localizable_xc, app, cf_locales, locales_filter)
            continue

        lproj_dirs = {p.name[:-6]: p for p in target_dir.glob("*.lproj") if p.is_dir()}
        if not locales_filter:
            for extra in sorted(lproj_dirs.keys() - set(cf_locales)):
                problems.append(f"{(target_dir / (extra + '.lproj')).relative_to(app)}: not listed in CFBundleLocalizations")
        en_strings = target_dir / "en.lproj/InfoPlist.strings"
        en_entries: dict[str, str] | None = None
        if en_strings.is_file():
            en_entries, en_problems = parse_ios_strings(en_strings)
            problems += [f"{en_strings.relative_to(app)}: {p}" for p in en_problems]
        target_locales = [loc for loc in cf_locales if not locales_filter or loc in locales_filter]
        for loc in target_locales:
            strings_path = target_dir / f"{loc}.lproj/InfoPlist.strings"
            where = strings_path.relative_to(app)
            if not strings_path.is_file():
                problems.append(f"{where}: missing InfoPlist.strings for CFBundleLocalizations entry {loc!r}")
                continue
            entries, parse_problems = parse_ios_strings(strings_path)
            problems += [f"{where}: {p}" for p in parse_problems]
            for key, val in entries.items():
                if not val.strip():
                    problems.append(f"{where}: {key} is empty")
            if en_entries is not None and loc != "en":
                for key in sorted(en_entries.keys() - entries.keys()):
                    problems.append(f"{where}: missing {key}")
                for key in sorted(entries.keys() - en_entries.keys()):
                    problems.append(f"{where}: extra {key}")
    return problems


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("app", type=Path, help="App directory (e.g. apps/ar-ruler-mobile)")
    parser.add_argument("locales", nargs="*", help="Optional locale filter")
    parser.add_argument("--check-ios-lproj", action="store_true",
                        help="Verify iOS <locale>.lproj/InfoPlist.strings against CFBundleLocalizations")
    args = parser.parse_args(argv)

    app = args.app.resolve()
    locales_filter = args.locales
    res_dir = app / "androidApp/src/main/res"
    compose_res_dir = app / "ui/src/commonMain/composeResources"
    play_dir = app / "androidApp/src/main/play"
    if not (res_dir / "values").is_dir():
        sys.exit(f"{res_dir / 'values'} not found: is {app} an app directory?")

    total = 0
    for res in (res_dir, compose_res_dir):
        if not (res / "values").is_dir():
            continue
        is_android_res = res == res_dir
        found = sorted(p.name[len("values-"):] for p in res.glob("values-*") if p.name != "values-night")
        locales = [l for l in found if l in locales_filter] if locales_filter else found
        print(f"{res.relative_to(app)}:")
        problems = [
            f"values/{f.name}: {p}"
            for f in sorted(res.glob("values/strings*.xml"))
            for p in raw_apostrophe_problems(f, is_android_res)
        ]
        if problems:
            total += len(problems)
            print(f"  values: {len(problems)} problem(s)")
            for p in problems:
                print("    " + p)
        for locale in locales:
            problems = check(res, locale, is_android_res)
            total += len(problems)
            print(f"  {locale}: {'ok' if not problems else f'{len(problems)} problem(s)'}")
            for p in problems:
                print("    " + p)
    if not locales_filter:
        problems = check_play(play_dir)
        total += len(problems)
        print(f"play listings: {'ok' if not problems else f'{len(problems)} problem(s)'}")
        for p in problems:
            print("  " + p)
    if args.check_ios_lproj:
        problems = check_ios_lproj(app, locales_filter)
        total += len(problems)
        print(f"ios InfoPlist.strings: {'ok' if not problems else f'{len(problems)} problem(s)'}")
        for p in problems:
            print("  " + p)
    if (app / "i18n/en.json").is_file() and not locales_filter:
        i18n_dir = Path(__file__).resolve().parent / "i18n"
        sys.path.insert(0, str(i18n_dir))
        import generate_strings as gen  # noqa: E402
        i18n_problems = gen.process_app(app, check=True)
        total += len(i18n_problems)
        print(f"i18n canonical sync: {'ok' if not i18n_problems else f'{len(i18n_problems)} problem(s)'}")
        for p in i18n_problems:
            print("  " + p)
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())