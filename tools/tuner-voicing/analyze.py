"""Compare variants: matched (open string near pitch, all notes) and fixed off-string cost, by room group.

  python3 analyze.py <results.csv> [variant,variant,...]
"""
import csv, collections, re, sys

rows = list(csv.DictReader(open(sys.argv[1])))
variants = sys.argv[2].split(",") if len(sys.argv) > 2 else sorted({r["variant"] for r in rows})
MIDI = re.compile(r"-(\d{3})-\d{3}$")

def on_string(note):
    m = int(MIDI.search(note).group(1))
    return m in ([28, 33, 38, 43] if note.startswith("bass") else [40, 45, 50, 55, 59, 64])

GROUPS = {"steady": {"tap", "bike", "dishes", "pink"}, "voices": {"talker", "babble"}, "music": {"music", "tv"}, "clean": {"clean"}}
F = ["hops", "c5", "wrong", "leadHops", "leadPitched", "trials", "locked"]
idx = collections.defaultdict(lambda: collections.Counter())
for r in rows:
    key = (r["variant"], r["noise"], r["snr"], on_string(r["note"]))
    for f in F: idx[key][f] += int(r[f])

def agg(v, rooms, snrs, on):
    a = collections.Counter()
    for (vv, n, s, o), c in idx.items():
        if vv == v and n in rooms and s in snrs and (on is None or o == on): a.update(c)
    return a

def fmt(a):
    p = lambda x, y: 100 * a[x] / max(1, a[y])
    return f"{p('locked','trials'):3.0f} {p('c5','hops'):3.0f} {p('wrong','hops'):3.0f} {p('leadPitched','leadHops'):3.0f}"

print("cells: locked / within5c / wrong / false-pitch-in-room   (%)")
for title, snrs in [("clean", ["99"]), ("20 dB", ["20"]), ("10 dB", ["10"]), ("5 dB", ["5"]), ("0 dB", ["0"]), ("-5 dB", ["-5"])]:
    print(f"\n== {title}")
    print("variant".ljust(30) + "".join(g.ljust(18) for g in GROUPS if (g == "clean") == (title == "clean")) + "  off-string(fixed, all rooms)")
    for v in variants:
        cells = []
        chromatic = v == "baseline" or re.match(r"nn(\+check(-strict)?)?(@[\d.]+)?$", v)
        for g, rooms in GROUPS.items():
            if (g == "clean") != (title == "clean"): continue
            cells.append(fmt(agg(v, rooms, snrs, None if "matched" in v or chromatic else True)).ljust(18))
        off = "" if "matched" in v else fmt(agg(v, set().union(*GROUPS.values()), snrs, False))
        print(v.ljust(30) + "".join(cells) + "  " + off)
