#!/usr/bin/env bash
# Speech Commands words for the voicing detector's talkers: every word except the six the bench
# uses (yes no seven house marvin learn), a hashed share of each, and the two background files
# the bench does not use.  fetch_words.sh <speech_commands_v0.02.tar.gz> <data dir>
set -euo pipefail
TAR="$1"; OUT="$2/words"; mkdir -p "$OUT"
tar -tzf "$TAR" | python3 -c '
import sys, zlib
skip = {"yes", "no", "seven", "house", "marvin", "learn"}
for line in sys.stdin:
    p = line.strip().lstrip("./").split("/")
    if len(p) != 2 or not p[1].endswith(".wav"): continue
    if p[0] == "_background_noise_":
        if p[1] in ("white_noise.wav", "dude_miaowing.wav"): print(line.strip())
    elif p[0] not in skip and zlib.crc32(line.strip().encode()) % 100 < 15: print(line.strip())
' > "$OUT.list"
tar -xzf "$TAR" -C "$OUT" -T "$OUT.list"
echo "words: $(wc -l < "$OUT.list")"
