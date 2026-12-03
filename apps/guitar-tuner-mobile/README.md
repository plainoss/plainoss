# Plain Tuner (mobile)

Guitar, bass and ukulele tuner. Kotlin Multiplatform: Android and iOS share the engine and the whole UI; each platform adds only a host and its microphone, tone and storage adapters.

## Modules

| Module       | What it holds                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `shared`     | Pure Kotlin, no platform imports. `dsp/` FFT, McLeod pitch method (MPM), `PitchTracker` (noise gate, onset skip, median + EMA smoothing, note hysteresis, 1 s hold). `music/` notes, tunings, custom tuning codec. `tone/` sine and Karplus–Strong reference tones. `state/` `TunerEngine` (target string, flat/sharp/in tune, lock after 450 ms in tune, un-lock on drift, auto-advance) and `TunerController` (settings, persistence, listening). `audio/` the `AudioInput` and `TonePlayer` interfaces.                                                               |
| `ui`         | Compose Multiplatform screens and the four displays (Dial, Strobe, Field, Trace), headstock string picker, tunings sheet, custom tuning editor, settings, reference tones. Strings in `composeResources/values*/strings_*.xml`.                                                                                                                                                                                                                                                                                                                                          |
| `iosApp`     | XcodeGen project (`project.yml`, generated `iosApp.xcodeproj` checked in). `AppDelegate.swift` puts `MainViewController()` from the `TunerUi` framework in the window. The iOS adapters are Kotlin in `ui/src/iosMain`: `IosAudioInput` (`AVAudioEngine` input tap), `IosTonePlayer` (`AVAudioPlayerNode`), `IosSettingsStore` (DataStore Preferences file in Application Support, same keys as Android), `AudioSession` (play and record, mode `.measurement`, loudspeaker output) and `MainViewController` (microphone permission, foreground, keep-screen-on, theme). |
| `androidApp` | `MainActivity` (microphone permission, keep-screen-on, back), `AndroidAudioInput` (`AudioRecord`, float PCM, `UNPROCESSED` source when available), `AndroidTonePlayer` (`AudioTrack`), `DataStoreSettingsStore`, Play listing.                                                                                                                                                                                                                                                                                                                                           |

Like AR Ruler and Sun Tracker, the UI lives in the Compose Multiplatform `ui` module, so iOS reuses it unchanged.

## Pitch engine

- Window 4096 samples (guitar, ukulele) or 8192 (bass, down to B0), hop of a quarter window: about 45 readings per second at 48 kHz.
- MPM via FFT autocorrelation, key-maximum peak picking (k = 0.9), parabolic interpolation, an octave guard, and a period refinement over several cycles for noisy input.
- Gate at −55 dBFS and clarity 0.85; a pluck's attack (energy × 2.5) skips two hops.
- Accuracy in tests: below 0.001 cent on clean sines from B0 to E6, under 0.1 cent on synthetic plucks, under 3 cents at 15 dB SNR.
- Noise: steady mains hum (50/60 Hz and harmonics, pitched, never preceded by a pluck) is learned and subtracted from the spectrum before pitch detection; a string fading into background cannot slip to an integer subharmonic without a new pluck; loud sound without a clear pitch for a second sets `PitchReading.noisy`, shown as "Too noisy".
- `NoiseBenchTest` plucks every guitar string in six synthetic rooms (pink noise, rumble, hum 50/60 Hz, speech bursts, a band) at 20/10/5/0 dB SNR and asserts no wrong notes from steady noise or hum at 5 dB and above. Run with `--info` to print the table.
- `RecordedBenchTest` does the same with real recordings (NSynth guitar and bass notes in DEMAND cafeteria, traffic and kitchen noise). It is opt-in: `tools/tuner-bench/fetch.sh` downloads about 690 MB to `~/.cache/plain-tuner-bench`, then run `TUNER_BENCH_DIR=~/.cache/plain-tuner-bench ./gradlew :shared:jvmTest --tests '*RecordedBench*' --info`. First run (1 December 2026, 191 steady-pitch notes of 315): clean 88% of readings within 10 ¢ of the note's own pitch and 2% wrong; kitchen and street noise at 10–20 dB 83–89% correct and at most 1% wrong; cafeteria chatter at 10 dB 61% correct, and at 5 dB the tuner stays silent and shows "Too noisy" instead of guessing.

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
