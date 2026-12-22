# Speedometer — Dual-Native Specification & Parity Contract

**Platforms:** Pure Android (Kotlin / Jetpack Compose M3) & Pure iOS (Swift 6 / SwiftUI, iOS 17+)  
**Package / Bundle ID:** `app.plainoss.speedometer`  
**Privacy Promise:** Zero network access (`INTERNET` permission never requested on Android; zero URLSession calls on iOS), no accounts, ads, analytics, or cloud backup. All settings, trips, and checkpoints stay in private device storage. Trips and checkpoints contain **no GPS coordinates or routes**.

---

## 1. Domain Engine (`:androidApp` & `SpeedometerCore`)

All timestamps inside the engine use a **monotonic elapsed clock** in milliseconds (`elapsedMs`). Wall-clock epoch milliseconds (`epochMs`) are used only at trip boundaries, checkpoints, and history sorting.

### 1.1 Units & Formatting (`Units`)

- **SpeedUnit** (cycle order: `KMH` → `MPH` → `KNOTS` → `KMH`):
  - `KMH`: `mpsPerUnit = 1.0 / 3.6`, symbol `"km/h"`, distance `Kilometers` (1000 m), altitude `Meters` (1 m), `alertHysteresis = 3`, `limitRange = 5..300`, `defaultLimit = 50`.
  - `MPH`: `mpsPerUnit = 0.44704`, symbol `"mph"`, distance `Miles` (1609.344 m), altitude `Feet` (0.3048 m), `alertHysteresis = 2`, `limitRange = 5..200`, `defaultLimit = 30`.
  - `KNOTS`: `mpsPerUnit = 1852.0 / 3600.0`, symbol `"kn"`, distance `NauticalMiles` (1852 m), altitude `Meters` (1 m), `alertHysteresis = 2`, `limitRange = 5..160`, `defaultLimit = 20`.
- **Country default:** `MPH` for ISO 3166-1 alpha-2 codes `{US, GB, LR, MM, PR, GU, VI, AS, MP, IM, JE, GG}` (trimmed, uppercased); `KMH` otherwise (including `null`/empty).
- **Display speed:** `floor(fromMps(max(0, mps)) + 0.5 + 1e-9)` as integer (half-up, never negative).
- **Distance formatting:** truncate (not round) like a mechanical odometer: `floor(v * 10^d + 1e-6) / 10^d` with `d = 2` for `v < 10`, `d = 1` for `v < 1000`, `d = 0` otherwise.
- **Altitude:** rounded to nearest integer in unit.
- **Limit snapping & stepping:** `snapLimit(v, unit)` rounds half-up clamped to `unit.limitRange` and converts to m/s. `stepLimit(limitMps, unit, steps)` starts at `defaultLimit` when `null`, otherwise shifts by `steps` whole units and snaps.
- **HMS:** `abs(millis) / 1000` split into `(hours, minutes 0..59, seconds 0..59)`.
- **Fixed formatting:** `Units.fixed(value, decimals)` for `0..6`, rounded half-up (via `roundToLong` on magnitude), suppressing `"-0"`.

### 1.2 Spherical Geo Math (`Geo`)

- `EARTH_RADIUS_M = 6_371_008.8`
- `distanceM`: Haversine great-circle distance with `a` clamped to `[0, 1]`.
- `bearingDeg`: initial great-circle bearing normalized to `[0, 360)`.
- `destination`: point reached along `bearingDeg` for `meters`, longitude normalized to `[-180, 180)`.
- `normalizeDeg`: wraps any angle to `[0, 360)`.
- `compassIndex(deg, points)`: nearest compass index clockwise from North (`0`) for `points ∈ {4, 8, 16}`.

### 1.3 Fix Quality (`FixQuality`)

- `GOOD_MAX_ACCURACY_M = 12.0`, `GOOD_MIN_SATS = 6`.
- `Searching` when `stale == true` or `hAccM == null`.
- `Good` when `hAccM <= 12.0` and (`satsUsed == null || satsUsed <= 0 || satsUsed >= 6`).
- `Weak` otherwise.
- Note: iOS Core Location does not expose satellite counts, so `satsUsed` is always `null` on iOS and accuracy alone decides `Good` vs `Weak`.

### 1.4 Speed Measurement & 1-D Kalman Filter (`SpeedMeasurement`, `SpeedFilter`)

- **Measurement selection (`SpeedMeasurement.from`):**
  1. Use Doppler speed if `speedMps != null && isFinite` and (`speedAccMps == null || speedAccMps <= 2.5`). `sigma = max(speedAccMps ?? 1.0, 0.3)`, `mps = max(0, speedMps)`.
  2. Otherwise derive from `previous` fix if `dtMs ∈ [500, 5000]` and both `hAccM <= 25.0`. `d = haversine(prev, curr)`, `sigma = max((hAcc + prevHAcc) / dt, 0.3)`. To suppress parked jitter, if `d <= max(hAcc, prevHAcc)` then `mps = 0.0`, else `mps = d / dt`.
  3. Otherwise `null`.
- **Kalman filter (`SpeedFilter`):**
  - Random walk: `PROCESS_NOISE = 4.0` (`(2 m/s²)²/s`), `MAX_SPEED_MPS = 120.0`, `MAX_ACCEL_MPS2 = 15.0`, `RESEED_AFTER = 3`.
  - Drop non-finite or `> 120 m/s` readings, and readings with `elapsedMs <= lastUpdatedMs`.
  - Spike rejection: if `|m.mps - speedMps| > 15.0 * dt + 2 * m.sigmaMps`, increment `rejectStreak` and drop; on the 3rd consecutive reject, re-seed directly to `(m.mps, m.variance, elapsedMs)`.
  - Update: `predicted = variance + 4.0 * dt`, `gain = predicted / (predicted + m.variance)`, `speedMps = max(0, speedMps + gain * (m.mps - speedMps))`, `variance = (1 - gain) * predicted`.
- **Zero clamp (`SpeedFilter.clamp`):**
  - `ZERO_CLAMP_MPS = 0.8`. Return `0.0` if `filtered < 0.8` or (`dopplerAccMps != null && filtered < dopplerAccMps`).

### 1.5 Motion Detection (`MotionDetector`)

- Hysteresis: `START_MPS = 1.4`, `START_FIXES = 2`, `STOP_MPS = 0.8`, `STOP_AFTER_MS = 5_000`.
- While stopped: consecutive fixes with `speedMps > 1.4` increment `fastStreak`; at `>= 2` transition to `moving = true`. Any fix `<= 1.4` resets `fastStreak = 0`.
- While moving: `speedMps >= 0.8` clears `slowSinceMs`; `< 0.8` starts/holds `slowSinceMs` and transitions to `moving = false` once `elapsedMs - slowSinceMs >= 5_000`.

### 1.6 Speed Alert (`SpeedAlert`)

- Compared in whole display units (`shown = unit.display(speedMps)`, `limit = unit.display(limitMps)`).
- `TRIGGER_AFTER_MS = 2_000`, `CHIME_INTERVAL_MS = 30_000`.
- When `speedMps == null || limitMps == null`: `quiet()` (preserves counters and `lastChimeMs`).
- While `over == true`: clears only when `unit.fromMps(speedMps) < limit - unit.alertHysteresis` (raw fractional speed, preventing flapping at the limit). Otherwise updates `overBy = max(0, shown - limit)`.
- While `over == false`: if `shown <= limit` clear `aboveSinceMs`; else start/hold `aboveSinceMs`. Once `nowMs - since >= 2_000`, trigger `over = true`, increment `crossings`, increment `vibrations` if `vibrate`, and increment `chimes` (updating `lastChimeMs`) if `chime && (lastChimeMs == null || nowMs - lastChimeMs >= 30_000)`.

### 1.7 Trip Accumulator (`TripAccumulator`, `TripStats`)

- `CONTINUOUS_MS = 3_000`, `MAX_GAP_MS = 30_000`, `MIN_BRIDGE_M = 5.0`, `MAX_POINT_ACC_M = 25.0`.
- Out-of-order / duplicate fixes (`elapsedMs <= lastFixMs`) return unchanged state with `TripDelta.NONE`.
- Track points with `hAccM <= 25.0` are kept in memory only (never persisted) to bridge tunnel gaps.
- Gaps `> 3_000 ms`: if `before.moving && dtMs <= 30_000`, bridge straight-line distance between `lastPoint` and current point when `d > max(5.0, to.hAccM)` and implied speed `<= 120 m/s`. With `autoPause == false` and `dtMs <= 30_000`, `movingMs = dtMs`.
- Continuous segments (`<= 3_000 ms`): `segment = (speedMps * dtMs / 1000.0, dtMs)`.
  - Starting (`after.moving && !before.moving`): credit `startPending + segment`.
  - Staying moving (`after.moving`): if `speedMps < 0.8`, accumulate into `stopPending` (return `NONE`); else credit `stopPending + segment`.
  - Confirming stop (`before.moving && !after.moving`): drop `stopPending` (return `NONE`).
  - Staying stopped: if `after.fastStreak > 0`, accumulate into `startPending`; return `NONE`.
  - With `autoPause == false`, `movingMs` always equals `dtMs` for continuous segments (distance still accrues only while moving).
- `TripStats.avgMps`: `null` when `movingMs < 1_000`, else `distanceM / (movingMs / 1000.0)`.

### 1.8 Gauge Scales & Ambient Palette (`GaugeScale`, `AmbientPalette`)

- Scale ladders `(fullScale, minorStep, majorStep, labelStep)`:
  - `KMH`: `(60, 2, 10, 10)`, `(120, 5, 10, 20)`, `(200, 5, 10, 20)`, `(300, 10, 50, 50)`.
  - `MPH`: `(40, 1, 5, 10)`, `(80, 2, 10, 10)`, `(120, 5, 10, 20)`, `(200, 5, 20, 40)`.
  - `KNOTS`: `(30, 1, 5, 5)`, `(60, 2, 10, 10)`, `(100, 5, 10, 20)`, `(160, 5, 20, 40)`.
- `forSpeeds(unit, recentMaxMps, limitMps)`: smallest ladder entry where `full >= unit.fromMps(max(recentMaxMps, limitMps ?? 0, 0)) * 1.1`, or largest if none fits.
- `AmbientPalette` (packed `0xAARRGGBB`):
  - `TEAL = 0xFF3CC8B4`, `AMBER = 0xFFFFB547`, `RED = 0xFFFF5A4E`, `MUTED = 0xFF8A938F`.
  - With limit (`> 0`): ratio `r = speed / limit`. `<= 0.85` → `TEAL`; `<= 1.0` → lerp `TEAL→AMBER`; `< 1.1` → lerp `AMBER→RED`; `>= 1.1` → `RED`.
  - Without limit: `f = scale.fraction(speed)`. `<= 0.6` → `TEAL`; `> 0.6` → lerp `TEAL→AMBER` (never red).

### 1.9 Speed Series (`SpeedSeries`)

- Fixed-width buckets preserving `(offsetMs, minMps, maxMps, meanMps, count)`.
- `trip(startMs)`: `bucketMs = 1_000`, `maxPoints = 600`, `windowMs = null`. When `size > maxPoints`, doubles `bucketMs` and rebuckets.
- `recent()`: `originMs = 0`, `bucketMs = 1_000`, `maxPoints = 180`, `windowMs = 90_000`. Drops buckets where `offsetMs < start - windowMs`.
- `downsample(points, maxPoints)`: if `points.size > maxPoints`, starts at `max(1, (last.offsetMs - first.offsetMs) / maxPoints + 1)` and doubles width until `size <= maxPoints`.

### 1.10 Trip & Checkpoint Codecs (`TripCodec`, `TripCheckpointCodec`)

- **Trip format:** header `speedometer-trip 1`, `key=value` lines: `start`, `end`, `duration`, `moving`, `distance` (2dp), `max` (2dp), optional `maxAt`, `altMin`, `altMax`, `limit`, `series` (`ΔoffsetMs:minCms:maxCms:meanCms`, comma-separated), `over` (`startMs-endMs`, comma-separated).
- **Checkpoint format:** header `speedometer-active-trip 1`, adds `status` (`paused` | `recording`), `saved`, `span`, `elapsed`, `bucket`, and appends `:count` as the 5th field of each series entry.
- **Forward tolerance:** any version `>= 1` accepted, unknown keys & extra series fields ignored, first occurrence of a key wins. Series decoding is all-or-nothing; over-limit decoding is lenient (skips bad entries). Corrupt headers or missing required keys decode to `null`.
- `TripSummary.isTrivial`: `distanceM < 50.0 || movingMs < 10_000`.
- `TripCheckpoint.RESUME_WINDOW_MS = 2 * 60 * 60 * 1000` (2 hours).

### 1.11 State Transitions & Recovery (`SpeedActions`, `TripRecovery`)

- `DIM_AFTER_MS = 3_000`, `HIDE_AFTER_MS = 6_000`.
- `MAX_SPEED_ACC_MPS = 1.5`, `ALTITUDE_MAX_VACC_M = 15.0`, `ALTITUDE_ALPHA = 0.2`, `HEADING_MIN_MPS = 2.0`, `HEADING_MAX_ACC_DEG = 20.0`.
- `onSample`: ignores non-finite lat/lon/hAccM and `elapsedMs <= lastFix.elapsedMs`; updates filter, clamp, satellites, motion, auto-trip start (back-dating to first fast fix), accumulator, altitude EMA, heading freshness, alert, trip stats/series/over-limit, odometer, and 90 s `recent` sparkline.
- `onTick`: ignores backwards clock; advances trip clock; clears alert and closes over-limit stretch when `displaySpeedMps == null`.
- `endTrip`: returns `TripSummary` (null when Idle) and sets `autoStartArmed = !state.moving`.
- `TripRecovery.plan`:
  - Resumable active checkpoint (`< 2h` old) when `Idle` → restored as `Paused` (gap counted as pause).
  - Older active checkpoint → finished into history if `saveHistory && !isTrivial`.
  - Finished summary (`< 2h` old) → reopened; older → saved to history if `saveHistory && !isTrivial`.
- History retains the newest **50** trips.

---

## 2. Visual Design Tokens (Night Instrument Palette)

Dark-only UI for night driving readability:

- **Background:** True Black `#000000` (default) or Dark Grey `#0A0C0E`
- **Surfaces:** `#13171A` / `#1B2024` / `#242A2F` (sheet `#14181B`, line `#262C31`)
- **Ink:** `#EEF1EE`, **Muted:** `#8A938F`, **Dim:** `#4A524E`, **Track:** `#22282C`
- **Accents:** Amber `#FFB547` (onAmber `#1A1206`), Red `#FF5A4E` (onRed `#1A0605`), Green `#5FD39A`, Teal `#3CC8B4`
- **Typography:** Condensed / system sans with **tabular lining figures** (`tnum` / `.monospacedDigit()`).

---

## 3. Screens & Platform Parity

Both platforms provide:

1. **Live screen:** 4 swipeable gauges (**Numeral**, **Dial** 270°, **Tape**, **Ambient**), GPS pill (Searching / Weak / ±N m / Location off), inline status line (Finding satellites / GPS signal lost), clickable top-bar alert pill (bell + limit when set, opening the alert sheet), unit chip (km/h → mph → kn), tappable limit bar & alert banner (`+N over`, pulsing edge), trip controls, swipe-up gesture for Stats, and 1-tap direct access to HUD, History, and Settings (on Android portrait, History and Settings flank the bottom Stats handle; on landscape, they sit in the top bar). Speed-only mode always renders a subtle low-contrast exit chevron (`48×48 dp` / `44×44 pt`) so users are never trapped; exiting Speed-only returns directly to Live without pushing Stats on top. On wide landscape viewports (landscape phones and iPads), both platforms switch to a balanced horizontal layout with the gauge primary and controls in a side rail.
2. **Stats sheet:** Trip status badge (`REC` when recording, `PAUSED` when paused or auto-paused, `AUTO` when idle with auto-record on, `OFF` when idle with auto-record off), 90-second sparkline with limit header, max (long-press to reset with haptic feedback; hint says `"Hold to reset"` on iOS), moving average, trip distance, moving time, altitude, heading (dimmed when stale), odometer, "Speed only" toggle. (Android keeps duplicate `History` and `Settings` icon buttons in the sheet header; iOS omits them since they live directly on Live.)
3. **Alert sheet:** Speed limit control (`RulerDial` with ruler hint on Android; native `Slider` + on/off `Toggle` without the ruler hint on iOS), ± buttons, turn off, vibrate & chime toggles with summaries.
4. **HUD screen:** Full-screen black with screen-on lock (`FLAG_KEEP_SCREEN_ON` / `isIdleTimerDisabled`), full-brightness boost (optional, forces white digits when on), horizontally mirrored digits, speed bar always shown, controls auto-dim after 3 s (`Mirror` left, `Exit HUD` right), double-tap or `Mirror` button tap flips mirror with brief toast, one-time 2-line hint.
5. **Trip summary, history & detail:** Speed-over-time chart (peak marker, red over-limit line segment & shading, `Range` legend), distance/duration/average/max/altitude-range stats (`Altitude` tile always shown, `–` when nil). `TripSummarySheetView` must never silently discard on swipe-dismiss (`interactiveDismissDisabled` + save-on-dismiss when `saveHistory` is on); when `isTrivial`, `Discard` is primary amber, `Save` is tonal/secondary, and tapping `Discard` discards immediately in 1 tap (confirmation dialog is kept for non-trivial trips and deleting saved trips). History shows discard/delete confirmations (including swipe-to-delete confirmation in `HistoryView`), history-off notice & banner, mini sparkline per row with red max-speed highlight when over limit, newest 50 trips, clear (pluralized count confirmation), on-device note, and checkpoint recovery.
6. **Settings:** Section order — **Display:** Units + `settings_gps_note`, Gauge style, Keep screen on, True black, HUD boost; **Driving:** Speed alert row (dynamic summary & toggles), Auto-record, Auto-pause, Save history; **About:** expandable Version / privacy / license / source rows inside disclosure.
7. **Location onboarding / recovery:** Fresh-install full-screen `LocationGateLayout` (hides live chrome, animated `SpeedPreview`, intro copy, `location_fine_print`; dual `Try again` + `Open settings` when denied or approximate-only). When permission is granted but system GPS/Location Services are off (`servicesEnabled == false`), stay on the live view with the `gps_off` pill and clickable `gps_turn_on` status line.

### Intentional Platform Exceptions

- **Android-only:**
  - **Float overlay** (`SYSTEM_ALERT_WINDOW`): small draggable speed widget over other apps (pill/round, S/M/L, 60–100% opacity, snap-to-side, mini card on tap, close target, long-press style panel).
  - **Picture-in-picture (PiP):** fallback offered when overlay permission is refused or unavailable.
  - **Foreground location service (`TripService`) & notification:** keeps measuring while Float or a trip runs in the background (with Stop/Open actions; auto-stops after 30 min auto-paused without Float).
  - **Satellite counts:** reported via Android `GnssStatus` in the GPS pill.
  - **HUD activity:** dedicated `HudActivity` for brightness and window isolation.
  - **Trip summary `saved` state:** Android shows an inline "Saved" confirmation state after tapping Save; iOS saves and dismisses the modal sheet directly back to Live.
  - **Main Live trip controls:** `SpeedViewModel.toggleTrip()` currently exposes Start/Stop on Android's Live screen (`SpeedSession` and PiP already support `pauseTrip()`/`resumeTrip()`).
- **iOS-only / iOS differences:**
  - No Float overlay, no PiP, no background location service (`NSLocationWhenInUseUsageDescription` only). Trips record while the app is open and checkpoint when moving to background.
  - Core Location does not provide satellite counts; GPS pill shows `Searching` without counts.
  - Live dock exposes Start / Pause / Resume / Stop directly (using `SpeedActions.pauseTrip`/`resumeTrip`).
  - Alert sheet uses a native SwiftUI `Slider` + on/off `Toggle` + ±1/±5 steppers instead of Android's custom `RulerDial`.
  - Navigation uses native iOS modal `.sheet`, `.confirmationDialog`, and swipe-to-delete patterns (in addition to an in-sheet Delete button inside trip detail).
  - HUD is presented full-screen inside the SwiftUI app with `UIScreen.brightness` boost (restored on exit/background) and `UIApplication.shared.isIdleTimerDisabled = true` while active.
  - Alert chime is a generated 44.1 kHz 16-bit mono WAV (two short 880 Hz beeps with soft edges) played via `AVAudioSession` playback with `.duckOthers` and `.mixWithOthers`, paired with `UINotificationFeedbackGenerator(.warning)`.
  - iOS 26+ uses native Liquid Glass chrome via `PlainOssUI` (`packages/ios-foundation`); iOS 17–25 uses translucent dark material fallbacks.

---

## 4. Golden Test Vectors

Located under `specs/speedometer/vectors/`:

- `units_and_geo.json` — conversions, rounding/truncation, country defaults, limit snap/step, HMS, fixed formatting, haversine/bearing/destination/normalize/compass.
- `engine.json` — `FixQuality`, `MotionDetector`, `SpeedMeasurement` (Doppler, derived, jitter), `SpeedFilter` (Kalman, spike rejection, reseed, clamp), `SpeedAlert` (crossing, hysteresis, chime cooldown), `TripAccumulator` (continuous, tunnel gap bridge, auto-pause).
- `gauge_and_trips.json` — `GaugeScale`, `AmbientPalette`, `SpeedSeries`, `TripCodec`, `TripCheckpointCodec`, `TripRecovery`, and end-to-end `SpeedActions` drive scenarios.

Both Android (`:androidApp:testDebugUnitTest`) and iOS (`swift test` in `iosApp/Core`) assert exact equality for discrete/codec/state outputs and documented tolerances (`<= 1e-6` or `<= 1e-3` m for spherical geo) for floating-point math.

---

## 5. Localizations

All 21 locales (`en`, `ar`, `bn`, `de`, `es`, `fr`, `hi`, `id`, `it`, `ja`, `ko`, `mr`, `pt`, `ru`, `ta`, `te`, `tr`, `ur`, `vi`, `zh-CN`, `zh-TW`) live canonically in `apps/speedometer-mobile/i18n/*.json` and are compiled deterministically via:

```bash
python3 tools/i18n/generate_strings.py --app speedometer
```

Never edit generated `strings*.xml` or `.xcstrings` files by hand.
