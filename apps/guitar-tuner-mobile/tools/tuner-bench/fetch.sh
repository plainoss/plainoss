#!/usr/bin/env bash
# Prepares a folder of real recordings for the Plain Tuner recorded-noise benchmark
# (apps/guitar-tuner-mobile/shared/src/jvmTest/.../RecordedBenchTest.kt).
#
#   notes/  real guitar and bass notes from NSynth (Engel et al. 2017, CC BY 4.0,
#           https://magenta.tensorflow.org/datasets/nsynth), test split, velocity 100
#   noise/  real rooms from DEMAND (Thiemann et al. 2013, CC BY-SA 3.0,
#           https://zenodo.org/record/1227121): cafeteria, street traffic, kitchen; and rooms
#           assembled by make_noise.py from Speech Commands (Warden 2018, CC BY 4.0) and other
#           NSynth instruments: tap, bike, dishes, pink, talker, babble, music, tv
#
# All 16 kHz mono, 16-bit. Downloads about 3.5 GB once into the given folder (default
# ~/.cache/plain-tuner-bench); nothing is committed to the repository. make_noise.py needs
# numpy. Then (RecordedBenchTest uses the DEMAND rooms unless TUNER_BENCH_NOISES says otherwise):
#
#   TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*RecordedBench*' --info
#   TUNER_BENCH_DIR=~/.cache/plain-tuner-bench TUNER_BENCH_NOISES=tap,bike,dishes,pink,talker,babble,music,tv \\
#     ./gradlew :shared:jvmTest --tests '*NoiseRobustnessBench*' --info
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"

DIR="${1:-$HOME/.cache/plain-tuner-bench}"
mkdir -p "$DIR/download" "$DIR/notes" "$DIR/noise"
cd "$DIR/download"

fetch() { [ -f "$2" ] || curl -fL --retry 3 -o "$2.part" "$1" && mv -f "$2.part" "$2" 2>/dev/null || true; }

fetch "https://storage.googleapis.com/download.magenta.tensorflow.org/datasets/nsynth/nsynth-test.jsonwav.tar.gz" nsynth-test.tar.gz
if [ -z "$(ls -A "$DIR/notes")" ]; then
  # Guitar and bass notes played at velocity 100. Names are listed first so this works with
  # both GNU and BSD tar (only GNU needs --wildcards for patterns).
  tar -tzf nsynth-test.tar.gz | grep -E '/(guitar|bass)_[a-z]+_[0-9]+-[0-9]+-100\.wav$' > members.txt
  tar -xzf nsynth-test.tar.gz -C "$DIR/notes" --strip-components=2 -T members.txt
fi

# Each extraction goes to a temporary folder that is renamed when complete, so an interrupted
# run is redone rather than taken as finished. Members are listed first and passed with -T,
# which works with both GNU and BSD tar.
extract() { # archive, member pattern, destination, tar options...
  local archive="$1" pattern="$2" dest="$3"; shift 3
  [ -d "$dest" ] && return 0
  rm -rf "$dest.part" && mkdir -p "$dest.part"
  tar -tzf "$archive" | { grep -E "$pattern" || true; } > "$dest.list"
  tar -xzf "$archive" -C "$dest.part" "$@" -T "$dest.list"
  mv "$dest.part" "$dest"
}

# Other instruments, for the music and TV rooms.
extract nsynth-test.tar.gz '/(keyboard|vocal|brass|reed|string|organ|flute|mallet)_[a-z]+_[0-9]+-[0-9]+-(075|100)\.wav$' \
  "$DIR/interferers" --strip-components=2

# Speech Commands: background recordings and a few words for the talker and babble rooms.
fetch "https://storage.googleapis.com/download.tensorflow.org/data/speech_commands_v0.02.tar.gz" speech_commands.tar.gz
extract speech_commands.tar.gz '^(\./)?(_background_noise_|yes|no|seven|house|marvin|learn)/[^/]+\.wav$' "$DIR/sc"

python3 "$HERE/make_noise.py" "$DIR" || echo "make_noise.py failed (needs numpy); assembled rooms skipped"

for env in PCAFETER STRAFFIC DKITCHEN; do
  fetch "https://zenodo.org/record/1227121/files/${env}_16k.zip" "$env.zip"
  if [ ! -f "$DIR/noise/$env.wav" ]; then
    unzip -o -j -q "$env.zip" "*/ch01.wav" -d "$env" && mv "$env/ch01.wav" "$DIR/noise/$env.wav"
  fi
done

echo "Notes: $(ls "$DIR/notes" | wc -l | tr -d ' ')  Noise: $(ls "$DIR/noise" | wc -l | tr -d ' ')  in $DIR"
