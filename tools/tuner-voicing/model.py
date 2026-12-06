"""The string-voicing network: a small convolution over the bands of each frame, a GRU over
frames (causal), and two heads: p(string sounding) and the semitone (MIDI 23..88 or none)."""
import torch
from torch import nn
import features as F


class Voicing(nn.Module):
    def __init__(self, hidden=64, c1=12, c2=12, c3=6):
        super().__init__()
        # Full band resolution throughout: the semitone is a position on the band axis.
        self.conv1 = nn.Conv1d(1, c1, 5, padding=2)
        self.conv2 = nn.Conv1d(c1, c2, 5, padding=2)
        self.conv3 = nn.Conv1d(c2, c3, 5, padding=2)
        self.fc = nn.Linear(c3 * F.BANDS, hidden)
        self.drop = nn.Dropout(0.1)
        self.gru = nn.GRU(hidden, hidden, batch_first=True)
        self.head = nn.Linear(hidden, 1 + F.CLASSES)

    def forward(self, x, h=None):
        """x: [batch, frames, BANDS] -> (string logit [batch, frames], class logits [batch, frames, CLASSES], state)."""
        b, t, n = x.shape
        y = torch.relu(self.conv1(x.reshape(b * t, 1, n)))
        y = torch.relu(self.conv2(y))
        y = torch.relu(self.conv3(y))
        y = self.drop(torch.relu(self.fc(self.drop(y.reshape(b * t, -1))))).reshape(b, t, -1)
        y, h = self.gru(y, h)
        out = self.head(y)
        return out[..., 0], out[..., 1:], h
