#!/usr/bin/env python3
"""Download the public sound clips used by the sound benchmarks (alert modes, acoustic loop).

Run from anywhere (stdlib only):

    python3 -I apps/baby-monitor-mobile/tools/fetch-bench-sounds.py

Files land in apps/baby-monitor-mobile/bench-sounds/ (gitignored, never commit them):

    bench-sounds/esc50/<category>/<file>.wav       ESC-50, CC BY-NC 3.0
    bench-sounds/donateacry/<reason>/<file>.wav    donateacry-corpus (cleaned), ODbL 1.0 / DbCL 1.0
    bench-sounds/fsd50k/<group>/<id>.wav           FSD50K eval set, each clip's own Creative Commons license
    bench-sounds/MANIFEST.tsv                      one line per file: path, source URL, license, bytes, sha256

Every source is pinned to a commit so the selection is reproducible. Existing files are kept.
About 400 MB in total.
"""

import concurrent.futures
import csv
import hashlib
import io
import json
import os
import sys
import urllib.request

ESC50_REPO = "karolpiczak/ESC-50"
ESC50_SHA = "33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"
ESC50_LICENSE = "CC BY-NC 3.0 (ESC-50, K. J. Piczak 2015; clips from freesound.org)"

DONATE_REPO = "gveres/donateacry-corpus"
DONATE_SHA = "6baf5aca0460964ad072653585837f968a87c2af"
DONATE_DIR = "donateacry_corpus_cleaned_and_updated_data"
DONATE_LICENSE = "ODbL 1.0 / DbCL 1.0 (donateacry-corpus, cleaned 8 kHz version by KTH students)"

# Target: every crying_baby clip. Negatives: sounds a nursery monitor hears at night.
ESC50_TARGET = {"crying_baby": 40}
ESC50_NEGATIVES = {
    "dog": 10, "cat": 10, "rain": 10, "door_wood_knock": 10, "footsteps": 10,
    "vacuum_cleaner": 6, "washing_machine": 10, "clock_tick": 8, "snoring": 10,
    "coughing": 10, "breathing": 10, "laughing": 10, "sneezing": 10,
    "door_wood_creaks": 8, "keyboard_typing": 6, "mouse_click": 6, "car_horn": 6,
    "siren": 6, "clock_alarm": 6, "water_drops": 6, "pouring_water": 6, "toilet_flush": 6,
}
# FSD50K (Fonseca et al. 2022, Freesound clips with per-clip CC licenses) through its Hugging Face mirror, which
# serves single files. Only the eval set: its labels were checked by hand.
FSD_REPO = "Fhrozen/FSD50k"
FSD_SHA = "ccf1acaff12f3f4a4c10052dddafbb6d22152c9b"
FSD_LICENSE = "FSD50K (Fonseca et al. 2022), per-clip Creative Commons license: "
# group: (label, labels the clip must not also have, how many). The groups the alert bench uses:
# child sounds Baby sounds should alert for, voices and music only a person in the room makes (no mode but Any sound
# should alert), and fans for a steady bed under a cry.
FSD_GROUPS = {
    "child_speech": ("Child_speech_and_kid_speaking", ("Female_speech_and_woman_speaking", "Male_speech_and_man_speaking", "Music", "Crying_and_sobbing"), 40),
    "giggle": ("Giggle", ("Music", "Crying_and_sobbing"), 40),
    "sobbing": ("Crying_and_sobbing", ("Music",), 30),
    "woman_speaking": ("Female_speech_and_woman_speaking", ("Child_speech_and_kid_speaking", "Giggle", "Crying_and_sobbing", "Laughter", "Music"), 30),
    "man_speaking": ("Male_speech_and_man_speaking", ("Child_speech_and_kid_speaking", "Giggle", "Crying_and_sobbing", "Laughter", "Music"), 30),
    "conversation": ("Conversation", ("Child_speech_and_kid_speaking", "Giggle", "Crying_and_sobbing", "Music"), 30),
    "laughter": ("Laughter", ("Giggle", "Child_speech_and_kid_speaking", "Crying_and_sobbing", "Music"), 30),
    "music": ("Music", ("Human_voice",), 30),
    "fan": ("Mechanical_fan", ("Human_voice", "Music"), 30),
}
# Clips up to this size (about 30 s at 44.1 kHz).
FSD_MAX_BYTES = 2_700_000

# Per reason folder; "hungry" has 382 clips, take a slice.
DONATE_LIMITS = {"belly_pain": 16, "burping": 8, "discomfort": 27, "tired": 24, "hungry": 45}

APP_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(APP_DIR, "bench-sounds")


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "bench-sounds-fetch"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def raw(repo, sha, path):
    return f"https://raw.githubusercontent.com/{repo}/{sha}/{urllib.request.quote(path)}"


def plan():
    jobs = []  # (local relative path, url, license)
    meta = get(raw(ESC50_REPO, ESC50_SHA, "meta/esc50.csv")).decode()
    by_cat = {}
    for row in csv.DictReader(io.StringIO(meta)):
        by_cat.setdefault(row["category"], []).append(row["filename"])
    for cat, n in {**ESC50_TARGET, **ESC50_NEGATIVES}.items():
        names = sorted(by_cat[cat])
        # Spread the pick across folds (filenames start with the fold number).
        step = max(1, len(names) // n)
        for name in names[::step][:n]:
            jobs.append((f"esc50/{cat}/{name}", raw(ESC50_REPO, ESC50_SHA, f"audio/{name}"), ESC50_LICENSE))

    tree = json.loads(get(f"https://api.github.com/repos/{DONATE_REPO}/git/trees/{DONATE_SHA}?recursive=1"))
    by_reason = {}
    for e in tree["tree"]:
        p = e["path"]
        if e["type"] == "blob" and p.startswith(DONATE_DIR + "/") and p.endswith(".wav"):
            reason = p.split("/")[1]
            by_reason.setdefault(reason, []).append(p)
    for reason, n in DONATE_LIMITS.items():
        paths = sorted(by_reason.get(reason, []))
        step = max(1, len(paths) // n)
        for p in paths[::step][:n]:
            jobs.append((f"donateacry/{reason}/{os.path.basename(p)}", raw(DONATE_REPO, DONATE_SHA, p), DONATE_LICENSE))
    jobs += plan_fsd50k()
    return jobs


def fsd(path):
    return f"https://huggingface.co/datasets/{FSD_REPO}/resolve/{FSD_SHA}/{path}"


def plan_fsd50k():
    rows = list(csv.DictReader(io.StringIO(get(fsd("labels/eval.csv")).decode())))
    info = json.loads(get(fsd("metadata/eval_clips_info_FSD50K.json")))
    sizes, url = {}, f"https://huggingface.co/api/datasets/{FSD_REPO}/tree/{FSD_SHA}/clips/eval"
    while url:  # the listing comes in pages, the next one linked from each response's header
        req = urllib.request.Request(url, headers={"User-Agent": "bench-sounds-fetch"})
        with urllib.request.urlopen(req, timeout=60) as r:
            sizes.update({e["path"].split("/")[-1]: e.get("size", 0) for e in json.loads(r.read())})
            link = r.headers.get("Link") or ""
        url = link.split(">")[0].lstrip("<") if 'rel="next"' in link else None
    jobs, used = [], set()
    for group, (label, exclude, n) in FSD_GROUPS.items():
        names = sorted((r["fname"] for r in rows
                        if label in r["labels"].split(",") and not set(exclude) & set(r["labels"].split(","))
                        and 0 < sizes.get(r["fname"] + ".wav", 0) <= FSD_MAX_BYTES and r["fname"] not in used), key=int)
        step = max(1, len(names) // n)
        for name in names[::step][:n]:
            used.add(name)
            lic = info.get(name, {}).get("license", "unknown")
            jobs.append((f"fsd50k/{group}/{name}.wav", fsd(f"clips/eval/{name}.wav"), FSD_LICENSE + lic))
    return jobs


def fetch(job):
    rel, url, lic = job
    dest = os.path.join(OUT, rel)
    if not os.path.exists(dest):
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        data = get(url)
        if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
            raise RuntimeError(f"not a WAV file: {url}")
        tmp = dest + ".part"
        with open(tmp, "wb") as f:
            f.write(data)
        os.replace(tmp, dest)
    with open(dest, "rb") as f:
        data = f.read()
    return rel, url, lic, len(data), hashlib.sha256(data).hexdigest()


def main():
    os.makedirs(OUT, exist_ok=True)
    jobs = plan()
    print(f"{len(jobs)} files -> {OUT}")
    rows, failed = [], 0
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        for fut in concurrent.futures.as_completed([pool.submit(fetch, j) for j in jobs]):
            try:
                rows.append(fut.result())
            except Exception as e:  # keep going; the benchmark uses whatever is there
                failed += 1
                print("failed:", e, file=sys.stderr)
    rows.sort()
    with open(os.path.join(OUT, "MANIFEST.tsv"), "w") as f:
        f.write("path\tsource_url\tlicense\tbytes\tsha256\n")
        for r in rows:
            f.write("\t".join(map(str, r)) + "\n")
    with open(os.path.join(OUT, "README.txt"), "w") as f:
        f.write(
            "Benchmark audio for the baby monitor sound benchmarks. Downloaded by tools/fetch-bench-sounds.py.\n"
            "Do not commit. Licenses:\n"
            f"  esc50/       {ESC50_LICENSE}\n"
            f"               https://github.com/{ESC50_REPO} @ {ESC50_SHA}\n"
            f"  donateacry/  {DONATE_LICENSE}\n"
            f"               https://github.com/{DONATE_REPO} @ {DONATE_SHA}\n"
            f"  fsd50k/      FSD50K eval set, each clip's own Creative Commons license (see MANIFEST.tsv)\n"
            f"               https://huggingface.co/datasets/{FSD_REPO} @ {FSD_SHA}\n"
        )
    total = sum(r[3] for r in rows)
    print(f"ok: {len(rows)} files, {total / 1e6:.1f} MB, failed: {failed}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
