#!/usr/bin/env python3
"""Check every App Store listing in the repository, without network access.

Usage: asc-validate-listings.py [--app NAME]

For each apps.IOS app, every iosApp/appstore/<locale>/ must be a locale App Store Connect
supports and pass the same checks asc-upload-listing.py applies before sending anything:
length limits (name and subtitle 30, promotional text 170, description and release notes
4000 characters, keywords 100 UTF-8 bytes), https URLs, and no Android or Google service
wording. Also requires a name, subtitle, description, keywords, release notes and URLs in
every locale, and keywords that do not repeat words of the app name. Exits 1 on problems.
"""

import argparse
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402
import asc  # noqa: E402

REQUIRED = ("name", "subtitle", "description", "keywords", "promotional-text", "release-notes",
            "privacy-url", "support-url")


def words(text):
    return {w.casefold() for w in text.replace(",", " ").replace(":", " ").replace("–", " ").split() if w}


def problems_for(app):
    root = asc.appstore_dir(app)
    if not root.is_dir():
        if not app.get("hasAppstoreListing", True):
            return []
        label = root.relative_to(asc.ROOT) if root.is_relative_to(asc.ROOT) else root
        return [f"{label} is missing"]
    problems = []
    for directory in sorted(p for p in root.iterdir() if p.is_dir()):
        locale = directory.name
        if locale not in asc.ASC_LOCALES:
            problems.append(f"{locale}: not an App Store Connect locale")
            continue
        texts = asc.read_listing(directory)
        problems += asc.check_texts(locale, texts)
        problems += [f"{locale}/{field}.txt is missing or empty" for field in REQUIRED if not texts.get(field)]
        if texts.get("keywords") and texts.get("name"):
            keywords = [k.strip().casefold() for k in texts["keywords"].split(",")]
            repeated = sorted({k for k in keywords if k in words(texts["name"])})
            if repeated:
                problems.append(f"{locale}/keywords.txt repeats the app name: {', '.join(repeated)}")
            if len(set(keywords)) != len(keywords) or "" in keywords:
                problems.append(f"{locale}/keywords.txt has duplicate or empty keywords")
    return problems


def main(names):
    failed = False
    for name in names:
        problems = problems_for(apps.IOS[name])
        print(f"{name}: " + ("ok" if not problems else f"{len(problems)} problem(s)"))
        for problem in problems:
            print("  " + problem)
        failed |= bool(problems)
    return 1 if failed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--app", choices=sorted(apps.IOS))
    args = parser.parse_args()
    sys.exit(main([args.app] if args.app else sorted(apps.IOS)))
