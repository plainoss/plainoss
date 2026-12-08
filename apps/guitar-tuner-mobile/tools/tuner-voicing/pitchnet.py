"""The string-pitch network: the same small network looks at every candidate pitch.

For each of PITCH_BINS candidate pitches (a third of a semitone apart) it reads the spectrum at
the candidate's partials (the bins at its harmonics and at the octave below), so the weights are
shared across pitch: a note teaches every pitch, and far fewer weights have to be learned than
with a dense layer over the spectrum. A GRU per candidate (shared weights) remembers how the
energy there has behaved: a pluck starts abruptly and decays at a steady pitch. Outputs: the
salience of every candidate (softmax: which pitch a sounding string has) and one logit for
"a plucked string is sounding", from the pooled states.

The features carry no loudness (each frame has its mean removed), so the network is also told
how loud the frame is against the recent past (level_inputs): the player's string is a new
sound, louder than what the room has been producing. Differences of log levels do not depend
on the microphone gain.
"""
import numpy as np, torch
from torch import nn
import features as F


# Per step (21.3 ms): the level is compared with its running averages over about 3 s and 0.5 s.
LEVEL_ALPHAS = (1.0 / 141.0, 1.0 / 24.0)
LEVEL_CLIP, LEVEL_SCALE = 30.0, 10.0


def level_inputs(m, refs=None):
    """m: numpy [batch, frames] frame levels -> ([batch, frames, 2] float32, refs). Each reference follows the past levels only."""
    m = np.asarray(m, dtype=np.float64)
    a = np.array(LEVEL_ALPHAS)
    if refs is None:
        refs = np.repeat(m[:, :1], len(a), axis=1)
    out = np.empty(m.shape + (len(a),))
    for t in range(m.shape[1]):
        out[:, t] = m[:, t : t + 1] - refs
        refs = refs + a * (m[:, t : t + 1] - refs)
    return (np.clip(out, -LEVEL_CLIP, LEVEL_CLIP) / LEVEL_SCALE).astype(np.float32), refs


class PitchNet(nn.Module):
    def __init__(self, channels=16, hidden=16, head=32, kernel=5, coarse=24):
        super().__init__()
        h = len(F.SHIFTS)
        idx = np.arange(F.PITCH_BINS)[None, :] + np.array(F.SHIFTS)[:, None]  # [H, P] into the fine bins
        self.register_buffer("idx", torch.from_numpy(np.where((idx >= 0) & (idx < F.FINE_BINS), idx, F.FINE_BINS)), persistent=False)
        self.register_buffer("pos", torch.linspace(-1, 1, F.PITCH_BINS)[None, None, :], persistent=False)
        self.conv1 = nn.Conv1d(h + 1 + len(LEVEL_ALPHAS), channels, kernel, padding=kernel // 2)
        self.conv2 = nn.Conv1d(channels, channels, kernel, padding=kernel // 2)
        self.drop = nn.Dropout(0.1)
        self.gru = nn.GRU(channels, hidden, batch_first=True)
        self.out = nn.Conv1d(hidden, 1, 3, padding=1)
        # "Is a string sounding" looks at the whole frame: the state at the most salient pitch,
        # the strongest and the average state, and the spectrum by semitone; then its own memory.
        self.coarse = nn.Linear(F.FINE_BINS // F.FINE, coarse)
        self.fc = nn.Linear(3 * hidden + coarse + len(LEVEL_ALPHAS), head)
        self.memory = nn.GRU(head, head, batch_first=True)
        self.string = nn.Linear(head, 1)

    def forward(self, x, lev, state=None):
        """x: [batch, frames, FINE_BINS], lev: [batch, frames, 2] from level_inputs -> (string logit [batch, frames], salience [batch, frames, PITCH_BINS], state)."""
        b, t, _ = x.shape
        s1, s2 = state if state is not None else (None, None)
        semis = x.reshape(b, t, -1, F.FINE).mean(dim=-1)
        x = torch.cat([x, torch.zeros_like(x[..., :1])], dim=-1).reshape(b * t, -1)
        y = x[:, self.idx]  # [b*t, H, P]
        y = torch.cat([y, self.pos.expand(b * t, 1, -1), lev.reshape(b * t, -1, 1).expand(-1, -1, y.shape[-1])], dim=1)
        y = torch.relu(self.conv1(y))
        y = self.drop(torch.relu(self.conv2(y)))  # [b*t, C, P]
        c, p = y.shape[1], y.shape[2]
        y = y.reshape(b, t, c, p).permute(0, 3, 1, 2).reshape(b * p, t, c)
        g, s1 = self.gru(y, s1)  # [b*p, t, G]
        g = g.reshape(b, p, t, -1).permute(0, 2, 3, 1)  # [b, t, G, p]
        salience = self.out(g.reshape(b * t, -1, p)).reshape(b, t, p)
        at = (g * torch.softmax(salience, dim=-1)[:, :, None, :]).sum(dim=-1)
        pooled = torch.cat([at, g.amax(dim=-1), g.mean(dim=-1), torch.relu(self.coarse(semis)), lev], dim=-1)
        m, s2 = self.memory(self.drop(torch.relu(self.fc(pooled))), s2)
        return self.string(m)[..., 0], salience, (s1, s2)
