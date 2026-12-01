#!/usr/bin/env bash
# Prepares a folder of real recordings for the Plain Tuner recorded-noise benchmark
# (apps/guitar-tuner-mobile/shared/src/jvmTest/.../RecordedBenchTest.kt).
#
#   notes/  real guitar and bass notes from NSynth (Engel et al. 2017, CC BY 4.0,
#           https://magenta.tensorflow.org/datasets/nsynth), test split, velocity 100
#   noise/  real rooms from DEMAND (Thiemann et al. 2013, CC BY-SA 3.0,
#           https://zenodo.org/record/1227121): cafeteria, street traffic, kitchen
#
# Both are 16 kHz mono, 16-bit. Downloads about 400 MB once into the given folder (default
# ~/.cache/plain-tuner-bench); nothing is committed to the repository. Then:
#
#   TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*RecordedBench*' --info
set -euo pipefail

DIR="${1:-$HOME/.cache/plain-tuner-bench}"
mkdir -p "$DIR/download" "$DIR/notes" "$DIR/noise"
cd "$DIR/download"

fetch() { [ -f "$2" ] || curl -fL --retry 3 -o "$2.part" "$1" && mv -f "$2.part" "$2" 2>/dev/null || true; }

fetch "http://download.magenta.tensorflow.org/datasets/nsynth/nsynth-test.jsonwav.tar.gz" nsynth-test.tar.gz
if [ -z "$(ls -A "$DIR/notes")" ]; then
  # Guitar and bass, acoustic and electric, played at velocity 100.
  tar -xzf nsynth-test.tar.gz --wildcards --strip-components=2 -C "$DIR/notes" \
    'nsynth-test/audio/guitar_acoustic_*-100.wav' 'nsynth-test/audio/guitar_electronic_*-100.wav' \
    'nsynth-test/audio/bass_electronic_*-100.wav' 'nsynth-test/audio/guitar_synthetic_*-100.wav' 2>/dev/null || true
fi

for env in PCAFETER STRAFFIC DKITCHEN; do
  fetch "https://zenodo.org/record/1227121/files/${env}_16k.zip" "$env.zip"
  if [ ! -f "$DIR/noise/$env.wav" ]; then
    unzip -o -j -q "$env.zip" "*/ch01.wav" -d "$env" && mv "$env/ch01.wav" "$DIR/noise/$env.wav"
  fi
done

echo "Notes: $(ls "$DIR/notes" | wc -l | tr -d ' ')  Noise: $(ls "$DIR/noise" | wc -l | tr -d ' ')  in $DIR"
