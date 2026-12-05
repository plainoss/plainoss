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
# ~/.cache/plain-tuner-bench; Speech Commands is streamed and only a few folders are kept);
# nothing is committed to the repository. Then:
#
#   TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*RecordedBench*' --info
#   TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*NoiseRobustnessBench*' --info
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

mkdir -p "$DIR/interferers"
if [ -z "$(ls -A "$DIR/interferers")" ]; then
  # Other instruments, for the music and TV rooms.
  tar -tzf nsynth-test.tar.gz | grep -E '/(keyboard|vocal|brass|reed|string|organ|flute|mallet)_[a-z]+_[0-9]+-[0-9]+-(075|100)\.wav$' > inter.txt
  tar -xzf nsynth-test.tar.gz -C "$DIR/interferers" --strip-components=2 -T inter.txt
fi

if [ ! -d "$DIR/sc/_background_noise_" ]; then
  mkdir -p "$DIR/sc"
  curl -fsSL --retry 3 https://storage.googleapis.com/download.tensorflow.org/data/speech_commands_v0.02.tar.gz |
    tar -xz -C "$DIR/sc" --wildcards './_background_noise_/*' './yes/*' './no/*' './seven/*' './house/*' './marvin/*' './learn/*'
fi
python3 "$HERE/make_noise.py" "$DIR" || echo "make_noise.py failed (needs numpy); assembled rooms skipped"

for env in PCAFETER STRAFFIC DKITCHEN; do
  fetch "https://zenodo.org/record/1227121/files/${env}_16k.zip" "$env.zip"
  if [ ! -f "$DIR/noise/$env.wav" ]; then
    unzip -o -j -q "$env.zip" "*/ch01.wav" -d "$env" && mv "$env/ch01.wav" "$DIR/noise/$env.wav"
  fi
done

echo "Notes: $(ls "$DIR/notes" | wc -l | tr -d ' ')  Noise: $(ls "$DIR/noise" | wc -l | tr -d ' ')  in $DIR"
