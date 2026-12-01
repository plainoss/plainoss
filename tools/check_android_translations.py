#!/usr/bin/env python3
"""Checks translated string resources against the English ones.

For every values-<locale>/strings_*.xml file it reports missing or extra keys, placeholder
mismatches (%1$s, %d, ...), string-array size mismatches, unescaped apostrophes and XML errors.

It also checks every Play store listing and release note against Google Play's length limits.

Usage: python3 tools/check_android_translations.py <app dir> [locale ...]
       e.g. python3 tools/check_android_translations.py apps/ar-ruler-mobile de fr
Exit code 1 on any problem.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

if len(sys.argv) < 2:
    sys.exit(__doc__)
APP = Path(sys.argv[1]).resolve()
LOCALES = sys.argv[2:]
RES = APP / "androidApp/src/main/res"
PLAY = APP / "androidApp/src/main/play"
if not (RES / "values").is_dir():
    sys.exit(f"{RES / 'values'} not found: is {APP} an app directory?")
# Android resources plus Compose Multiplatform resources of shared UI modules. Compose
# resources do not need apostrophes escaped, so translators use the typographic ’ there.
RES_DIRS = [RES] + sorted(p.parent for p in APP.glob("*/src/commonMain/composeResources/values"))
PLAY_LIMITS = {"title.txt": 30, "short-description.txt": 80, "full-description.txt": 4000, "default.txt": 500}
PLACEHOLDER = re.compile(r"%(\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXc%]")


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


def placeholders(text: str) -> list:
    return sorted(m.group(0) for m in PLACEHOLDER.finditer(text) if m.group(0) != "%%")


def raw_apostrophe_problems(path: Path) -> list:
    problems = []
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        body = re.sub(r"<[^>]+>", "", line)
        if re.search(r"(?<!\\)'", body) and not line.strip().startswith("<!--"):
            problems.append(f"line {n}: unescaped apostrophe (use \\')")
    return problems


def check(locale: str) -> list:
    problems = []
    for res in RES_DIRS:
        problems += check_dir(res, locale)
    return problems


def check_dir(res: Path, locale: str) -> list:
    problems = []
    for src in sorted(res.glob("values/strings_*.xml")):
        dst = res / f"values-{locale}" / src.name
        where = dst.relative_to(APP)
        if not dst.exists():
            problems.append(f"{where}: missing file")
            continue
        try:
            en, tr = load(src), load(dst)
        except ET.ParseError as e:
            problems.append(f"{where}: XML error {e}")
            continue
        if res == RES:
            problems += [f"{where}: {p}" for p in raw_apostrophe_problems(dst)]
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
                if placeholders(value) != placeholders(tvalue):
                    problems.append(f"{where}: {key} placeholders {placeholders(tvalue)} != {placeholders(value)}")
            elif kind == "array" and len(value) != len(tvalue):
                problems.append(f"{where}: {key} has {len(tvalue)} items, expected {len(value)}")
            elif kind == "plurals":
                want = placeholders(value.get("other", ""))
                for q, t in tvalue.items():
                    if placeholders(t) != want:
                        problems.append(f"{where}: {key}[{q}] placeholders {placeholders(t)} != {want}")
    return problems


def check_play() -> list:
    problems = []
    for path in sorted(PLAY.glob("*/*/*.txt")):
        limit = PLAY_LIMITS.get(path.name)
        if limit is None:
            continue
        length = len(path.read_text(encoding="utf-8").strip())
        if length > limit:
            problems.append(f"{path.relative_to(PLAY)}: {length} characters, limit {limit}")
    return problems


def main() -> int:
    locales = LOCALES or sorted(p.name[len("values-"):] for p in RES.glob("values-*") if p.name != "values-night")
    total = 0
    for locale in locales:
        problems = check(locale)
        total += len(problems)
        print(f"{locale}: {'ok' if not problems else f'{len(problems)} problem(s)'}")
        for p in problems:
            print("  " + p)
    if not LOCALES:
        problems = check_play()
        total += len(problems)
        print(f"play listings: {'ok' if not problems else f'{len(problems)} problem(s)'}")
        for p in problems:
            print("  " + p)
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())
