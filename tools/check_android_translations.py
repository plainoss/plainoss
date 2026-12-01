#!/usr/bin/env python3
"""Checks translated string resources against the English ones.

For every values-<locale>/strings_*.xml file it reports missing or extra keys, placeholder
mismatches (%1$s, %d, ...), string-array size mismatches, apostrophe escaping and XML errors.
It covers Android resources (androidApp/src/main/res, apostrophes escaped as \') and Compose
Multiplatform resources (ui/src/commonMain/composeResources, plain apostrophes, since Compose
shows a backslash literally). Compose matches the language code the device reports, so two
folders have exact copies: values-b+zh+Hant mirrors values-zh-rTW (devices that report only
the script, such as zh-Hant-HK) and values-id mirrors values-in (newer Android reports "id").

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
COMPOSE_RES = APP / "ui/src/commonMain/composeResources"
PLAY = APP / "androidApp/src/main/play"
if not (RES / "values").is_dir():
    sys.exit(f"{RES / 'values'} not found: is {APP} an app directory?")
# Folder that must mirror another one exactly, by resource directory.
MIRRORS = {"b+zh+Hant": "zh-rTW", "id": "in"}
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


def check(res: Path, locale: str) -> list:
    problems = []
    escaped = res == RES
    if locale in MIRRORS:
        twin = res / f"values-{MIRRORS[locale]}"
        for path in sorted((res / f"values-{locale}").glob("strings_*.xml")):
            other = twin / path.name
            if not other.exists() or other.read_bytes() != path.read_bytes():
                problems.append(f"{path.relative_to(res)}: must be a copy of {other.relative_to(res)}")
    for src in sorted(res.glob("values/strings_*.xml")):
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
    total = 0
    for res in (RES, COMPOSE_RES):
        if not (res / "values").is_dir():
            continue
        found = sorted(p.name[len("values-"):] for p in res.glob("values-*") if p.name != "values-night")
        locales = [l for l in found if l in LOCALES] if LOCALES else found
        print(f"{res.relative_to(APP)}:")
        problems = []
        if res == RES:
            # English strings must carry the escaping their own format expects, too.
            problems += [f"values/{f.name}: {p}" for f in sorted(res.glob("values/strings_*.xml")) for p in raw_apostrophe_problems(f, True)]
        else:
            problems += [f"values/{f.name}: {p}" for f in sorted(res.glob("values/strings_*.xml")) for p in raw_apostrophe_problems(f, False)]
        if problems:
            total += len(problems)
            print(f"  values: {len(problems)} problem(s)")
            for p in problems:
                print("    " + p)
        for locale in locales:
            problems = check(res, locale)
            total += len(problems)
            print(f"  {locale}: {'ok' if not problems else f'{len(problems)} problem(s)'}")
            for p in problems:
                print("    " + p)
    if not LOCALES:
        problems = check_play()
        total += len(problems)
        print(f"play listings: {'ok' if not problems else f'{len(problems)} problem(s)'}")
        for p in problems:
            print("  " + p)
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())
