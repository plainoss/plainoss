"""Compares models on a validation shard at equal recall: for the threshold at which a model
keeps 95 % (and 90 %) of the string frames in easy conditions (alone or SNR >= 10 dB), the share
of string-free frames it lets through in each room, and its recall when the room is loud.

  python3 evaluate.py <valid.npz> <model.pt> [<model.pt> ...]
"""
import sys
import numpy as np, torch
from model import Voicing

d = np.load(sys.argv[1])
x, y, c, kind, kinds, snr = torch.from_numpy(d["x"]), d["y"], d["c"], d["kind"], d["kinds"], d["snr"]
snr_f = np.repeat(snr[:, None], y.shape[1], 1)
kind_f = np.repeat(kind[:, None], y.shape[1], 1)
easy = (y == 1) & (np.isnan(snr_f) | (snr_f >= 10))
dev = "mps" if torch.backends.mps.is_available() else "cpu"
for path in sys.argv[2:]:
    ck = torch.load(path, map_location="cpu")
    model = Voicing(ck["hidden"], *ck.get("channels", (12, 12, 6))); model.load_state_dict(ck["state"]); model.eval().to(dev)
    ps, ks = [], []
    with torch.no_grad():
        for i in range(0, len(x), 500):
            s, k, _ = model(x[i : i + 500].float().to(dev))
            ps.append(torch.sigmoid(s).cpu()); ks.append(k[..., :-1].argmax(-1).cpu())
    p, k = torch.cat(ps).numpy(), torch.cat(ks).numpy()
    dist = np.abs(k - c)[y == 1]
    print(f"{path}: semitone within 1: {np.mean(dist <= 1):.3f}, octave off {np.mean(dist % 12 == 0) - np.mean(dist == 0):.3f}")
    for recall in (0.95, 0.9):
        tau = np.quantile(p[easy], 1 - recall)
        fa = " ".join(f"{n} {np.mean(p[(kind_f == i) & (y == 0)] >= tau):.3f}" for i, n in enumerate(kinds))
        hard = " ".join(f"[{lo},{hi}) {np.mean(p[(y == 1) & (snr_f >= lo) & (snr_f < hi)] >= tau):.2f}" for lo, hi in [(-8, 0), (0, 5), (5, 10)])
        print(f"  easy recall {recall}: tau {tau:.2f} | let through: {fa} | recall at SNR {hard}")
