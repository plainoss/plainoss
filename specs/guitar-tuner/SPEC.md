# Plain Tuner (`guitar-tuner-mobile`) — Dual-Native Specification

## 1. Identity & Packaging

- **App Name:** Plain Tuner
- **Android Application ID / Namespace:** `app.plainoss.tuner` (`minSdk` from `plainoss.android.app`, `targetSdk = 36`, module `:androidApp`)
- **iOS Bundle ID / Scheme:** `app.plainoss.tuner` / `PlainTuner` (iOS 17.0+, Swift 6, `#available(iOS 26, *)` Liquid Glass via `PlainOssUI`)
- **Permissions & Privacy:**
  - Android: **ONLY** `android.permission.RECORD_AUDIO` (strictly offline; **zero** `INTERNET` permission).
  - iOS: `NSMicrophoneUsageDescription` only; `ITSAppUsesNonExemptEncryption = false`; `CADisableMinimumFrameDurationOnPhone = true` (120 Hz ProMotion); `PrivacyInfo.xcprivacy` declares `CA92.1` (`UserDefaults`).

---

## 2. Music Theory, Note Naming & Tunings

### Pitch & Equal Temperament (`Note`)

- `A4_MIDI = 69`
- `DEFAULT_A4 = 440.0`, `MIN_A4 = 415`, `MAX_A4 = 466` (integer Hz calibration)
- `hz(midi, a4) = a4 * 2^((midi - 69) / 12.0)`
- `midi(hz, a4) = 69 + 12 * log2(hz / a4)`
- `cents(hz, targetHz) = 1200 * log2(hz / targetHz)` (positive = sharp, negative = flat)
- `nearest(hz, a4) = roundToInt(midi(hz, a4))`
- `NoteName.of(midi)`: `pitchClass = ((midi % 12) + 12) % 12`, `octave = floorDiv(midi, 12) - 1`; sharps at pitch classes `{1, 3, 6, 8, 10}`.
- `NoteNaming`:
  - `English`: `C, C♯, D, D♯, E, F, F♯, G, G♯, A, A♯, B`
  - `German`: `C, C♯, D, D♯, E, F, F♯, G, G♯, A, B, H` (pitch class 10 = `B`, 11 = `H`)
  - `Solfege`: `Do, Do♯, Re, Re♯, Mi, Fa, Fa♯, Sol, Sol♯, La, La♯, Si`

### Instruments & Presets (`Tuning`, `Tunings`)

- `Instrument`:
  - `Guitar`: `6..12` strings (`needsLongWindow = false`)
  - `Bass`: `4..6` strings (`needsLongWindow = true` → `8192` window)
  - `Ukulele`: `4..4` strings (`needsLongWindow = false`)
- **20 Built-In Presets (MIDI notes low string → high string position; `12..108`):**
  - Guitar (11): `std` `[40,45,50,55,59,64]`, `dropd` `[38,45,50,55,59,64]`, `half` `[39,44,49,54,58,63]`, `dstd` `[38,43,48,53,57,62]`, `dropc` `[36,43,48,53,57,62]`, `dadgad` `[38,45,50,55,57,62]`, `openg` `[38,43,50,55,59,62]`, `opend` `[38,45,50,54,57,62]`, `opene` `[40,47,52,56,59,64]`, `openc` `[36,43,48,55,60,64]`, `std7` `[35,40,45,50,55,59,64]`
  - Bass (5): `bass4` `[28,33,38,43]`, `bass5` `[23,28,33,38,43]`, `bass6` `[23,28,33,38,43,48]`, `bassdropd` `[26,33,38,43]`, `basshalf` `[27,32,37,42]`
  - Ukulele (4): `uke` `[67,60,64,69]` (re-entrant high G), `ukelow` `[55,60,64,69]`, `ukeD` `[69,62,66,71]`, `ukebari` `[50,55,59,64]`
- **Custom Tuning Codec (`TuningCodec`):**
  - Line format: `id|instrument|notes,comma,separated|name` (newlines in `name` sanitized to spaces).
  - Malformed lines, blank IDs, unknown instruments, empty notes, or notes outside `12..108` are skipped safely.

---

## 3. DSP & Reference Tone Synthesis

### `StringNet` (Learned String Listener)

- Weights file: `specs/guitar-tuner/assets/stringnet-weights.bin` — **19,715 little-endian IEEE 754 float32 values** (`78,860` bytes) across 21 tensors in exact order:
  `[1320, 24, 2880, 24, 1728, 1728, 72, 72, 72, 1, 2232, 24, 3136, 32, 3072, 3072, 96, 96, 32, 1, 1]`.
- Sample-rate agnostic: `WINDOW_SECONDS = 4096.0 / 48000.0`, `HOP_SECONDS = 1024.0 / 48000.0`, `FINE = 3` bands/semitone, `FLOOR = 1e-9`, `HARMONICS = [0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0]`, `LEVEL_ALPHAS = [1/141, 1/24]`, `LEVEL_CLIP = 30.0`, `LEVEL_SCALE = 10.0`.
- Zero allocations in `add(sample)`.
- Golden tolerance: max abs error `< 1e-4f` on `features`, `stringLogit`, and `salience` across all 75 steps of `Signals.goldenPluck()`.

### `Mpm`, `StringHarmonics`, `PitchTracker` (`TrackerOptions.StringLed`)

- Runs `TrackerOptions.StringLed`: `learnRoom = true`, `roomGuardDb = 6.0`, `roomSteadyDb = 1.5`, `oversubtract = 1.0`, `minEnergyLeft = 0.05`, `preferTargets = true`, `offTargetConfirmHops = 5`, `startConfirmHops = 1`, `stringLead = true`, `leadStart = 0.6`, `leadAgree = 0.1`, `leadKeep = 0.1`.
- Window size: `4096` (Guitar/Ukulele) or `8192` (Bass); `hopSize = windowSize / 4`; `minHz = 27.0`, `maxHz = 1600.0`.
- Thresholds: `GATE_DB = -65.0`, `MIN_CLARITY = 0.85`, `ONSET_RATIO = 2.5`, `ONSET_SKIP_HOPS = 2`, `MEDIAN_SIZE = 5`, `EMA_ALPHA = 0.3`, `JUMP_CENTS = 60.0`, `JUMP_CONFIRM_HOPS = 2`, `HOLD_SECONDS = 1.0`, `STEADY_SECONDS = 1.0`, `NOISY_DB = -40.0`, subharmonic slip guard (`ratios 2..8`, `SLIP_CENTS = 25.0`), 50/60 Hz mains hum learning/subtraction (`multiples 0.5, 1, 2, 3, 4`, `MAINS_TOLERANCE = 0.012`), `HARMONIC_START_HOPS = 4`, `LEAD_START_HOPS = 3`, `LEAD_RELEASE_HOPS = 6`, `LEAD_CENTS = 100.0`, `LEAD_HELD_CENTS = 40.0`, `LEAD_SALIENCE = 2.0`.

### `ToneSynth`

- `sine(hz, sampleRate, seconds)`: `0.5` amplitude, `15 ms` linear fade-in/out. Lock blip = `1760.0 Hz`, `0.09 s`. Reference sine = `2.5 s`.
- `pluck(hz, sampleRate, seconds, seed = 1)`: Karplus–Strong with allpass fractional delay (`T60 = 4.0 s`, peak `0.6`, `30 ms` linear fade-out, `3.0 s` reference), deterministic `xorshift32` `SeededRandom` (`0` remaps to `0x9E3779B9`).

---

## 4. State Machine & Controller

### `TunerEngine`

- `LOCK_HOLD_MS = 450`, `DRIFT_MS = 400` (`abs(cents) > max(2 * tol, 6.0)`), `ADVANCE_DELAY_MS = 700`, `HISTORY_SIZE = 240`, `MATCH_SEMITONES = 1.0`.
- `Auto` mode:
  - Unmatched if `tuning.notes.none { abs(midi - it) <= 1.0 }` → `unmatched = true`, `state = Idle`, `targetIndex = null`, `noteMidi = heard`, never locks.
  - Nearest string hysteresis: `0.3` semitones before switching `autoTarget`.
  - 12-string unison pairs (same MIDI note) lock and unlock together.
- `Pick` mode:
  - Compares against `selected` string; `otherString` flags first string `i != selected` with `notes[i] != notes[selected]` and `abs(midi - notes[i]) <= 0.3` (suppresses locking).
  - Auto-advance moves to next undone string `(selected + k) % strings` after `700 ms` when `autoAdvance == true` and not `allDone`.
- `Chromatic` mode: `targetIndex = null`, `noteMidi = heard`, never locks.
- Reading helpers: `farOff = hasSignal && abs(cents) > 50`, `tooHigh = hasSignal && !unmatched && cents > 90`, `semitonesOff = roundToInt(abs(cents) / 100)`.
- `updateSettings`: changing `a4` clears `done` progress; changing `mode` or `toleranceCents` resets hold/drift timers.

### `TunerController` / `TunerStore`

- Input chunk size `CHUNK = 1024` samples on DSP background worker.
- Tapping a string peg (`selectString`) switches to `DetectMode.Pick` **in memory only (not persisted)** so next app launch restores the saved mode.
- Echo mute window when playing any reference tone or lock blip: `mutedUntilMs = nowMs + round(seconds * 1000) + 350`, returning `hz = null` while muted and calling `tracker.reset()` on the first unmuted hop.
- Stale progress reset: if stopped for `> 120_000 ms`, `startListening()` clears `done` progress.
- Up to `MAX_AUDIO_RESTARTS = 3` automatic restarts (`500 ms` delay) on audio error/route change (handles multi-event Bluetooth HFP/A2DP transitions) before surfacing `InputProblem.MicUnavailable`.
- `SettingsCodec` defaults: `a4 = 440`, `tuningId = "std"`, `mode = Auto`, `style = Dial`, `toleranceCents = 3` (`[1, 3, 5]`), `autoAdvance = true`, `haptics = true`, `lockSound = false`, `keepScreenOn = true`, `tone = Pluck`, `theme = System`, `naming = English`, `leftHanded = false`, `recentTunings = []` (max 3).

---

## 5. UI, Platform Adapters & Explicit Asymmetries

### Shared UI Contract (Both Platforms)

- **Zero-docs first-open UX:** Opens directly on the live Tuner screen (`TunerView` / `TunerScreen`). No separate `WelcomeScreen` or full-screen blocking `MicScreen`.
  - Shows an inline `ProblemBanner` at the top when mic permission is not granted (either prompt `"Allow microphone"` or blocked `"Open settings"`) or when `InputProblem.MicUnavailable` (`"Try again"`).
  - Deleting a custom tuning shows an inline `"Deleted <name>"` Undo snackbar/toast that restores both the custom tuning and selection.
  - Non-default A4 (`a4 != 440`) shows a tappable `"A4 = <hz> Hz"` badge opening Settings.
- **4 Pitch Displays:** `Dial` (animated needle + ticks + tolerances + readout + hint), `Strobe` (smooth velocity proportional to `cents`, `strobe_still`/`strobe_left`/`strobe_right` hints), `Field` (full-field color + horizontal level bar), `Trace` (240-hop scrolling cents graph with tolerance band).
- **Controls & Secondary Screens:** `Headstock` peg strip (tap = Manual string pick, long-press = play reference tone, left-handed flip, `allDone` banner + "Tune again"), Mode switch (`Auto` / `Manual` / `Chromatic`), Tuning picker modal sheet (`TuningsSheet`: Instrument tabs + Recent + Presets + Custom tunings), Custom tuning editor (initializes from active instrument tab; 4–12 / 4–6 / 4 strings, +/- semitones, play string, save), Reference tones screen (full-screen push/route), Settings screen (full-screen push/route). Only `TuningsSheet` is presented as a modal sheet.
- **Reduced Motion & Accessibility:** Respect system Reduce Motion; full RTL support while keeping musical note readout and pitch graphs left-to-right (`LTR`).

### Platform Specifics

- **Android:** `AudioRecord` prefers `MediaRecorder.AudioSource.VOICE_RECOGNITION` with `MIC` fallback and explicitly disables AGC/NS/AEC; persists settings via `DataStore`; native `LocalView.current.keepScreenOn`; Jetpack Compose M3 + native `res/values*/strings*.xml`.
- **iOS:** `AVAudioSession` (`.playAndRecord`, `.measurement`, `.defaultToSpeaker`); `AVAudioEngine` input tap using a pre-allocated lock-free ring buffer (zero real-time thread allocations) + `AVAudioPlayerNode` for reference tones; `UserDefaults` persistence; `UIApplication.shared.isIdleTimerDisabled`; `SwiftUI` + `PlainOssUI` (`iOS 17+` with iOS 26 Liquid Glass).
  - Smooth 120 Hz needle/level bar animation (`Animatable` `Shape`/view transform or `TimelineView` spring) and incremental `Strobe` phase integration (`phase += clampedCents * 1.1 * dt`).

### Intentional Platform Exceptions & Legacy Notes

- **iPad Studio Dual-View Rack:** On iOS canvases with `width >= 660 && height >= 620`, `TunerView` renders a dual-view studio layout with the primary pitch meter, stability trace, quick tuning chips, mode picker, and expanded headstock/rack cards simultaneously.
- **iPad haptics:** `set_haptics` is hidden in Settings on iPad (no Taptic Engine).
- **Nullable initial `MicAccess?`:** On iOS, microphone permission state starts as `nil` (`MicAccess?`) while the initial status is resolved asynchronously, avoiding a premature permission banner flash.
- **`TuningsSheet` presentation:** iOS presents `TuningsSheet` with `[.medium, .large]` detents and a toolbar **Done** button (Android uses `ModalBottomSheet` with `skipPartiallyExpanded = true` and scrim/swipe dismissal).
- **No deep links:** Neither platform registers custom URL schemes or App Links/Universal Links.
- **Unused legacy fields:** Legacy onboarding/navigation fields (`onboarded`, `CompleteOnboarding`, `returnTo`) remain unused under the zero-docs first-open flow.

### 1:1 Launch & Parity Checklist

- Cold launch goes straight to `Tuner` on both platforms (no onboarding or welcome screen).
- No automatic microphone permission prompt on launch; users grant it explicitly from the inline banner.
- Intentional iOS differences are explicit above: iPad Studio Dual-View Rack, hidden `set_haptics` on iPad, and `TuningsSheet` toolbar **Done** button.
