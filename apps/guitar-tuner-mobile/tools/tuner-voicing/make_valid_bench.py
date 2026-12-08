"""Builds a validation copy of the tuner bench folder (notes/ and noise/) from NSynth valid and
the validation words, for choosing the thresholds without looking at the real bench.

  python3 make_valid_bench.py <data dir> <out dir>

Same recipe as apps/guitar-tuner-mobile/tools/tuner-bench/make_noise.py, other material: notes are NSynth valid guitar
and bass at velocity 100; talker, babble, music and tv use the validation words (bird happy stop
zero) and NSynth valid notes of other instruments; the four steady rooms are synthetic (band
noise for the tap, a fan for the bike, clatter for the dishes, pink noise).
"""
import os, shutil, sys, wave, glob, re
import numpy as np
import data

root, out = os.path.expanduser(sys.argv[1]), os.path.expanduser(sys.argv[2])
R = data.SRC_RATE
N = 60 * R
os.makedirs(os.path.join(out, "notes"), exist_ok=True)
os.makedirs(os.path.join(out, "noise"), exist_ok=True)
for f in sorted(glob.glob(os.path.join(root, "valid", "audio", "*.wav"))):
    if re.search(r"/(guitar|bass)_[a-z]+_\d+-\d+-100\.wav$", f):
        shutil.copy(f, os.path.join(out, "notes"))
src = data.Sources(root, "valid")


def write(name, x):
    x = np.clip(x / data.rms(x) * 0.1, -1, 1)
    with wave.open(os.path.join(out, "noise", name + ".wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes((x * 32767).astype(np.int16).tobytes())


def talker(seed):
    r = np.random.default_rng(seed)
    return data.talker(r, src, N)


def music(seed):
    r = np.random.default_rng(seed); x = np.zeros(N + 5 * R); t = 0
    while t < N:
        w = src.others[r.integers(len(src.others))].astype(np.float64) / 32768
        x[t : t + len(w)] += w * r.uniform(0.5, 1.0)
        t += int(r.uniform(0.4, 1.2) * R)
    return x[:N]


r = np.random.default_rng(5)
f = np.fft.rfftfreq(N, 1 / R)
shape = lambda g: np.fft.irfft(np.fft.rfft(r.standard_normal(N)) * g, N)
write("pink", shape(np.maximum(f, 20.0) ** -0.5))
write("tap", shape(1 / np.sqrt(1 + (1500 / np.maximum(f, 1)) ** 4)))
fan = shape(np.maximum(f, 20.0) ** -0.8) * (1 + 0.3 * np.sin(2 * np.pi * 1.7 * np.arange(N) / R))
write("bike", fan / data.rms(fan) + 0.4 * np.sin(2 * np.pi * 73 * np.arange(N) / R) + 0.2 * np.sin(2 * np.pi * 146 * np.arange(N) / R))
dishes = np.concatenate([data.clatter(np.random.default_rng(100 + k), 4 * R) for k in range(15)])
write("dishes", dishes / data.rms(dishes) + 0.15 * shape(np.ones(len(f))))
write("talker", talker(1))
write("babble", sum(talker(10 + k) for k in range(6)))
write("music", music(2))
tv, m = talker(3), music(4)
write("tv", tv / data.rms(tv) + 0.5 * m / data.rms(m))
print(len(os.listdir(os.path.join(out, "notes"))), "notes", sorted(os.listdir(os.path.join(out, "noise"))))
