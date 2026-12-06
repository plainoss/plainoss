# Tuner string-voicing detector: training

Trains the small network behind `StringVoicing.kt` in the guitar tuner
(`apps/guitar-tuner-mobile/shared`): per 21 ms step, is a plucked guitar or bass string
sounding, and at which semitone. The tracker can use it as a gate in front of the pitch
detector (`TrackerOptions.voicingGate`, off by default). Results are in the app's README.

## Data

Nothing here is committed; the sources take about 12 GB in `~/.cache/plain-tuner-voicing`, each shard of 30 000 clips 1 GB.

| Use         | Source                                                                                                                                                        |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Strings     | NSynth train guitar and bass notes (MIDI 23–88, velocity ≥ 50): all but the synthetic basses, of which a third; 39 200 notes, 274 instruments                 |
| Strings     | Modelled plucks (`data.synthetic_pluck`): stiff-string partials, pick position, faster decay of higher partials; 30 % of the string notes                     |
| Not strings | NSynth train notes of the other families (12 %, 20 800 notes, 678 instruments), as music and as lone notes placed like plucks (lone: no keyboards or mallets) |
| Not strings | Speech Commands words (all but the bench's six and four kept for validation), as one to seven talkers; `white_noise`, `dude_miaowing`                         |
| Not strings | Synthetic: coloured and band noise, fans, mains hum, clatter, held tones with and without vibrato                                                             |
| Validation  | NSynth valid notes, the words bird, happy, stop, zero                                                                                                         |

The bench's material is never used: NSynth test, the words yes, no, seven, house, marvin,
learn, and the four background recordings. NSynth valid has the same instruments as NSynth
test (other notes), so validation says more about the bench than about a new guitar; train
shares no instrument with either.

A clip is 4 s at 48 kHz (sources upsampled as `BenchAudio.upsample` does): a room, and up to
two notes at −8 to 30 dB SNR, out of tune by up to 70 cents (sometimes 3 semitones), with a
random tone colour, damped or left to ring. A frame is "string" while a string note is within
30 dB of its peak; frames where it is buried 15 dB under the rest, or 30 to 45 dB down, are
ignored. A second guitar is a string: the detector cannot reject one, by design.

## Steps

```bash
D=~/.cache/plain-tuner-voicing
python3 fetch_nsynth.py valid $D/valid
python3 fetch_nsynth.py train $D/train          # streams 23.8 GB, keeps 7.5 GB
./fetch_words.sh ~/.cache/plain-tuner-bench/download/speech_commands.tar.gz $D
python3 data.py pack $D
python3 data.py shard $D valid 4 6000 $D/valid.npz
for i in 1 2 3 4; do python3 data.py shard $D train 3$i 30000 $D/train$i.npz; done
python3 train.py $D/model.pt --train $D/train?.npz --valid $D/valid.npz    # 65 min on an M1 Max
python3 evaluate.py $D/valid.npz $D/model.pt     # leak per room at equal recall
python3 diagnose.py $D/model.pt $D 0.1           # lone clean notes, by kind of instrument
python3 export.py $D/model.pt ../../apps/guitar-tuner-mobile/shared
```

`export.py` writes `StringVoicingWeights.kt` and the parity vector `StringVoicingGolden.kt`
(features and outputs of PyTorch for a fixed signal; `StringVoicingTest` holds Kotlin to
1e-4). Needs numpy and torch.

The threshold is chosen on a validation copy of the tuner bench, never on the bench:

```bash
python3 make_valid_bench.py $D $D/validbench
# in apps/guitar-tuner-mobile, as for the bench, with
#   TUNER_BENCH_DIR=$D/validbench TUNER_BENCH_STRIDE=3 TUNER_BENCH_TAUS=0.1,0.2,0.3,0.5
python3 analyze.py results.csv baseline,recommended-matched,nn+recommended@0.1-matched
```

Rule: the highest threshold that costs at most one point of locked and within-5-cent readings
on clean notes and at 20 dB SNR. That was 0.1.

## What was tried

| Change                                                                   | Effect on validation                                                                                       |
| ------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------- |
| Convolutions with stride (bands 90 → 23)                                 | Semitone within one: 26 %. Full resolution: 86 %.                                                          |
| First data: a third of the notes, no lone notes of other instruments     | A lone trumpet, organ or flute note counted as a string 90 % of the time.                                  |
| Lone notes of other instruments as negatives                             | Organ, brass, reed, voice mostly rejected; recall on unseen guitars fell; the app's own pluck scored 0.05. |
| Modelled plucks as positives, no keyboard or mallet among the lone notes | The app's pluck scores 0.8–0.97; best leak at equal recall (music 17 %, was 20–22 %).                      |
| Six times the parameters                                                 | Validation loss rises from the third epoch: it learns the training instruments.                            |
| Lower threshold to continue a note than to start one                     | No change: the notes lost are never scored high.                                                           |
