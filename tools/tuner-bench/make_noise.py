"""Adds assembled rooms to noise/ for the tuner noise bench (needs numpy), all 16 kHz mono:

  tap, bike, dishes, pink   Speech Commands background recordings (Warden 2018, CC BY 4.0)
  talker, babble            one and six streams of Speech Commands words
  music                     overlapping NSynth notes of other instruments (keys, brass, ...)
  tv                        a talker over music

Usage: python3 make_noise.py <bench dir>   (fetch.sh runs it)
"""
import sys, os, glob, wave, numpy as np
B = os.path.expanduser(sys.argv[1]); out = os.path.join(B, "noise"); os.makedirs(out, exist_ok=True)
R = 16000; N = 60 * R; rng = np.random.default_rng(1234)
def read(p):
    with wave.open(p) as w:
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float64) / 32768
        if w.getnchannels() > 1: x = x[::w.getnchannels()]
        assert w.getframerate() == R, p
    return x
def write(name, x):
    x = x / (np.sqrt(np.mean(x**2)) + 1e-12) * 0.1
    x = np.clip(x, -1, 1)
    with wave.open(os.path.join(out, name + ".wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes((x * 32767).astype(np.int16).tobytes())
def loop(x): return np.resize(x, N)
bg = os.path.join(B, "sc/_background_noise_")
for src, name in [("running_tap", "tap"), ("exercise_bike", "bike"), ("doing_the_dishes", "dishes"), ("pink_noise", "pink")]:
    write(name, loop(read(os.path.join(bg, src + ".wav"))))
words = sorted(glob.glob(os.path.join(B, "sc/*/*.wav"))); words = [w for w in words if "_background_" not in w]
def talker(seed):
    r = np.random.default_rng(seed); x = np.zeros(N); t = 0
    while t < N:
        w = read(words[r.integers(len(words))]); w = w / (np.sqrt(np.mean(w**2)) + 1e-9)
        # trim silence around the word
        e = np.convolve(w**2, np.ones(400)/400, "same"); idx = np.where(e > 0.05 * e.max())[0]
        w = w[idx[0]:idx[-1]] if len(idx) else w
        n = min(len(w), N - t); x[t:t+n] += w[:n]; t += n + int(r.uniform(0.05, 0.35) * R)
    return x
write("talker", talker(1))
write("babble", sum(talker(10 + k) for k in range(6)))
inter = sorted(glob.glob(os.path.join(B, "interferers/*.wav")))
def music(seed):
    r = np.random.default_rng(seed); x = np.zeros(N + 5 * R); t = 0
    while t < N:
        w = read(inter[r.integers(len(inter))]); x[t:t+len(w)] += w * r.uniform(0.5, 1.0)
        t += int(r.uniform(0.4, 1.2) * R)
    return x[:N]
write("music", music(2))
tv = talker(3); m = music(4)
write("tv", tv / np.sqrt(np.mean(tv**2)) + 0.5 * m / np.sqrt(np.mean(m**2)))
print(sorted(os.listdir(out)))
