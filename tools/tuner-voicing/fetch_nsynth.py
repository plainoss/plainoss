"""Streams an NSynth split tarball and keeps only the notes the voicing detector trains on.

  python3 fetch_nsynth.py train|valid <out dir>

Keeps examples.json, the guitar and bass notes (positives, MIDI 23-88; of the many synthetic
basses in train only a share) and a smaller share of the other families (interferers). The choice is by a hash of the note name, so a rerun
keeps the same notes. Nothing is stored but the kept files (the train tarball is 23.8 GB).
"""
import os, re, sys, tarfile, urllib.request, zlib

split, out = sys.argv[1], os.path.expanduser(sys.argv[2])
URL = f"https://storage.googleapis.com/download.magenta.tensorflow.org/datasets/nsynth/nsynth-{split}.jsonwav.tar.gz"
NAME = re.compile(r"([a-z_]+)_([a-z]+)_(\d+)-(\d+)-(\d+)\.wav$")
# Share kept (percent): train is large; valid is small, so more of it.
SYNTH_BASS_PCT, OTHER_PCT = (35, 12) if split == "train" else (100, 25)
os.makedirs(os.path.join(out, "audio"), exist_ok=True)
kept = 0
with urllib.request.urlopen(URL) as r, tarfile.open(fileobj=r, mode="r|gz") as tar:
    for m in tar:
        base = os.path.basename(m.name)
        if base == "examples.json":
            open(os.path.join(out, base), "wb").write(tar.extractfile(m).read())
            continue
        g = NAME.match(base)
        if not g:
            continue
        family, source, pitch, velocity = g.group(1), g.group(2), int(g.group(4)), int(g.group(5))
        h = zlib.crc32(base.encode()) % 100
        if family in ("guitar", "bass"):
            keep = 23 <= pitch <= 88 and velocity >= 50 and (h < SYNTH_BASS_PCT or (family, source) != ("bass", "synthetic"))
        else:
            keep = 28 <= pitch <= 100 and h < OTHER_PCT
        if keep and not os.path.exists(os.path.join(out, "audio", base)):
            tmp = os.path.join(out, base + ".part")
            open(tmp, "wb").write(tar.extractfile(m).read())
            os.replace(tmp, os.path.join(out, "audio", base))
            kept += 1
            if kept % 2000 == 0:
                print(kept, flush=True)
print("kept", kept)
