"""Trains the string-pitch network on fine-feature shards from data.py.

  python3 trainp.py <out.pt> --train a.npz b.npz --valid v.npz [--epochs 16]
"""
import argparse, time
import numpy as np, torch
from torch import nn
import features as F
from pitchnet import PitchNet, level_inputs


def load(paths):
    parts = [np.load(p) for p in paths]
    cat = lambda k: np.concatenate([p[k] for p in parts])
    meta = (cat("kind"), parts[0]["kinds"], cat("snr"))
    return torch.from_numpy(cat("x")), torch.from_numpy(cat("y").astype(np.int64)), torch.from_numpy(cat("b").astype(np.int64)), meta, cat("m").astype(np.float32)


def losses(model, x, lev, y, pb):
    s, sal, _ = model(x, lev)
    m = y >= 0
    bce = nn.functional.binary_cross_entropy_with_logits(s[m], y[m].float())
    k = pb >= 0
    # The true pitch can sit between two candidates: the neighbours share the target.
    logp = torch.log_softmax(sal[k], dim=-1)
    t = pb[k]
    near = 0.5 * (logp.gather(1, (t - 1).clamp(min=0)[:, None]) + logp.gather(1, (t + 1).clamp(max=F.PITCH_BINS - 1)[:, None]))[:, 0]
    ce = -(0.7 * logp.gather(1, t[:, None])[:, 0] + 0.3 * near).mean()
    return bce, ce, s


def build(ck):
    return PitchNet(*ck["shape"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--train", nargs="+", required=True)
    ap.add_argument("--valid", nargs="+", required=True)
    ap.add_argument("--epochs", type=int, default=16)
    ap.add_argument("--shape", type=int, nargs=5, default=[16, 16, 32, 5, 24])
    ap.add_argument("--batch", type=int, default=64)
    ap.add_argument("--lr", type=float, default=3e-3)
    ap.add_argument("--seed", type=int, default=0)
    a = ap.parse_args()
    torch.manual_seed(a.seed)
    dev = "mps" if torch.backends.mps.is_available() else "cuda" if torch.cuda.is_available() else "cpu"
    x, y, pb, _, lv = load(a.train)
    vx, vy, vpb, meta, vlv = load(a.valid)
    model = PitchNet(*a.shape).to(dev)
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
            bx, by, bb, bm = x[j].to(dev).float(), y[j].to(dev), pb[j].to(dev), lv[j.numpy()]
            if i % 2 == 1:  # two clips end to end: the state must survive whatever came before
                h = len(j) // 2
                bx, by, bb = (torch.cat([t[:h], t[h : 2 * h]], dim=1) for t in (bx, by, bb))
                bm = np.concatenate([bm[:h], bm[h : 2 * h]], axis=1)
            bce, ce, _ = losses(model, bx, torch.from_numpy(level_inputs(bm)[0]).to(dev), by, bb)
            loss = bce + 0.5 * ce
            opt.zero_grad()
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(), 2.0)
            opt.step()
            sched.step()
            tot += loss.item()
            if i == 20 and epoch == 0:
                print(f"  {(time.time() - t0) / 21:.2f} s/step, {len(x) // a.batch} steps/epoch", flush=True)
        vb, vc = validate(model, vx, vlv, vy, vpb, dev)
        print(f"epoch {epoch} train {tot / (len(x) // a.batch):.4f} valid bce {vb:.4f} ce {vc:.4f} {time.time() - t0:.0f}s", flush=True)
        if vb + 0.5 * vc < best:
            best = vb + 0.5 * vc
            torch.save({"state": model.state_dict(), "shape": tuple(a.shape)}, a.out)
    print("best", best)
    evaluate(a.out, vx, vlv, vy, vpb, meta, dev)


def validate(model, vx, vlv, vy, vpb, dev):
    model.eval()
    vb = vc = 0.0
    n = 0
    with torch.no_grad():
        for i in range(0, len(vx), 128):
            bce, ce, _ = losses(model, vx[i : i + 128].to(dev).float(), torch.from_numpy(level_inputs(vlv[i : i + 128])[0]).to(dev), vy[i : i + 128].to(dev), vpb[i : i + 128].to(dev))
            vb += bce.item(); vc += ce.item(); n += 1
    return vb / n, vc / n


def evaluate(path, vx, vlv, vy, vpb, meta, dev):
    ck = torch.load(path, map_location=dev)
    model = build(ck).to(dev)
    model.load_state_dict(ck["state"])
    model.eval()
    ps, ks = [], []
    with torch.no_grad():
        for i in range(0, len(vx), 128):
            s, sal, _ = model(vx[i : i + 128].to(dev).float(), torch.from_numpy(level_inputs(vlv[i : i + 128])[0]).to(dev))
            ps.append(torch.sigmoid(s).cpu()); ks.append(sal.argmax(-1).cpu())
    p, k = torch.cat(ps).numpy(), torch.cat(ks).numpy()
    y, b = vy.numpy(), vpb.numpy()
    kind, kinds, snr = meta
    snr = np.repeat(snr[:, None], y.shape[1], axis=1)
    kind = np.repeat(kind[:, None], y.shape[1], axis=1)
    pos, neg = p[y == 1], p[y == 0]
    buckets = [(-8, 0), (0, 5), (5, 10), (10, 20), (20, 51)]
    for fa in (0.01, 0.03):
        tau = np.quantile(neg, 1 - fa)
        print(f"false alarm {fa:.0%} (tau {tau:.2f}): recall {np.mean(pos >= tau):.3f}; by SNR", " ".join(
            f"[{lo},{hi}) {np.mean(p[(snr >= lo) & (snr < hi) & (y == 1)] >= tau):.2f}" for lo, hi in buckets),
            f"alone {np.mean(p[np.isnan(snr) & (y == 1)] >= tau):.2f}")
    print("false alarm at tau 0.5 by room:", " ".join(f"{n} {np.mean(p[(kind == i) & (y == 0)] >= 0.5):.3f}" for i, n in enumerate(kinds)))
    d = np.abs(k - b)
    has = b >= 0
    print("pitch within a third of a semitone / a semitone / octave off, by SNR:", " ".join(
        f"[{lo},{hi}) {np.mean(d[has & (snr >= lo) & (snr < hi)] <= 1):.2f}/{np.mean(d[has & (snr >= lo) & (snr < hi)] <= 3):.2f}/{np.mean(np.isin(d[has & (snr >= lo) & (snr < hi)], (36, 72))):.2f}" for lo, hi in buckets),
        f"alone {np.mean(d[has & np.isnan(snr)] <= 1):.2f}/{np.mean(d[has & np.isnan(snr)] <= 3):.2f}")


if __name__ == "__main__":
    main()
