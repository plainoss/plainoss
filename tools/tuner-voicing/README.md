# Tuner string listener: training

Trains the small network behind `StringNet.kt` in the guitar tuner
(`apps/guitar-tuner-mobile/shared`). Every 21 ms it says whether a plucked guitar or bass
string is sounding and near which pitch. With `TrackerOptions.stringLead` (off by default) the
tracker shows a note only when the listener hears one and measures its frequency around the
pitch it names. Results are in the app's README.

## The network

19 715 parameters, about 1.6 million multiply-adds per step: 0.12 ms on a laptop JVM, 1.3 ms on a
Pixel 10 Pro (Android runs these loops about ten times slower than a desktop JVM).

- Input: 279 bands, three per semitone from A0 up, as log power minus the frame's mean
  (`features.py`; the same code in Kotlin, at any sample rate), and the frame's level against
  its own averages over the last 3 s and 0.5 s, which says "something just got louder" whatever
  the microphone gain.
- For each of 204 candidate pitches (A0 to E6, a third of a semitone apart) the same small
  network reads the bands at that pitch's half, fundamental and harmonics 2, 3, 4, 5, 6 and 8:
  two convolutions across neighbouring candidates and a GRU over time. A low E and a high E
  are one pattern to it.
- Outputs: a score per candidate (the pitch is the best one) and one "a string is sounding"
  probability, from the state at the best candidate, summaries over all candidates and a
  second GRU.

## Data

Nothing here is committed; sources and shards take about 25 GB in `~/.cache/plain-tuner-voicing`.

| Use         | Source                                                                                                                                                        |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Strings     | NSynth train guitar and bass notes (velocity ≥ 50): all but the synthetic basses, of which a third; 39 200 notes, 274 instruments                             |
| Strings     | Modelled plucks (`data.synthetic_pluck`): stiff-string partials, pick position, faster decay of higher partials; 30 % of the string notes                     |
| Not strings | NSynth train notes of the other families (12 %, 20 800 notes, 678 instruments), as music and as lone notes placed like plucks (lone: no keyboards or mallets) |
| Not strings | Speech Commands words (all but the bench's six and four kept for validation), as one to seven talkers; `white_noise`, `dude_miaowing`                         |
| Not strings | Synthetic: coloured and band noise, fans, mains hum, clatter, held tones with and without vibrato                                                             |
| Validation  | NSynth valid notes, the words bird, happy, stop, zero                                                                                                         |

The bench's material is never used: NSynth test, the words yes, no, seven, house, marvin,
learn, and the four background recordings. NSynth valid has the same instruments as NSynth
test (other notes), so validation says more about the bench than about a new guitar; train
shares no instrument with either.

A clip is 4 s at 48 kHz (sources upsampled as `BenchAudio.upsample` does): a room and up to
two notes, out of tune by up to 70 cents (sometimes 3 semitones), with a random tone colour,
damped or left to ring.

- Rooms: none 8 %, steady noise 15 %, one talker 12 %, babble 8 %, music 33 %, TV 17 %, held
  tones 7 %.
- String level against the room: half the clips −8 to 10 dB, 40 % 10 to 30 dB, the rest 30 to
  50 dB.
- Labels per step: "string" while a string note is within 30 dB of its peak, and its pitch
  candidate. Steps where it is buried 15 dB under the rest, or 30 to 45 dB down, are ignored.
- A second guitar is a string: the listener cannot reject one, by design.

## Steps

```bash
D=~/.cache/plain-tuner-voicing
python3 fetch_nsynth.py valid $D/valid
python3 fetch_nsynth.py train $D/train          # streams 23.8 GB, keeps 7.5 GB
./fetch_words.sh ~/.cache/plain-tuner-bench/download/speech_commands.tar.gz $D
python3 data.py pack $D
python3 data.py shard $D valid 4 6000 $D/gvalid1.npz
for i in 1 2 3 4 5; do python3 data.py shard $D train 5$i 22500 $D/gtrain$i.npz; done
python3 trainp.py $D/model.pt --train $D/gtrain?.npz --valid $D/gvalid1.npz --epochs 10 --shape 24 24 32 5 24
python3 exportp.py $D/model.pt --kotlin ../../apps/guitar-tuner-mobile/shared
```

Training takes 3.4 hours on an M1 Max (AdamW, one-cycle learning rate, batches of 64, every
other batch two clips end to end). The loss is the string cross-entropy plus half the pitch
cross-entropy, with 0.3 of the pitch target on the two neighbouring candidates. Needs numpy
and torch.

`exportp.py --kotlin` writes `StringNetWeights.kt` and the parity vector `StringNetGolden.kt`
(features and outputs of PyTorch for a fixed signal; `StringNetTest` holds Kotlin to 1e-4).
`exportp.py --bin` writes a weight file the bench loads with `TUNER_PITCH_WEIGHTS`, for trying
a model without rebuilding.

## Choosing the thresholds

On a validation copy of the tuner bench, never on the bench:

```bash
python3 make_valid_bench.py $D $D/validbench
# in apps/guitar-tuner-mobile, as for the bench, with
#   TUNER_BENCH_DIR=$D/validbench TUNER_BENCH_STRIDE=4 TUNER_BENCH_SNRS=20,5,0
#   TUNER_BENCH_LEAD=0.6-0.1-0.1,0.7-0.3-0.1     start-agree-keep, adds variants "…@0.6-0.1-0.1"
#   TUNER_BENCH_OUT=results.csv
python3 analyze.py results.csv
```

Rule, fixed before the sweep: at most one point fewer locked and within-5-cent readings than
`recommended-matched` on clean notes and at 20 dB SNR; among those settings, the highest sum
of locks at 5 and 0 dB minus pitch shown in the room alone. Of 14 settings, 5 passed; start
0.6, agree 0.1, keep 0.1 won.

`TUNER_NET_TRACE=1` with `--tests '*netSeparation*'` prints how often the listener says
"string" in each room with and without a note, and how often its pitch is right.

## What was tried

| Change                                                                               | Effect on validation                                                                                                                               |
| ------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| First design: a gate. The pitch detector proposes, a 65 000-parameter network vetoes | Pitch in the room alone falls by a third to a half, but no buried string is found and 2 in 100 clean notes are lost.                               |
| Telling the tracker the true note and onset (no network)                             | At 0 dB 92 to 95 % of notes lock (recommended: 50 to 63 %) once the frequency is measured from the partials near the known pitch: the lead design. |
| Listener leads, 14 600 parameters, 45 000 clips                                      | 0 dB locks 68 to 73 %, pitch in voices alone 21 % → 4 %.                                                                                           |
| Level against its running averages as input                                          | Fewer steady rooms taken for a string; needed for sounds that only differ from a string by how they start.                                         |
| 19 700 parameters, 112 500 clips, 10 epochs                                          | Strings found at 1 % false alarm: 40 % → 59 % of steps. 0 dB locks 73 to 84 %.                                                                     |
| Candidates from B0 instead of A0                                                     | The lowest note sits at the edge of the candidates and is always heard wrong.                                                                      |
| Lone notes of other instruments as negatives, keyboards and mallets excepted         | Organ, brass, reed, voice mostly rejected. A piano note still passes, and music stays the hardest room.                                            |
| A higher "agree" threshold (0.2 and up)                                              | Held tones show nothing at all, but synthetic basses played high, which sound like held tones, lose their lock: 2 to 3 in 100 notes at 20 dB.      |

## The documentation page

`apps/guitar-tuner-mobile/docs/string-listener.html` explains the listener and plays seven bench scenes with what each tracker showed. `ListenerScenes` (jvmTest, opt-in) writes the scenes and `make_doc.py` embeds them; the commands are at the top of `make_doc.py`. Needs ffmpeg.
