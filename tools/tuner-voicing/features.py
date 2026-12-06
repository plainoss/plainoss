"""Input features of the string-voicing detector, the reference for StringVoicing.kt.

Defined in seconds and Hz, so they are the same at any sample rate:

- frame: the latest 4096/48000 s (85.3 ms), Hann-windowed, zero-padded to a power of two
- hop: 1024/48000 s (21.3 ms)
- power spectrum scaled so that a full-scale sine peaks at 1
- 90 bands, one per semitone, centred on MIDI 24..113 (32.7 Hz .. 5.59 kHz): triangular weights
  reaching to the neighbouring centres, but never narrower than one FFT bin each side;
  weights sum to 1
- ln(band power + 1e-9), minus the mean over the bands of the frame (level-independent)
"""
import numpy as np

REF_RATE = 48000
WINDOW_S = 4096 / REF_RATE
HOP_S = 1024 / REF_RATE
BANDS = 90
FIRST_MIDI = 24
FLOOR = 1e-9
# Semitone classes of the pitch head: MIDI 23..88, then "none".
CLASS_FIRST_MIDI = 23
CLASSES = 67
NONE = CLASSES - 1


def sizes(rate):
    """(window, hop, fft size) in samples at [rate]."""
    window = int(round(WINDOW_S * rate))
    hop = int(round(HOP_S * rate))
    nfft = 1
    while nfft < window:
        nfft *= 2
    return window, hop, nfft


def band_weights(rate):
    """[BANDS, nfft/2 + 1] pooling matrix."""
    _, _, nfft = sizes(rate)
    bin_hz = rate / nfft
    f = np.arange(nfft // 2 + 1) * bin_hz
    centre = lambda b: 440.0 * 2.0 ** ((FIRST_MIDI + b - 69) / 12.0)
    w = np.zeros((BANDS, len(f)))
    for b in range(BANDS):
        c = centre(b)
        below = max(c - centre(b - 1), bin_hz)
        above = max(centre(b + 1) - c, bin_hz)
        tri = np.where(f <= c, 1.0 - (c - f) / below, 1.0 - (f - c) / above)
        tri = np.maximum(tri, 0.0)
        w[b] = tri / tri.sum()
    return w


def hann(window):
    return 0.5 - 0.5 * np.cos(2.0 * np.pi * np.arange(window) / window)


def frame_power(x, rate):
    """Power spectra [frames, nfft/2 + 1] of frames x[j*hop : j*hop + window]."""
    window, hop, nfft = sizes(rate)
    h = hann(window)
    n = (len(x) - window) // hop + 1
    idx = np.arange(window)[None, :] + hop * np.arange(n)[:, None]
    spec = np.fft.rfft(x[idx] * h, nfft, axis=1)
    return (spec.real**2 + spec.imag**2) * (4.0 / h.sum() ** 2)


def from_power(power, weights):
    logp = np.log(power @ weights.T + FLOOR)
    return logp - logp.mean(axis=1, keepdims=True)


def features(x, rate=REF_RATE):
    """[frames, BANDS] features of signal x (float64 in -1..1)."""
    return from_power(frame_power(np.asarray(x, dtype=np.float64), rate), band_weights(rate))


def upsample(x, factor):
    """BenchAudio.upsample: integer-factor Hann-windowed sinc, 16 input samples each side."""
    if factor == 1:
        return x
    half = 16
    x = np.asarray(x, dtype=np.float64)
    pad = np.concatenate([np.zeros(half - 1), x, np.zeros(half)])
    y = np.zeros(len(x) * factor)
    for p in range(factor):
        t = (np.arange(2 * half) - half + 1) - p / factor
        k = np.sinc(t) * (0.5 + 0.5 * np.cos(np.pi * t / (half + 1)))
        acc = np.zeros(len(x))
        for j in range(2 * half):
            acc += pad[j : j + len(x)] * k[j]
        y[p::factor] = acc
    return y
