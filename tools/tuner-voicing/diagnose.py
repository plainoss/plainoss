"""A model on single clean validation notes, by kind of instrument: the share of frames from
0.25 s to 2 s after the note starts that it takes for a string (p >= tau). Guitars and basses
should be near 1, everything else near 0. For strings also the semitone accuracy.

  python3 diagnose.py <model.pt> <data dir> [tau]
"""
import collections, json, os, sys
import numpy as np, torch
import data, features as F
from model import Voicing

ck = torch.load(sys.argv[1], map_location="cpu")
model = Voicing(ck["hidden"], *ck.get("channels", (12, 12, 6))); model.load_state_dict(ck["state"]); model.eval()
root = os.path.expanduser(sys.argv[2])
tau = float(sys.argv[3]) if len(sys.argv) > 3 else 0.5
for part in ("strings", "others"):
    notes = np.load(os.path.join(root, f"valid_{part}.npy"), mmap_mode="r")
    meta = json.load(open(os.path.join(root, f"valid_{part}.json")))
    stats = collections.defaultdict(list)
    for i in range(0, len(meta), max(1, len(meta) // 900)):
        x = data.upsample(notes[i][: int(2.2 * data.SRC_RATE)].astype(np.float64) / 32768)
        if data.rms(x) < 1e-4:
            continue
        x = np.concatenate([np.zeros(48000), x])
        with torch.no_grad():
            s, k, _ = model(torch.from_numpy(F.features(x).astype(np.float32))[None])
        p = torch.sigmoid(s[0]).numpy()
        k = k[0, :, :-1].argmax(-1).numpy() + F.CLASS_FIRST_MIDI
        ends = (np.arange(len(p)) * 1024 + 4096) / 48000 - 1.0
        sel = (ends >= 0.25) & (ends <= 2.0)
        stats[meta[i]["instrument"].rsplit("_", 1)[0]].append((np.mean(p[sel] >= tau), np.mean(np.abs(k[sel] - meta[i]["midi"]) <= 1)))
    for kind, v in sorted(stats.items()):
        a = np.array(v)
        semitone = f"  semitone within 1: {a[:, 1].mean():.3f}" if part == "strings" else ""
        print(f"{kind:20s} notes {len(v):4d}  frames taken for a string {a[:, 0].mean():.3f}  notes mostly taken {np.mean(a[:, 0] > 0.5):.3f}{semitone}")
