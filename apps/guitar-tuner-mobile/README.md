# Plain Tuner (mobile)

Guitar, bass and ukulele tuner. Kotlin Multiplatform: Android today, with the engine and the whole UI shared so an iOS app needs only a thin host and a microphone adapter.

## Modules

| Module       | What it holds                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| ------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `shared`     | Pure Kotlin, no platform imports. `dsp/` FFT, McLeod pitch method (MPM), `PitchTracker` (noise gate, onset skip, median + EMA smoothing, note hysteresis, 1 s hold). `music/` notes, tunings, custom tuning codec. `tone/` sine and Karplus–Strong reference tones. `state/` `TunerEngine` (target string, flat/sharp/in tune, lock after 450 ms in tune, un-lock on drift, auto-advance) and `TunerController` (settings, persistence, listening). `audio/` the `AudioInput` and `TonePlayer` interfaces. |
| `sharedUi`   | Compose Multiplatform screens and the four displays (Dial, Strobe, Field, Trace), headstock string picker, tunings sheet, custom tuning editor, settings, reference tones. Strings in `composeResources/values*/strings_*.xml`.                                                                                                                                                                                                                                                                            |
| `androidApp` | `MainActivity` (microphone permission, keep-screen-on, back), `AndroidAudioInput` (`AudioRecord`, float PCM, `UNPROCESSED` source when available), `AndroidTonePlayer` (`AudioTrack`), `DataStoreSettingsStore`, Play listing.                                                                                                                                                                                                                                                                             |

Unlike AR Ruler and Sun Tracker, the UI lives in a Compose Multiplatform module rather than in `androidApp`: almost all of it is custom Canvas drawing, which is shared well, so iOS reuses it unchanged.

## Pitch engine

- Window 4096 samples (guitar, ukulele) or 8192 (bass, down to B0), hop of a quarter window: about 45 readings per second at 48 kHz.
- MPM via FFT autocorrelation, key-maximum peak picking (k = 0.9), parabolic interpolation, an octave guard, and a period refinement over several cycles for noisy input.
- Gate at −55 dBFS and clarity 0.85; a pluck's attack (energy × 2.5) skips two hops.
- Accuracy in tests: below 0.001 cent on clean sines from B0 to E6, under 0.1 cent on synthetic plucks, under 3 cents at 15 dB SNR.

## Commands

Use JDK 17 or 21.

```bash
./gradlew :shared:jvmTest              # engine, tracker, tuner rules, end-to-end controller
./gradlew :sharedUi:jvmTest            # renders each display to sharedUi/build/screens/
./gradlew :androidApp:lintDebug :androidApp:assembleDebug
python3 ../../tools/check_android_translations.py .
```

From the repository root: `pnpm run guitar-tuner:build`, `guitar-tuner:check`, `guitar-tuner:install`.

## iOS

Build the shared modules for iOS with `-Ptuner.ios=true` (Mac with Xcode). The remaining iOS work is an `iosApp` that hosts `TunerApp` in a `ComposeUIViewController` and implements `AudioInput` with `AVAudioEngine` (session mode `.measurement`) and `TonePlayer` with `AVAudioPlayerNode`.

## Privacy

Only `RECORD_AUDIO`; no internet permission. See [docs/guitar-tuner-privacy.md](../../docs/guitar-tuner-privacy.md).
