# Sound benchmarks

Two benchmarks run on recorded sounds:

- **Alert modes** (on a device): how often each alert mode (Crying, Baby sounds, Any sound: YAMNet, the shared
  `RoomLevel` and `AlertDetector`) finds a recorded baby cry and how often it alerts for other sounds.
- **Acoustic loop** (JVM): `HowlDetector` and `HowlGuard` against the same sounds played through a simulated parent
  phone in the nursery (`shared/src/jvmTest/.../noise/AcousticLoopBenchTest.kt`).

## Rerun

```sh
cd apps/baby-monitor-mobile
python3 -I tools/fetch-bench-sounds.py          # ~110 MB into bench-sounds/ (gitignored)
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home

# Alert modes, Android (an emulator or phone; the clips go into the test APK only with -Pbm.benchSounds)
ANDROID_SERIAL=<device> ./gradlew :androidApp:connectedDebugAndroidTest -Pbm.benchSounds \
  -Pandroid.testInstrumentationRunnerArguments.class=app.plainoss.babymonitor.media.AlertBenchTest
adb logcat -d -s BabyMonitor:I | grep -A16 "Alert bench"

# Alert modes, iOS (simulator; reads bench-sounds/ from the source tree)
scripts/build-ios.sh --test "iPhone 17"         # testAlertModesOnRecordedSounds prints the table

# Acoustic loop (JVM): reports in shared/build/noise-bench/
./gradlew :shared:jvmTest --tests '*AcousticLoopBenchTest*' --rerun
```

Without `bench-sounds/` all three skip, so CI needs no downloads. YAMNet can't run in a plain JVM test: LiteRT and
TensorFlow Lite publish runtimes for Android and iOS only, so the alert benchmark runs where the app does,
with the app's own classifier and resampler on each platform (`androidTest/.../media/AlertBenchTest.kt`,
`iosApp/BabyMonitorTests/PlatformTests.swift`).

## Sources and licenses

Nothing downloaded is committed. `tools/fetch-bench-sounds.py` pins every source to a commit and writes
`bench-sounds/MANIFEST.tsv` (path, source URL, license, size, sha256) and `bench-sounds/README.txt`.

| Set                                                                                                                       | What                                                                                                                                                                                                                                                                                                                                                | License                                                                               |
| ------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------- |
| [ESC-50](https://github.com/karolpiczak/ESC-50) @ `33c8ce9`                                                               | all 40 `crying_baby` clips (5 s, 44.1 kHz); 179 negatives from 22 classes: dog, cat, rain, door knock, door creak, footsteps, vacuum cleaner, washing machine, clock tick, snoring, coughing, breathing, laughing, sneezing, keyboard, mouse click, car horn, siren, clock alarm, water drops, pouring water, toilet flush                          | CC BY-NC 3.0 (K. J. Piczak; clips from freesound.org)                                 |
| [donateacry-corpus](https://github.com/gveres/donateacry-corpus) @ `6baf5ac`, cleaned 8 kHz set                           | 120 cries (all of belly pain, burping, discomfort and tired; 45 of hungry)                                                                                                                                                                                                                                                                          | ODbL 1.0 / DbCL 1.0                                                                   |
| [FSD50K](https://huggingface.co/datasets/Fhrozen/FSD50k) eval set @ `ccf1aca` (single files from its Hugging Face mirror) | 40 child speech, 40 giggles, 30 crying and sobbing (child sounds); 30 each of woman speaking, man speaking, conversation, laughter and music without voices (voices and music); 30 mechanical fans (beds). Each without the labels that would blur its group (child speech without adult speech or music, and so on); clips up to 30 s, cut at 10 s | each clip's own: CC0, CC BY 3.0, CC BY-NC 3.0 or Sampling+ (listed in `MANIFEST.tsv`) |

No openly licensed set of infant babbling turned up (FSD50K has no Babbling class, AudioSet only links YouTube
videos), so babbling itself isn't in the bench; child speech and giggles stand in for it.

## Alert modes

### Method

- **Audio**: each clip is mixed to mono and resampled to 16 kHz with the app's own resampler (`Resampler` on
  Android, `PcmResampler` on iOS). Digital silence at the ends is trimmed.
- **Level**: the clip's sounding part (the loudest half of its 20 ms frames) is set to −25 dBFS RMS. That is the
  "0 dB" cry, roughly a baby crying near the phone. −10 and −20 dB simulate distance. Other sounds are tested at 0 and
  −10 dB.
- **Scene**: a quiet room (white noise at −60 dBFS), 3 s of it, the clip, then 12 s of room. 30 s more room before
  that lets the room level settle for Any sound (it isn't classified). Bed scenes put a fan recording (looped) or
  steady white or pink noise at −40 dBFS under the whole scene, and an ESC-50 cry at 0 dB 4 minutes in.
- **Classification**: like the app, the latest 0.975 s window every half second goes through YAMNet. Crying uses "Baby
  cry, infant cry" plus "Crying, sobbing"; Baby sounds also the best of the baby and child classes. Any sound uses
  no model: 20 ms frame levels (as the app's `LevelMeter`) go through `RoomLevel`.
- **Decision**: each window goes through `AlertDetector` in each mode (its rules are in the results below and in
  docs/baby-monitor-protocol.md).
- **Metrics**: a cry or child sound is _found_ when an alert runs between the clip's start and 1 s after its end.
  An everyday sound, voice or music _alerted_ when any alert started in its scene; a bed when one started before
  the cry.

### Results

Android emulator (arm64, LiteRT, the app's `Resampler`), 6 December 2026: 160 cries (40 ESC-50, 120 donateacry),
110 child sounds, 180 everyday sounds, 150 voices and music, 32 beds (30 fans, white and pink noise); 72 256 windows
in 185 s on 4 threads.

```
mode          cries found 0/−10/−20 dB      child sounds 0/−10      everyday 0/−10        voices, music 0/−10   bed alerts  cry on bed
CRYING         65.0 % /  63.1 % /  43.8 %    10.0 % /  10.9 %     0.0 % /   0.6 %     0.0 % /   0.0 %     0.0 %    90.6 %
BABY_SOUNDS    74.4 % /  68.1 % /  48.1 %    24.5 % /  20.9 %     0.6 % /   1.1 %     0.0 % /   0.7 %     0.0 %    93.8 %
ANY_SOUND      99.4 % /  99.4 % /  85.6 %    93.6 % /  88.2 %    89.4 % /  83.8 %    92.6 % /  91.2 %    12.5 %    96.9 %
```

iOS simulator (iPhone 17 Pro, TensorFlow Lite C, the app's AVAudioConverter-based resampler), same day and clips
(two FSD50K clips its reader skips):

```
mode          cries found 0/−10/−20 dB      child sounds 0/−10      everyday 0/−10        voices, music 0/−10   bed alerts  cry on bed
CRYING         64.4 % /  59.4 % /  40.6 %    10.0 % /  11.8 %     0.0 % /   0.6 %     0.0 % /   0.0 %     0.0 %    90.6 %
BABY_SOUNDS    66.9 % /  60.6 % /  43.1 %    24.5 % /  21.8 %     0.6 % /   1.1 %     0.0 % /   0.7 %     0.0 %    93.8 %
ANY_SOUND      99.4 % /  99.4 % /  84.4 %    91.9 % /  90.5 %    89.4 % /  83.8 %    91.9 % /  90.5 %    12.5 %    96.9 %
```

How the crying rule was chosen (Android, Crying mode; the same clips, 5 and 6 December 2026):

```
rule                                                       cries 0/−10/−20 dB    everyday 0/−10   voices 0/−10   cry on bed
1 s windows, 2 of 3 at 0.4 (before)                        57.5 / 46.3 / 27.5     0.6 / 0.0        0 / 0          71.9
1 s windows, 2 of 3 at 0.3                                 59.4 / 52.5 / 36.3     0.6 / 0.0        0 / 0          78.1
1 s windows, 2 of 3 at 0.2                                 65.6 / 60.0 / 38.8     1.1 / 1.1        0 / 0          81.3
0.5 s windows, 2 of 3 at 0.4                               70.0 / 65.0 / 48.8     0.6 / 0.6        0.7 / 0.7      84.4
0.5 s windows, 2 hits ≥ 1.5 s apart within 2.5 s, at 0.2   65.0 / 63.1 / 43.8     0.0 / 0.6        0 / 0          90.6
mean of the last 3 (1 s) at 0.3                            65.6 / 61.3 / 44.4     1.1 / 1.1        0 / 0.7        84.4
```

- **Crying** classifies twice a second (0.975 s windows overlapping by half, so a cry's bursts never fall only on
  window edges) and alerts once two hits at a cry score of 0.2 end at least 1.5 s apart within 2.5 s. The low line
  finds faint and distant cries; the spread keeps out a single stray sound, which scores in two overlapping windows
  (one ESC-50 door creak scores 1.0 for 1.5 s; one FSD50K laugh 0.8–1.0 for 1.5 s: both alert with "2 of 3" on
  half-second windows, neither with the spread). Two classifications a second cost a few ms of CPU a second.
- Rejected: the cry score as the larger of its two classes instead of their sum (fewer cries); adding Wail/moan or
  Screaming (no gain), Whimper (alerts for breathing and a siren); running means (one window at 1.0 alerts on its
  own); scaling quiet windows up before YAMNet (more distant cries, −20 dB 43 → 51 %, but quiet everyday sounds
  can't be checked on this bench: worth a real-room test first).
- **Baby sounds** adds a baby-sound score of 0.15 in 2 of 3 windows a second apart (from the sweep below, made with
  1 s windows; on half-second windows it is checked at every window, which alerts for one more everyday sound and one
  voice at −10 dB). About one short child clip in five: YAMNet scores most child speech as plain "Speech" and
  giggles as "Laughter", which it can't count without alerting for adults. A baby who babbles for minutes gets many
  more chances than one clip.
- **Any sound** finds nearly everything near the phone, by design. Over a steady bed it stays quiet and finds 97 %
  of cries 15 dB above it. The 4 beds that alerted (of 32) are fan recordings that switch on or pulse by 13–25 dB
  within each second, looped every 10 s by the bench; the steady noise beds never alerted. Comparing a second's
  median or 75th-percentile frame instead of its 90th would quiet some of them but loses distant cries (85.6 % →
  7.5 % or 41.9 % at −20 dB), so it stays at the 90th.

The baby-sound threshold sweep (Android, 1 s windows, 0 dB, Baby sounds only):

```
threshold  child found (speech / giggle / sobbing)   voices and music alerted   everyday alerted
0.05       38.2 %  (15 / 10 / 17 of 40 / 40 / 30)    2.0 %                      4.5 %
0.10       28.2 %  (12 /  6 / 13)                    0.7 %                      1.1 %
0.15       21.8 %  ( 9 /  4 / 11)                    0.0 %                      0.6 %
0.20       17.3 %  ( 7 /  1 / 11)                    0.0 %                      0.6 %
0.30       14.5 %  ( 5 /  0 / 11)                    0.0 %                      0.6 %
```

The platforms differ by a few points because their resamplers differ (the 8 kHz donateacry clips most). Both tests
fail below floors a little under these numbers: Crying finds at least 60 % (Android) or 58 % (iOS) of near cries;
Crying and Baby sounds alert for at most 3 % of everyday sounds, voices and music and of beds; Baby sounds finds at
least as many cries as Crying and at least 18 % (Android) or 15 % (iOS) of child sounds; Any sound finds at least
95 % of near cries and alerts for at most 15 % of beds.

The trade-off against the hand-built loudness and voicing detector this replaced: on the same clips and levels in its
own benchmark, it alerted on 100 % of near cries but also on 91 % of the other sounds (a dog, a door, a vacuum cleaner
all alerted). YAMNet alerts on 1 of these 179 and misses short or quiet cries instead.

### Known weaknesses

- **Short and quiet cries**: an alert needs two cry hits 1.5–2.5 s apart. Many donateacry clips are a few
  seconds of fussing at 8 kHz and score below the line in one or both windows; a baby who keeps crying is caught a
  few seconds later, which this one-clip bench doesn't model.
- **Distance**: at −20 dB (a cry far from the phone) Crying detection falls to about 41–44 %; Any sound still finds
  84 %.
- **Latency**: the earliest crying alert comes 1.5 s after the first hit, so about 2.5 s after a cry starts.
- **Bench caveats**: the clips are short (5–7 s), single-microphone recordings. Real phone AGC and room reverb are not
  modelled; fans and steady noise only as beds at one level (−40 dBFS), and the donateacry cries are 8 kHz recordings.
  ESC-50 and some FSD50K clips are non-commercial: use them for testing only, never ship them.
- **Babbling**: no openly licensed babbling clips, so Baby sounds is measured on child speech, giggles and sobbing.
