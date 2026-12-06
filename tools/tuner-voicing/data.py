"""Training clips for the string-voicing detector: sources, synthesis, labels, shards.

  python3 data.py pack <data dir>                 wav folders -> packed .npy sources (once)
  python3 data.py shard <data dir> train|valid <seed> <clips> <out.npz>

<data dir> holds train/ and valid/ (fetch_nsynth.py) and words/ (fetch_words.sh). Clips are
4 s at 48 kHz: a room (none, steady noise, talkers, music, tv) and zero to two guitar or bass
notes. Sources are 16 kHz and are upsampled as the bench does (BenchAudio.upsample).

No bench material: NSynth train (valid for validation) only, and Speech Commands without the
bench's words (yes no seven house marvin learn) and background files.
"""
import glob, json, os, re, sys, wave, zlib
import numpy as np
import features as F

SRC_RATE = 16000
UP = 3
RATE = SRC_RATE * UP
CLIP_S = 4.0
PRE_S = 1.5  # notes may start before the clip
NAME = re.compile(r"([a-z_]+)_([a-z]+)_(\d+)-(\d+)-(\d+)\.wav$")
BENCH_WORDS = {"yes", "no", "seven", "house", "marvin", "learn"}
VALID_WORDS = {"bird", "happy", "stop", "zero"}
GROUP_SHARE = {"guitar_acoustic": 0.28, "guitar_electronic": 0.27, "guitar_synthetic": 0.08, "bass_electronic": 0.2, "bass_acoustic": 0.02, "bass_synthetic": 0.15}


def read_wav(path):
    with wave.open(path) as w:
        assert w.getframerate() == SRC_RATE and w.getsampwidth() == 2, path
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16)
        return x[:: w.getnchannels()]


def pack(root):
    """Packs the wav folders into arrays: fast to load and shared between worker processes."""
    # NSynth valid and test (the bench) share instruments; train must have none of them.
    held_out = {e["instrument_str"] for e in json.load(open(os.path.join(root, "valid", "examples.json"))).values()}
    for split in ("train", "valid"):
        files = sorted(glob.glob(os.path.join(root, split, "audio", "*.wav")))
        if split == "train":
            kept = [f for f in files if "_".join(NAME.search(f).group(1, 2, 3)) not in held_out]
            print("train notes of held-out instruments dropped:", len(files) - len(kept))
            files = kept
        for kind in ("strings", "others"):
            sel = [f for f in files if (NAME.search(f).group(1) in ("guitar", "bass")) == (kind == "strings")]
            x = np.zeros((len(sel), 4 * SRC_RATE), dtype=np.int16)
            meta = []
            for i, f in enumerate(sel):
                w = read_wav(f)[: x.shape[1]]
                x[i, : len(w)] = w
                g = NAME.search(f)
                meta.append({"name": os.path.basename(f), "family": g.group(1), "instrument": f"{g.group(1)}_{g.group(2)}_{g.group(3)}", "midi": int(g.group(4))})
            np.save(os.path.join(root, f"{split}_{kind}.npy"), x)
            json.dump(meta, open(os.path.join(root, f"{split}_{kind}.json"), "w"))
            print(split, kind, len(sel))
        words = sorted(glob.glob(os.path.join(root, "words", "*", "*.wav")))
        words = [w for w in words if (os.path.basename(os.path.dirname(w)) in VALID_WORDS) == (split == "valid") and "_background_" not in w]
        assert not any(os.path.basename(os.path.dirname(w)) in BENCH_WORDS for w in words)
        x = np.zeros((len(words), SRC_RATE), dtype=np.int16)
        for i, f in enumerate(words):
            w = read_wav(f)[:SRC_RATE]
            x[i, : len(w)] = w
        np.save(os.path.join(root, f"{split}_words.npy"), x)
        print(split, "words", len(words))
    bg = [read_wav(os.path.join(root, "words", "_background_noise_", n + ".wav")) for n in ("white_noise", "dude_miaowing")]
    np.save(os.path.join(root, "backgrounds.npy"), np.concatenate([b[: 55 * SRC_RATE] for b in bg]).reshape(2, -1))


class Sources:
    def __init__(self, root, split):
        load = lambda n: np.load(os.path.join(root, n), mmap_mode="r")
        self.strings = load(f"{split}_strings.npy")
        meta = json.load(open(os.path.join(root, f"{split}_strings.json")))
        self.string_midi = np.array([m["midi"] for m in meta])
        # Notes are drawn by kind of instrument, then instrument, then note: NSynth train is
        # mostly synthetic basses, the tuner mostly hears real guitars and basses.
        kinds = {}
        for i, m in enumerate(meta):
            kinds.setdefault(m["instrument"].rsplit("_", 1)[0], {}).setdefault(m["instrument"], []).append(i)
        self.kinds = [(GROUP_SHARE[k], [np.array(v) for v in kinds[k].values()]) for k in sorted(kinds)]
        total = sum(w for w, _ in self.kinds)
        self.kind_p = [w / total for w, _ in self.kinds]
        self.others = load(f"{split}_others.npy")
        # Lone notes of these are shown as "not a string". Pianos, other keyboards and mallets
        # are left out: struck strings and bars ring like plucked ones, and telling them from
        # the training guitars teaches the guitars' timbre, not what a string is.
        families = [m["family"] for m in json.load(open(os.path.join(root, f"{split}_others.json")))]
        self.decoys = np.array([i for i, f in enumerate(families) if f not in ("keyboard", "mallet")])
        self.words = load(f"{split}_words.npy")
        self.backgrounds = load("backgrounds.npy")

    def draw_string(self, r):
        _, instruments = self.kinds[r.choice(len(self.kinds), p=self.kind_p)]
        notes = instruments[r.integers(len(instruments))]
        return int(notes[r.integers(len(notes))])


_KERNEL = None


def upsample(x):
    """F.upsample(x, 3) as one convolution."""
    global _KERNEL
    if _KERNEL is None:
        tau = np.arange(-16 * UP, 16 * UP) / UP  # offset in input samples
        _KERNEL = np.sinc(tau) * (0.5 + 0.5 * np.cos(np.pi * tau / 17))
    z = np.zeros(len(x) * UP)
    z[::UP] = x
    return np.convolve(z, _KERNEL)[16 * UP : 16 * UP + len(z)]


def rms(x):
    return float(np.sqrt(np.mean(np.square(x)) + 1e-20))


# ---- rooms, built at 16 kHz ----

def coloured(r, n):
    """Noise with a random spectral tilt (white to red) and sometimes a band limit."""
    spec = np.fft.rfft(r.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SRC_RATE)
    shape = (np.maximum(f, 20.0) / 1000.0) ** (-r.uniform(0.0, 1.2))
    if r.random() < 0.4:  # fan, traffic, tap: a band
        lo, hi = r.uniform(30, 400), r.uniform(600, 7000)
        shape *= 1 / np.sqrt(1 + (lo / np.maximum(f, 1)) ** 4) / np.sqrt(1 + (f / hi) ** 4)
    return np.fft.irfft(spec * shape, n)


def hum(r, n):
    t = np.arange(n) / SRC_RATE
    base = r.choice([50.0, 60.0]) * r.uniform(0.997, 1.003)
    x = np.zeros(n)
    for k in range(1, r.integers(2, 9)):
        x += r.uniform(0.1, 1.0) / k ** r.uniform(0.3, 1.5) * np.sin(2 * np.pi * base * k * t + r.uniform(0, 6.28))
    return x


def clatter(r, n):
    """Short resonant knocks and clinks at random times (dishes, handling noise)."""
    x = np.zeros(n)
    t = np.arange(int(0.4 * SRC_RATE)) / SRC_RATE
    for _ in range(r.integers(2, 25)):
        s = r.integers(0, n)
        burst = np.zeros(len(t))
        for _ in range(r.integers(1, 5)):
            burst += r.uniform(0.2, 1) * np.sin(2 * np.pi * r.uniform(150, 6000) * t + r.uniform(0, 6.28)) * np.exp(-t / r.uniform(0.004, 0.08))
        burst += r.uniform(0, 1) * r.standard_normal(len(t)) * np.exp(-t / r.uniform(0.002, 0.03))
        m = min(len(t), n - s)
        x[s : s + m] += r.uniform(0.2, 1.0) * burst[:m]
    return x


def steady(r, src, n):
    kind = r.choice(["coloured", "hum", "clatter", "file", "fan"], p=[0.4, 0.12, 0.18, 0.15, 0.15])
    if kind == "coloured":
        x = coloured(r, n)
    elif kind == "hum":
        x = hum(r, n) + r.uniform(0, 0.3) * coloured(r, n)
    elif kind == "clatter":
        x = clatter(r, n)
        x = x / rms(x) + r.uniform(0.0, 1.0) * coloured(r, n) / 1.0
    elif kind == "file":
        b = src.backgrounds[r.integers(len(src.backgrounds))]
        s = r.integers(0, len(b) - n)
        x = b[s : s + n].astype(np.float64)
    else:  # fan: band noise with slow level wander and a weak blade tone
        x = coloured(r, n) * (1 + 0.3 * np.sin(2 * np.pi * r.uniform(0.2, 3) * np.arange(n) / SRC_RATE))
        x = x / rms(x) + r.uniform(0, 0.5) * hum(r, n) * r.uniform(0.5, 4)
    return x / rms(x)


def talker(r, src, n):
    x = np.zeros(n)
    t = -int(r.uniform(0, 0.5) * SRC_RATE)
    while t < n:
        w = src.words[r.integers(len(src.words))].astype(np.float64)
        w = w / rms(w)
        e = np.convolve(w**2, np.ones(400) / 400, "same")
        idx = np.where(e > 0.05 * e.max())[0]
        if len(idx) > 1:
            w = w[idx[0] : idx[-1]]
        a, b = max(t, 0), min(t + len(w), n)
        if b > a:
            x[a:b] += w[a - t : b - t] * r.uniform(0.6, 1.0)
        t += len(w) + int(r.uniform(0.05, 0.35) * SRC_RATE)
    return x


def music(r, src, n):
    """Overlapping notes of other instruments: free texture, chords or a melody line."""
    x = np.zeros(n + 4 * SRC_RATE)
    style = r.choice(["texture", "chords", "melody", "drone"], p=[0.45, 0.2, 0.25, 0.1])
    t = -int(r.uniform(0, 3.0) * SRC_RATE)
    while t < n:
        k = r.integers(2, 5) if style == "chords" else 1
        gap = int(r.uniform(0.4, 1.2) * SRC_RATE) if style != "melody" else int(r.uniform(0.15, 0.7) * SRC_RATE)
        if style == "drone":
            gap = int(r.uniform(2.0, 3.5) * SRC_RATE)
        for _ in range(k):
            w = src.others[r.integers(len(src.others))].astype(np.float64) / 32768 * r.uniform(0.5, 1.0)
            if style == "melody":  # cut the note where the next one starts
                m = min(len(w), gap + 400)
                w = w[:m].copy()
                w[-400:] *= np.linspace(1, 0, 400)
            a, b = max(t, 0), min(t + len(w), len(x))
            if b > a:
                x[a:b] += w[a - t : b - t]
        t += gap
    return x[:n]


def tones(r, n):
    """Held synthetic tones (organ, whistle, synth, a singer's vowel): harmonic and steady or
    with vibrato, never decaying like a plucked string."""
    x = np.zeros(n)
    t = -int(r.uniform(0, 2.0) * SRC_RATE)
    while t < n:
        m = int(r.uniform(0.3, 3.5) * SRC_RATE)
        tt = np.arange(m) / SRC_RATE
        f0 = 55.0 * 2 ** r.uniform(0, 4.8)
        vib = r.uniform(0, 0.03) * (r.random() < 0.5)
        phase = 2 * np.pi * f0 * (tt + vib / (2 * np.pi * r.uniform(4, 7)) * np.sin(2 * np.pi * r.uniform(4, 7) * tt))
        roll, odd = r.uniform(0.3, 3.0), r.random() < 0.25
        w = np.zeros(m)
        for k in range(1, 1 if r.random() < 0.15 else 20):
            if k * f0 > 7000 or (odd and k % 2 == 0):
                continue
            w += r.uniform(0.3, 1.0) / k**roll * np.sin(k * phase + r.uniform(0, 6.28))
        attack, release = int(r.choice([0.001, 0.005, 0.03, 0.15]) * SRC_RATE) + 1, int(r.uniform(0.01, 0.3) * SRC_RATE) + 1
        env = np.minimum(1.0, np.arange(m) / attack) * np.minimum(1.0, (m - np.arange(m)) / release)
        env = env * (1 + r.uniform(0, 0.3) * np.sin(2 * np.pi * r.uniform(0.5, 6) * tt))
        w = w * env / (rms(w) + 1e-9) * r.uniform(0.3, 1.0)
        a, b = max(t, 0), min(t + m, n)
        if b > a:
            x[a:b] += w[a - t : b - t]
        t += int(m * r.uniform(0.3, 1.3))
    return x


def room(r, src, n):
    """(signal at 16 kHz or None, kind)."""
    kind = r.choice(["none", "steady", "talker", "babble", "music", "tv", "tones"], p=[0.08, 0.15, 0.12, 0.08, 0.33, 0.17, 0.07])
    if kind == "none":
        return None, kind
    if kind == "steady":
        x = steady(r, src, n)
    elif kind == "talker":
        x = talker(r, src, n)
    elif kind == "babble":
        x = sum(talker(r, src, n) for _ in range(r.integers(2, 8)))
    elif kind == "music":
        x = music(r, src, n)
    elif kind == "tones":
        x = tones(r, n)
        if rms(x) < 1e-6:
            x = coloured(r, n)
    else:
        a, b = talker(r, src, n), music(r, src, n)
        x = a / rms(a) + r.uniform(0.25, 1.0) * b / rms(b)
    if kind != "steady" and r.random() < 0.15:
        x = x / rms(x) + r.uniform(0.1, 0.7) * steady(r, src, n)
    return x / rms(x), kind


# ---- clips ----

def colouring(r, rate):
    """Power gain per FFT bin of a random microphone: high-pass, tilt and one broad peak or dip."""
    _, _, nfft = F.sizes(rate)
    f = np.maximum(np.arange(nfft // 2 + 1) * rate / nfft, 1.0)
    g = 1.0 / (1.0 + (r.uniform(80, 150) / f) ** (2 * r.integers(1, 3)))
    g = g * (f / 1000.0) ** r.uniform(-1.0, 1.0)  # up to ±3 dB per octave in power
    fc, q, db = r.uniform(200, 5000), r.uniform(0.5, 2.0), r.uniform(-6, 6)
    return g * 10 ** (db / 10 * np.exp(-0.5 * (np.log2(f / fc) * q) ** 2))


def recolour(r, x):
    """Another instrument of the same kind: a random tilt and two broad peaks or dips."""
    f = np.maximum(np.fft.rfftfreq(len(x), 1 / RATE), 30.0)
    db = r.uniform(-2.0, 2.0) * np.log2(f / 500.0)
    for _ in range(2):
        db += r.uniform(-7, 7) * np.exp(-0.5 * (np.log2(f / r.uniform(100, 5000)) * r.uniform(0.7, 2.5)) ** 2)
    return np.fft.irfft(np.fft.rfft(x) * 10 ** (np.clip(db, -15, 15) / 20), len(x))


def synthetic_pluck(r, midi):
    """A plucked string from first principles, 4 s at 48 kHz: partials at k·f0·sqrt(1 + B·k²)
    (stiffness), strengths set by where the string is plucked, each decaying faster the higher
    it is, after a short noisy attack. Wide random ranges, so that "string" is not just the
    timbre of the recorded instruments."""
    f0 = 440.0 * 2.0 ** ((midi - 69) / 12.0)
    n = 4 * RATE
    t = np.arange(n) / RATE
    stiff = 10 ** r.uniform(-5.0, -3.3)
    pick, roll = r.uniform(0.06, 0.45), r.uniform(0.5, 1.8)
    t60 = r.uniform(0.6, 6.0) * (110.0 / f0) ** r.uniform(0.0, 0.5)
    damp, power = r.uniform(0.03, 0.6), r.uniform(1.0, 2.0)
    beat = r.random() < 0.25
    x = np.zeros(n)
    for k in range(1, 61):
        fk = k * f0 * np.sqrt(1.0 + stiff * k * k)
        if fk > 7500.0:
            break
        amp = (abs(np.sin(np.pi * k * pick)) + 0.05) / k**roll * np.exp(r.normal(0, 0.3))
        m = min(n, int(RATE * 1.3 * max(t60 / (1.0 + damp * (k - 1) ** power), 0.02)) + 1)  # until -78 dB
        env = np.exp(-6.91 * t[:m] / (t60 / (1.0 + damp * (k - 1) ** power)))
        x[:m] += amp * env * np.sin(2 * np.pi * fk * t[:m] + r.uniform(0, 6.28))
        if beat:  # the string's second polarisation, slightly detuned
            x[:m] += amp * r.uniform(0.2, 0.8) * env * np.sin(2 * np.pi * fk * (1 + r.uniform(-1.5e-3, 1.5e-3)) * t[:m] + r.uniform(0, 6.28))
    x *= 1.0 - np.exp(-t / r.uniform(2e-4, 4e-3))
    m = int(0.1 * RATE)
    burst = np.convolve(r.standard_normal(m), np.ones(r.integers(1, 40)) / 6.0, "same") * np.exp(-t[:m] / r.uniform(0.003, 0.03))
    x[:m] += r.uniform(0.0, 0.4) * burst * rms(x[:RATE]) / (rms(burst) + 1e-12)
    return x


def frame_energy(x, window, hop):
    cs = np.concatenate([[0.0], np.cumsum(np.square(x))])
    n = (len(x) - window) // hop + 1
    j = np.arange(n) * hop
    return cs[j + window] - cs[j]


def make_clip(seed, src):
    """One clip: fine features [frames, FINE_BINS] float32, string label (-1: ignore), pitch bin (-1: none or ignore), room kind, SNR and the level [frames]."""
    r = np.random.default_rng(seed)
    window, hop, _ = F.sizes(RATE)
    pre, n = int(PRE_S * RATE) // hop * hop, int(CLIP_S * RATE)
    total = pre + n
    notes = np.zeros(total)
    decoys = np.zeros(total)  # single notes of other instruments, placed like plucks: not strings
    events = []
    placed_any = False
    count = r.choice([0, 1, 2], p=[0.3, 0.5, 0.2])
    start = int(r.uniform(-1.0, 2.6) * RATE) if r.random() < 0.85 else int(r.uniform(-1.2, 0.0) * RATE)
    for e in range(count):
        decoy = r.random() < 0.35
        synthetic = not decoy and r.random() < 0.3
        i = src.decoys[r.integers(len(src.decoys))] if decoy else src.draw_string(r)
        # Mostly a string out of tune; sometimes a bigger shift, which also changes the timbre.
        u = r.random()
        cents = 0.0 if u < 0.2 else r.uniform(-70, 70) if u < 0.75 else r.uniform(-300, 300)
        midi = 60 if decoy else src.string_midi[i] + cents / 100.0
        if not F.CLASS_FIRST_MIDI - 0.5 < midi < F.CLASS_FIRST_MIDI + F.NONE - 0.5:
            cents = 0.0
        if synthetic:
            midi, cents = r.uniform(F.CLASS_FIRST_MIDI - 0.4, F.CLASS_FIRST_MIDI + F.NONE - 0.6), 0.0
            x = synthetic_pluck(r, midi)
        else:
            x = upsample((src.others if decoy else src.strings)[i].astype(np.float64) / 32768)
        if r.random() < 0.8:
            x = recolour(r, x)
        if not synthetic and r.random() < 0.3:  # a duller string: the note dies away sooner
            x = x * np.exp(-np.arange(len(x)) / (r.uniform(0.3, 2.0) * RATE))
        if cents != 0.0:
            ratio = 2.0 ** (cents / 1200.0)
            x = np.interp(np.arange(int(len(x) / ratio)) * ratio, np.arange(len(x)), x)
        ratio = 2.0 ** (cents / 1200.0)
        level = rms(x[:RATE])
        if level < 1e-4:
            continue
        x = x / level * (1.0 if not placed_any else 10 ** (r.uniform(-8, 8) / 20))
        placed_any = True
        release = len(x) if synthetic else int(3.0 * RATE / ratio)
        if r.random() < 0.35:  # damped by hand before the release
            cut = int(r.uniform(0.4, 2.8) * RATE)
            fade = int(r.uniform(0.01, 0.08) * RATE)
            x = x[: cut + fade].copy()
            x[cut:] *= np.linspace(1, 0, len(x) - cut)
            release = min(release, cut)
        if events and r.random() < 0.5:  # the new pluck stops the previous note (same string)
            a = pre + start
            fade = min(int(0.02 * RATE), total - a)
            if 0 <= a and fade > 0:
                prev = events[-1]["x"]
                prev[a : a + fade] *= np.linspace(1, 0, fade)
                prev[a + fade :] = 0
        placed = np.zeros(total)
        a, b = max(pre + start, 0), min(pre + start + len(x), total)
        if b > a:
            placed[a:b] = x[a - pre - start : b - pre - start]
        if decoy:
            decoys += placed
        else:
            events.append({"x": placed, "class": int(round(midi)) - F.CLASS_FIRST_MIDI, "bin": F.pitch_bin(midi), "release": pre + start + release})
        start += int(r.uniform(0.5, 2.0) * RATE)
        if pre + start >= total - RATE // 4:
            break

    bed16, kind = room(r, src, int(total / UP) + 1)
    snr = float("nan")
    bed = None if bed16 is None else upsample(bed16)[:total]
    if placed_any and bed is not None:
        u = r.random()
        snr = r.uniform(-8, 10) if u < 0.5 else r.uniform(10, 30) if u < 0.9 else r.uniform(30, 50)
        bed = bed * 10 ** (-snr / 20) / rms(bed[pre:])  # the first note has RMS 1 over its first second
    if events:
        notes = sum(e["x"] for e in events)
    mix = notes + decoys
    if bed is not None:
        mix = mix + bed
    others = decoys if bed is None else bed + decoys  # everything that is not a string
    if bed is None and r.random() < 0.5:  # microphone self-noise; otherwise digital silence around the note
        mix = mix + r.standard_normal(total) * 10 ** (r.uniform(-60, -35) / 20)
    peak = np.abs(mix[pre:]).max()
    gain = 10 ** (r.uniform(-40, -6) / 20) / peak if peak > 0 else 1.0
    if not placed_any and bed is None:
        gain = 10 ** (r.uniform(-90, -50) / 20) / max(peak, 1e-9) if peak > 0 else 1.0

    power = F.frame_power(mix[pre:] * gain, RATE)
    if r.random() < 0.5:
        power = power * colouring(r, RATE)
    feats, level = F.with_level(power, band_weights())
    feats, level = feats.astype(np.float32), level.astype(np.float32)

    frames = feats.shape[0]
    first = pre // hop
    y = np.zeros(frames, dtype=np.int8)
    cls = np.full(frames, F.NONE, dtype=np.int8)
    pb = np.full(frames, -1, dtype=np.int16)
    if events:
        room_e = frame_energy(others, window, hop)[first : first + frames]
        best = np.zeros(frames)
        positive = np.zeros(frames, dtype=bool)
        unsure = np.zeros(frames, dtype=bool)
        ends = (np.arange(frames) * hop + window + pre)
        for e in events:
            en = frame_energy(e["x"], window, hop)
            peak_e = en.max()
            en = en[first : first + frames]
            if peak_e <= 0:
                continue
            sounding = (en >= 1e-3 * peak_e) & (ends <= e["release"] + window // 2)
            unsure |= (en >= 10**-4.5 * peak_e) & ~sounding
            take = sounding & (en > best)
            cls[take] = e["class"]
            pb[take] = e["bin"]
            best = np.where(take, en, best)
            positive |= sounding
        buried = positive & (best < room_e * 10**-1.5)
        y[positive] = 1
        ignore = (unsure & ~positive) | buried
        y[ignore] = -1
        cls[ignore] = -1
        cls[(y == 0)] = F.NONE
        pb[y != 1] = -1
    return feats, y, pb, kind, snr, level


_WEIGHTS = None


def band_weights():
    global _WEIGHTS
    if _WEIGHTS is None:
        _WEIGHTS = F.fine_weights(RATE)
    return _WEIGHTS


_SRC = None


def _work(seed):
    f, y, c, kind, snr, level = make_clip(seed, _SRC)
    return f.astype(np.float16), y, c, kind, snr, level.astype(np.float16)


def shard(root, split, seed, clips, out):
    global _SRC
    import multiprocessing as mp
    _SRC = Sources(root, split)
    base = zlib.crc32(f"{split}-{seed}".encode()) * 1_000_003
    with mp.get_context("fork").Pool(max(1, os.cpu_count() - 1)) as pool:
        res = pool.map(_work, [base + i for i in range(clips)], chunksize=16)
    kinds = sorted({a[3] for a in res})
    np.savez(out, x=np.stack([a[0] for a in res]), y=np.stack([a[1] for a in res]), b=np.stack([a[2] for a in res]),
             kind=np.array([kinds.index(a[3]) for a in res], dtype=np.int8), kinds=np.array(kinds), snr=np.array([a[4] for a in res], dtype=np.float32), m=np.stack([a[5] for a in res]))


if __name__ == "__main__":
    if sys.argv[1] == "pack":
        pack(os.path.expanduser(sys.argv[2]))
    else:
        shard(os.path.expanduser(sys.argv[2]), sys.argv[3], int(sys.argv[4]), int(sys.argv[5]), sys.argv[6])
