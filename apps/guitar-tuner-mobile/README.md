# Plain Tuner (mobile)

Guitar, bass and ukulele tuner. Kotlin Multiplatform: Android and iOS share the engine and the whole UI; each platform adds only a host and its microphone, tone and storage adapters.

## Modules

| Module       | What it holds                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| ------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `shared`     | Pure Kotlin, no platform imports. `dsp/` FFT, McLeod pitch method (MPM), `PitchTracker` (noise gate, onset skip, hum and steady-room subtraction, string prior, median + EMA smoothing, note hysteresis, 1 s hold), `TrackerOptions`. `music/` notes, tunings, custom tuning codec. `tone/` sine and Karplus–Strong reference tones. `state/` `TunerEngine` (target string, flat/sharp/in tune, lock after 450 ms in tune, un-lock on drift, auto-advance) and `TunerController` (settings, persistence, listening). `audio/` the `AudioInput` and `TonePlayer` interfaces. |
| `ui`         | Compose Multiplatform screens and the four displays (Dial, Strobe, Field, Trace), headstock string picker, tunings sheet, custom tuning editor, settings, reference tones. Strings in `composeResources/values*/strings_*.xml`.                                                                                                                                                                                                                                                                                                                                             |
| `iosApp`     | XcodeGen project (`project.yml`, generated `iosApp.xcodeproj` checked in). `AppDelegate.swift` puts `MainViewController()` from the `TunerUi` framework in the window. The iOS adapters are Kotlin in `ui/src/iosMain`: `IosAudioInput` (`AVAudioEngine` input tap), `IosTonePlayer` (`AVAudioPlayerNode`), `IosSettingsStore` (DataStore Preferences file in Application Support, same keys as Android), `AudioSession` (play and record, mode `.measurement`, loudspeaker output) and `MainViewController` (microphone permission, foreground, keep-screen-on, theme).    |
| `androidApp` | `MainActivity` (microphone permission, keep-screen-on, back), `AndroidAudioInput` (`AudioRecord`, float PCM, `UNPROCESSED` source when available), `AndroidTonePlayer` (`AudioTrack`), `DataStoreSettingsStore`, Play listing.                                                                                                                                                                                                                                                                                                                                              |

Like AR Ruler and Sun Tracker, the UI lives in the Compose Multiplatform `ui` module, so iOS reuses it unchanged.

## Pitch engine

- Window 4096 samples (guitar, ukulele) or 8192 (bass, down to B0), hop of a quarter window: about 45 readings per second at 48 kHz.
- MPM via FFT autocorrelation, key-maximum peak picking (k = 0.9), parabolic interpolation, an octave guard, and a period refinement over several cycles for noisy input.
- Gate at −55 dBFS and clarity 0.85; a pluck's attack (energy × 2.5) skips two hops.
- Accuracy in tests: below 0.001 cent on clean sines from B0 to E6, under 0.1 cent on synthetic plucks, under 3 cents at 15 dB SNR.
- Noise: steady mains hum (50/60 Hz and harmonics, pitched, never preceded by a pluck) is learned and subtracted from the spectrum before pitch detection; a string fading into background cannot slip to an integer subharmonic without a new pluck; loud sound without a clear pitch for a second sets `PitchReading.noisy`, shown as "Too noisy".
- The app runs `TrackerOptions.Recommended`, two further stages:
  - Steady room sound (fan, traffic, a running tap, room tone) is learned and subtracted like hum, but only while no note is held, at least 1.5 s after the last pluck, and once the room has been unclear for 0.4 s with a level steady to 1.5 dB. Voices and music never qualify, because subtracting sound that comes and goes bends the string's spectrum where that sound is absent.
  - The tracker knows the tuning's strings (not in chromatic mode). When the strongest period is away from every string, a key maximum near a string wins instead, unless it is an overtone of the winner, as hum's 150 Hz is next to D3. A pitch more than 1.5 semitones from every string must hold for 5 hops before it shows, so a big retune still shows but passing voices and other instruments mostly do not.
- `NoiseBenchTest` plucks every guitar string in six synthetic rooms (pink noise, rumble, hum 50/60 Hz, speech bursts, a band) at 20/10/5/0 dB SNR. It asserts no wrong notes from steady noise or hum at 5 dB and above, and that the recommended options are never worse than the plain tracker in any scene. Run with `--info` to print the table.
- Two opt-in benches use real recordings. `tools/tuner-bench/fetch.sh` prepares `~/.cache/plain-tuner-bench`: NSynth guitar and bass notes, DEMAND rooms, and rooms assembled by `make_noise.py` from Speech Commands and other NSynth instruments. It needs about 3.5 GB of downloads and numpy.
  - `RecordedBenchTest`: `TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*RecordedBench*' --info`.
  - `NoiseRobustnessBench` runs the tracker at the phones' 48 kHz with tuner-grade scoring: within 5 ¢, wrong, octave, silent, false pitch in the room alone, and time to lock. Run `--tests '*NoiseRobustnessBench*'`; `TUNER_BENCH_VARIANTS`, `TUNER_BENCH_STRIDE` and `TUNER_BENCH_OUT` select variants, subsample notes and write CSV.
  - Results of 5 December 2026 (`TUNER_BENCH_NOISES=tap,bike,dishes,pink,talker,babble,music,tv`): 191 steady notes (102 bass), averaged over those eight rooms. The prior gets E standard or E A D G, as in Auto mode, so only 14 notes are on a string. The rest are like a string tuned far from its target or a note outside the tuning. Locked / within 5 ¢ / wrong:

    | Notes and mode                            | SNR   | Plain tracker   | Recommended     |
    | ----------------------------------------- | ----- | --------------- | --------------- |
    | On a string (Auto, Pick)                  | 10 dB | 96% / 77% / 3%  | 99% / 80% / 2%  |
    |                                           | 5 dB  | 75% / 51% / 9%  | 92% / 65% / 4%  |
    |                                           | 0 dB  | 30% / 19% / 13% | 57% / 36% / 9%  |
    | Off every string (Auto, Pick)             | 10 dB | 92% / 73% / 5%  | 88% / 73% / 7%  |
    |                                           | 5 dB  | 74% / 48% / 9%  | 73% / 54% / 13% |
    |                                           | 0 dB  | 30% / 18% / 16% | 31% / 21% / 19% |
    | All notes, chromatic (room learning only) | 10 dB | 93% / 73% / 4%  | 93% / 73% / 5%  |
    |                                           | 5 dB  | 74% / 48% / 9%  | 85% / 59% / 10% |
    |                                           | 0 dB  | 30% / 18% / 15% | 50% / 29% / 19% |

    Clean results are unchanged. False pitch in the room alone falls from 24% to 18% with strings and rises to 27% in chromatic mode. Room learning raises wrong readings among other instruments (music room 33% → 42%). Off-string notes pay for the prior: about 80 ms later, and more of them pulled toward a string. Other instruments remain the hardest room in every mode: a single frame cannot separate a string from a louder sustained tone in the same register.

- Experimental, off by default: a learned string detector (`StringVoicing`, `TrackerOptions.voicingGate`). A 65 000-parameter network (three convolutions over 90 semitone bands, a GRU, 166 000 multiply-adds per 21 ms step, 0.15 ms on a laptop JVM, 260 KB of weights in `StringVoicingWeights.kt`) hears whether a plucked string is sounding and at which semitone; the pitch itself still comes from MPM. With the gate, a pitch shows only while the detector gives a string at least 0.1; `voicingSemitoneCheck` also drops a pitch more than a semitone from the one it hears (octaves pass). Training is in `tools/tuner-voicing` (NSynth train, modelled plucks, Speech Commands; nothing from the bench).
  - Results of 6 December 2026 on `NoiseRobustnessBench`, all 191 notes, each as an open string near pitch ("matched"). Locked / within 5 ¢ / wrong / pitch shown in the room alone:

    | Room      | SNR   | Recommended           | With gate             | Gate and semitone check |
    | --------- | ----- | --------------------- | --------------------- | ----------------------- |
    | None      | clean | 96% / 86% / 0% / 0%   | 94% / 85% / 0% / 0%   | 94% / 85% / 0% / 0%     |
    | Steady    | 20 dB | 95% / 84% / 1% / 0%   | 95% / 83% / 1% / 0%   | 95% / 83% / 1% / 0%     |
    |           | 5 dB  | 91% / 64% / 0% / 0%   | 90% / 63% / 0% / 0%   | 89% / 63% / 0% / 0%     |
    | Voices    | 20 dB | 95% / 82% / 2% / 26%  | 94% / 81% / 2% / 9%   | 94% / 82% / 1% / 9%     |
    |           | 10 dB | 94% / 76% / 4% / 26%  | 92% / 74% / 4% / 12%  | 92% / 75% / 3% / 11%    |
    |           | 5 dB  | 88% / 65% / 7% / 26%  | 83% / 60% / 7% / 12%  | 84% / 61% / 5% / 11%    |
    |           | 0 dB  | 62% / 42% / 15% / 26% | 58% / 39% / 10% / 12% | 58% / 41% / 5% / 11%    |
    | Music, TV | 20 dB | 95% / 80% / 3% / 45%  | 94% / 80% / 3% / 35%  | 94% / 80% / 2% / 26%    |
    |           | 10 dB | 94% / 70% / 7% / 45%  | 93% / 70% / 7% / 38%  | 90% / 67% / 6% / 28%    |
    |           | 5 dB  | 80% / 51% / 17% / 45% | 77% / 49% / 17% / 38% | 73% / 49% / 12% / 28%   |
    |           | 0 dB  | 49% / 29% / 33% / 46% | 45% / 26% / 31% / 38% | 41% / 22% / 20% / 27%   |

  - It is not in `Recommended` because it is not free: the four clean notes lost are one synthetic bass played high, and in loud voices or music 4 to 7 in 100 notes no longer lock. Lock time is unchanged (0.23 to 0.29 s). Notes off every string (E standard) lose 1 to 4 points of locks and gain nothing but fewer wrong readings (5 dB: 13% to 8%).
  - Gating only the harmonic rescue (`voicingRescueGate`) does not tame it: music fools the rescue while the string is sounding, when the detector rightly says "string".
  - What limits it is the variety of instruments it has heard (274 guitars and basses): a larger network only learns those better, and a piano or a second guitar is a string to it.

## Commands

Use JDK 17 or 21.

```bash
./gradlew :shared:jvmTest              # engine, tracker, tuner rules, end-to-end controller
./gradlew :ui:jvmTest            # renders each display to ui/build/screens/
./gradlew :androidApp:lintDebug :androidApp:assembleDebug
python3 ../../tools/check_android_translations.py .
```

From the repository root: `pnpm run guitar-tuner:build`, `guitar-tuner:check`, `guitar-tuner:install`.

## iOS

iOS targets are off by default to keep Android builds fast; `-Ptuner.ios=true` turns them on (Mac with Xcode). The Xcode project passes it in its pre-build step, which runs `./gradlew -Ptuner.ios=true :ui:embedAndSignAppleFrameworkForXcode`.

```bash
./gradlew -Ptuner.ios=true :shared:iosSimulatorArm64Test   # common tests on the iOS simulator
cd iosApp
xcodegen generate                                           # after editing project.yml; commit the .xcodeproj too
xcodebuild -project iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator \
  -destination 'platform=iOS Simulator,name=iPhone 17' -derivedDataPath build/dd build
xcrun simctl install booted build/dd/Build/Products/Debug-iphonesimulator/PlainTuner.app
xcrun simctl privacy booted grant microphone app.plainoss.tuner
xcrun simctl launch booted app.plainoss.tuner
```

Or open `iosApp/iosApp.xcodeproj` in Xcode and run; for a device, pick your team under Signing & Capabilities. Bundle id `app.plainoss.tuner` (the Android application id), iOS 16+, iPhone and iPad. The app icon is rendered from the Android launcher vector. Compose Multiplatform checks `CADisableMinimumFrameDurationOnPhone` in `Info.plist` at launch and aborts without it.

On iOS, a refused microphone prompt cannot be shown again, so a refusal leads straight to the screen that opens Settings. A route change or an interruption (call, Siri) stops the input; the controller restarts it once, and coming back to the foreground restarts it again.

## Privacy

Only `RECORD_AUDIO` (iOS: the microphone, `NSMicrophoneUsageDescription`); no internet permission. See [docs/guitar-tuner-privacy.md](../../docs/guitar-tuner-privacy.md).
