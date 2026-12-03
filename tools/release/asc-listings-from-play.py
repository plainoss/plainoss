#!/usr/bin/env python3
"""Generate App Store listing files from an app's Play listing.

Usage: asc-listings-from-play.py [--app NAME | --all] [--force]   (default: RELEASE_APP)

A seed, not a sync: the generated files are then edited by hand for iOS. Existing files are
never touched; only missing ones are written (for example a new locale). --force overwrites
everything with freshly generated text and discards those edits.

Reads <project>/androidApp/src/main/play/{listings,release-notes}/<play-locale>/ and writes
<project>/iosApp/appstore/<asc-locale>/:
  name.txt               the Play title (both stores allow 30 characters)
  subtitle.txt           the short description's first sentence, only when it fits in 30
                         characters; it is not written when it would have to be cut
  keywords.txt           distinct words of the short description that are not in the name
                         or subtitle, comma-separated, at most 100 UTF-8 bytes
  promotional-text.txt   the full description's first paragraph (170 characters), else the
                         short description's first sentence
  description.txt        the full description (4000 characters)
  release-notes.txt      the Play release notes, when that locale has them
  privacy-url.txt        the app's public privacy policy in docs/, else a TODO line
  support-url.txt        play/contact-website.txt
Play locales are mapped to App Store locales (asc.PLAY_TO_ASC); unsupported ones are skipped.
Text that names Android or Google services is written as is but reported: rewrite it for
iOS before uploading (asc-upload-listing.py refuses it). Screenshots are never generated; a
README in appstore/ lists the required sizes.
"""

import argparse
from pathlib import Path
import re
import sys
import unicodedata

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apps  # noqa: E402
import asc  # noqa: E402

REPOSITORY = "https://github.com/plainoss/plainoss"
SENTENCE = re.compile(r"(?<=[.!?।])\s+|(?<=[。！？])")
STOPWORDS = set("""
a an and are as at be by for from in into is it its of on or our over the to with without your you
no not any all other just only that this more less
und oder der die das ein eine mit ohne für über von zu im in auf dein deine deiner kein keine
et ou le la les un une des de du pour sans avec sur votre vos aux en ni
y o el los las del para sin con sobre tu tus su sus una uno ni
e ou o os as um uma do da dos das para sem com sobre seu sua nem
e o il lo gli le un una di da per senza con su tuo tua né
ve ile bir için ya da hiç
dan atau yang di ke untuk tanpa dengan tidak
và hoặc của cho không với trên
и или в на для без с по не ни
और या के से की का में न बिना
""".split())

# "No ads" should not make "ads" a keyword. Only languages that put the negation first.
NEGATIONS = {"no", "without", "ohne", "kein", "keine", "sans", "sin", "sem", "senza", "без", "нет", "tanpa",
             "không", "न", "बिना"}


def first_sentence(text):
    return SENTENCE.split(text.strip(), maxsplit=1)[0].strip().rstrip(".。!！।")


def words(text):
    """Split on whitespace and punctuation, keeping combining marks inside words."""
    tokens = []
    for raw in re.split(r"[\s,，、;；:：/·・()（）。！？!?।–—-]+", text):
        token = "".join(c for c in raw if not unicodedata.category(c).startswith(("P", "S")))
        if token:
            tokens.append(token)
    return tokens


def subtitle_for(short, name):
    candidate = first_sentence(short)
    if not candidate or len(candidate) > asc.LIMITS["subtitle"] or candidate.casefold() == name.casefold():
        return None
    return candidate


def keywords_for(short, name, subtitle):
    taken = {w.casefold() for w in words(name + " " + (subtitle or ""))}
    chosen, dropped = [], []
    previous = ""
    for word in words(short):
        folded, negated = word.casefold(), previous in NEGATIONS
        previous = word.casefold()
        if negated or folded in taken or folded in STOPWORDS or (len(word) < 3 and not word.isupper()):
            continue
        taken.add(folded)
        keyword = word if word.isupper() else folded
        if asc.keyword_bytes(",".join(chosen + [keyword])) <= asc.KEYWORD_BYTES:
            chosen.append(keyword)
        else:
            dropped.append(keyword)
    return ",".join(chosen), dropped


def promotional_for(full, short):
    paragraph = full.strip().split("\n\n", 1)[0].strip()
    if paragraph and len(paragraph) <= asc.LIMITS["promotional-text"]:
        return paragraph
    sentence = first_sentence(short)
    return sentence if len(sentence) <= asc.LIMITS["promotional-text"] else None


def notes_file(name):
    return apps.APPS[name]["notes"] if name in apps.APPS else "default.txt"


def generate(name, report, force=False):
    app = apps.IOS[name]
    project = asc.ROOT / app["project"]
    play = project / "androidApp/src/main/play"
    out = asc.appstore_dir(app)
    out.mkdir(parents=True, exist_ok=True)
    if force or not (out / "README.md").exists():
        (out / "README.md").write_text(SCREENSHOT_README.format(name=app["name"]), encoding="utf-8")
    entry = report.setdefault(name, {"written": [], "kept": 0, "skipped": [], "no-subtitle": [], "keywords-dropped": {},
                                     "platform": {}, "no-notes": [], "problems": [], "todo": []})
    if not (play / "listings").is_dir():
        entry["problems"].append(f"no Play listings at {play.relative_to(asc.ROOT)}/listings; nothing generated")
        return
    privacy_doc = asc.ROOT / "docs" / f"{name}-privacy.md"
    privacy = (f"{REPOSITORY}/blob/main/docs/{privacy_doc.name}" if privacy_doc.is_file()
               else f"TODO: publish a privacy policy for {app['name']} and put its https URL here")
    if not privacy_doc.is_file():
        entry["todo"].append("privacy-url")
    support = asc.read_text(play / "contact-website.txt") or REPOSITORY

    for directory in sorted(p for p in (play / "listings").iterdir() if p.is_dir()):
        locale = asc.PLAY_TO_ASC.get(directory.name)
        if locale not in asc.ASC_LOCALES:
            entry["skipped"].append(directory.name)
            continue
        title = asc.read_text(directory / "title.txt")
        short = asc.read_text(directory / "short-description.txt")
        full = asc.read_text(directory / "full-description.txt")
        if not (title and short and full):
            entry["problems"].append(f"{directory.name}: incomplete Play listing")
            continue
        texts = {"name": title, "description": full, "privacy-url": privacy, "support-url": support}
        texts["subtitle"] = subtitle_for(short, title)
        if texts["subtitle"] is None:
            entry["no-subtitle"].append(locale)
        texts["keywords"], dropped = keywords_for(short, title, texts["subtitle"])
        if dropped:
            entry["keywords-dropped"][locale] = dropped
        texts["promotional-text"] = promotional_for(full, short)
        texts["release-notes"] = asc.read_text(play / "release-notes" / directory.name / notes_file(name))
        if texts["release-notes"] is None:
            entry["no-notes"].append(locale)
        for field in ("name", "description"):
            if len(texts[field]) > asc.LIMITS[field]:
                entry["problems"].append(f"{locale}/{field}: {len(texts[field])} characters, not written")
                texts[field] = None
        terms = sorted({m.group(0) for v in texts.values() if v for m in asc.PLATFORM_TERMS.finditer(v)})
        if terms:
            entry["platform"][locale] = terms
        target = out / locale
        target.mkdir(exist_ok=True)
        wrote = False
        for field, value in texts.items():
            path = target / f"{field}.txt"
            if path.exists() and not force:
                entry["kept"] += 1  # hand-edited listing text wins
            elif value:
                path.write_text(value + "\n", encoding="utf-8")
                wrote = True
        if wrote:
            entry["written"].append(locale)
        else:
            # Nothing generated was written, so notes about generated text do not apply.
            for key in ("no-subtitle", "no-notes"):
                if locale in entry[key]:
                    entry[key].remove(locale)
            entry["keywords-dropped"].pop(locale, None)
            entry["platform"].pop(locale, None)


SCREENSHOT_README = """# {name}: App Store listing

Text files per App Store locale were generated from the Play listing by
`tools/release/asc-listings-from-play.py` once and then edited by hand for iOS: they are the
source of truth now. Rerunning the generator only fills in missing files (`--force` would
overwrite these edits). `tools/release/asc-validate-listings.py` checks them and
`tools/release/asc-upload-listing.py` uploads them.

## Screenshots

None are generated. Take real screenshots of the iOS app and put them in
`<locale>/screenshots/<device>/`, named so they sort in display order (`01-….png`), at most
10 per folder. Locales without screenshots use the primary locale's (en-US).

| Folder       | Device                                     | Display type            | Portrait size (px)         |
| ------------ | ------------------------------------------ | ----------------------- | -------------------------- |
| `iphone-6.9` | 6.9" iPhone (required)                     | `APP_IPHONE_67`         | 1320 × 2868 or 1290 × 2796 |
| `ipad-13`    | 13" iPad (required: the app supports iPad) | `APP_IPAD_PRO_3GEN_129` | 2064 × 2752 or 2048 × 2732 |

Landscape images use the same sizes rotated. PNG or JPEG, no transparency. Check the
current specifications before the first upload:
https://developer.apple.com/help/app-store-connect/reference/app-information/screenshot-specifications
"""


def print_report(report):
    for name, entry in report.items():
        print(f"\n{name}: {len(entry['written'])} locales written, {entry['kept']} existing files kept")
        if entry["skipped"]:
            print(f"  skipped (unsupported in App Store Connect): {', '.join(entry['skipped'])}")
        if entry["no-subtitle"]:
            print(f"  no subtitle (first sentence longer than 30 characters; write one by hand): "
                  f"{', '.join(entry['no-subtitle'])}")
        for locale, dropped in entry["keywords-dropped"].items():
            print(f"  {locale}: keywords over 100 bytes left out: {', '.join(dropped)}")
        for locale, terms in entry["platform"].items():
            print(f"  {locale}: mentions {', '.join(terms)}; rewrite for iOS before uploading")
        if entry["no-notes"]:
            print(f"  no release notes: {', '.join(entry['no-notes'])}")
        for item in entry["todo"]:
            print(f"  TODO: {item}")
        for problem in entry["problems"]:
            print(f"  problem: {problem}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--app", choices=sorted(apps.IOS))
    group.add_argument("--all", action="store_true")
    parser.add_argument("--force", action="store_true", help="overwrite existing (hand-edited) files")
    args = parser.parse_args()
    names = sorted(apps.IOS) if args.all else [args.app or apps.ios_name()]
    report = {}
    for app_name in names:
        generate(app_name, report, args.force)
    print_report(report)
