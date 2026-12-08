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
import os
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


def with_level(power, weights):
    """(features, level): the level is the mean that the features leave out, per frame."""
    logp = np.log(power @ weights.T + FLOOR)
    m = logp.mean(axis=1)
    return logp - m[:, None], m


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


# --- Fine features of the pitch network (StringNet.kt): three bins per semitone ---------------
FINE = 3
# The lowest note the tuner meets is B0 (MIDI 23); candidates start two semitones lower so that
# a flat B0 is not at the edge. (The first trial networks started at 23: TUNER_FIRST_MIDI=23.)
FINE_FIRST_MIDI = int(os.environ.get("TUNER_FIRST_MIDI", "21"))
FINE_BINS = (114 - FINE_FIRST_MIDI) * FINE  # up to MIDI 113.67
PITCH_BINS = (89 - FINE_FIRST_MIDI) * FINE  # candidate pitches up to MIDI 88.67, one per fine bin
# Partials (and the octave below) read for each candidate pitch, as shifts in fine bins.
HARMONICS = (0.5, 1, 2, 3, 4, 5, 6, 8)
SHIFTS = tuple(int(round(12 * FINE * np.log2(h))) for h in HARMONICS)


def fine_weights(rate):
    """[FINE_BINS, nfft/2 + 1] pooling matrix: triangles to the neighbouring centres, at least one FFT bin each side."""
    _, _, nfft = sizes(rate)
    bin_hz = rate / nfft
    f = np.arange(nfft // 2 + 1) * bin_hz
    centre = lambda b: 440.0 * 2.0 ** ((FINE_FIRST_MIDI + b / FINE - 69) / 12.0)
    w = np.zeros((FINE_BINS, len(f)))
    for b in range(FINE_BINS):
        c = centre(b)
        below = max(c - centre(b - 1), bin_hz)
        above = max(centre(b + 1) - c, bin_hz)
        tri = np.maximum(np.where(f <= c, 1.0 - (c - f) / below, 1.0 - (f - c) / above), 0.0)
        w[b] = tri / tri.sum()
    return w


def pitch_bin(midi):
    """Index of the candidate pitch nearest [midi] (float), or -1 out of range."""
    b = int(round((midi - FINE_FIRST_MIDI) * FINE))
    return b if 0 <= b < PITCH_BINS else -1
