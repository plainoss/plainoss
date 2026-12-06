"""Trains the voicing network on shards from data.py.

  python3 train.py <out.pt> --train a.npz b.npz --valid v.npz [--epochs 40] [--hidden 48]
"""
import argparse, time
import numpy as np, torch
from torch import nn
import features as F
from model import Voicing


def load(paths):
    parts = [np.load(p) for p in paths]
    cat = lambda k: np.concatenate([p[k] for p in parts])
    meta = (cat("kind"), parts[0]["kinds"], cat("snr"))
    return torch.from_numpy(cat("x")), torch.from_numpy(cat("y").astype(np.int64)), torch.from_numpy(cat("c").astype(np.int64)), meta


def losses(model, x, y, c):
    s, k, _ = model(x)
    m = y >= 0
    bce = nn.functional.binary_cross_entropy_with_logits(s[m], y[m].float())
    ce = nn.functional.cross_entropy(k[c >= 0], c[c >= 0])
    return bce, ce, s


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--train", nargs="+", required=True)
    ap.add_argument("--valid", nargs="+", required=True)
    ap.add_argument("--epochs", type=int, default=40)
    ap.add_argument("--hidden", type=int, default=64)
    ap.add_argument("--channels", type=int, nargs=3, default=[12, 12, 6])
    ap.add_argument("--batch", type=int, default=128)
    ap.add_argument("--lr", type=float, default=2e-3)
    ap.add_argument("--seed", type=int, default=0)
    a = ap.parse_args()
    torch.manual_seed(a.seed)
    dev = "mps" if torch.backends.mps.is_available() else "cuda" if torch.cuda.is_available() else "cpu"
    x, y, c, _ = load(a.train)
    vx, vy, vc, meta = load(a.valid)
    model = Voicing(a.hidden, *a.channels).to(dev)
    print("parameters", sum(p.numel() for p in model.parameters()), "train clips", len(x), "valid", len(vx), dev, flush=True)
    steps = a.epochs * (len(x) // a.batch)
    opt = torch.optim.AdamW(model.parameters(), lr=a.lr, weight_decay=1e-4)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, a.lr, total_steps=steps, pct_start=0.05)
    best = 1e9
    for epoch in range(a.epochs):
        t0 = time.time()
        model.train()
        perm = torch.randperm(len(x))
        tot = 0.0
        for i in range(len(x) // a.batch):
            j = perm[i * a.batch : (i + 1) * a.batch]
            bx, by, bc = x[j].to(dev).float(), y[j].to(dev), c[j].to(dev)
            if i % 2 == 1:
                # Two clips end to end: the state must survive whatever came before, as it
                # does on a phone that listens for minutes.
                h = len(j) // 2
                bx, by, bc = (torch.cat([t[:h], t[h : 2 * h]], dim=1) for t in (bx, by, bc))
            bce, ce, _ = losses(model, bx, by, bc)
            loss = bce + 0.5 * ce
            opt.zero_grad()
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(), 2.0)
            opt.step()
            sched.step()
            tot += loss.item()
        model.eval()
        vb = vc_ = 0.0
        n = 0
        with torch.no_grad():
            for i in range(0, len(vx), 512):
                bce, ce, _ = losses(model, vx[i : i + 512].to(dev).float(), vy[i : i + 512].to(dev), vc[i : i + 512].to(dev))
                vb += bce.item(); vc_ += ce.item(); n += 1
        v = vb / n + 0.5 * vc_ / n
        print(f"epoch {epoch} train {tot / (len(x) // a.batch):.4f} valid bce {vb / n:.4f} ce {vc_ / n:.4f} {time.time() - t0:.0f}s", flush=True)
        if v < best:
            best = v
            torch.save({"state": model.state_dict(), "hidden": a.hidden, "channels": tuple(a.channels)}, a.out)
    print("best", best)
    evaluate(a.out, vx, vy, vc, meta, dev)


def evaluate(path, vx, vy, vc, meta, dev):
    ck = torch.load(path, map_location=dev)
    model = Voicing(ck["hidden"], *ck.get("channels", (12, 12, 6))).to(dev)
    model.load_state_dict(ck["state"])
    model.eval()
    ps, ks = [], []
    with torch.no_grad():
        for i in range(0, len(vx), 512):
            s, k, _ = model(vx[i : i + 512].to(dev).float())
            ps.append(torch.sigmoid(s).cpu()); ks.append(k[..., :-1].argmax(-1).cpu())
    p, k = torch.cat(ps).numpy(), torch.cat(ks).numpy()
    y, c = vy.numpy(), vc.numpy()
    pos, neg = p[y == 1], p[y == 0]
    for tau in (0.3, 0.5, 0.7, 0.9):
        print(f"tau {tau}: recall {np.mean(pos >= tau):.3f} false alarm {np.mean(neg >= tau):.3f}")
    d = np.abs(k - c)[y == 1]
    kind, kinds, snr = meta
    print("recall at tau 0.5 by SNR (frames with a string):", " ".join(
        f"[{lo},{hi}) {np.mean(p[(snr >= lo) & (snr < hi)][y[(snr >= lo) & (snr < hi)] == 1] >= 0.5):.2f}" for lo, hi in [(-8, 0), (0, 5), (5, 10), (10, 20), (20, 51)]),
        f"alone {np.mean(p[np.isnan(snr)][y[np.isnan(snr)] == 1] >= 0.5):.2f}")
    print("false alarm at tau 0.5 by room (frames without):", " ".join(f"{n} {np.mean(p[kind == i][y[kind == i] == 0] >= 0.5):.3f}" for i, n in enumerate(kinds)))
    print(f"semitone exact {np.mean(d == 0):.3f} within 1 {np.mean(d <= 1):.3f} octave off {np.mean((d == 12) | (d == 24)):.3f}")


if __name__ == "__main__":
    main()
