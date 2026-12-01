# Speedometer Mobile

GPS speed in large digits, floating over other apps, mirrored for the windshield, with a speed alert and trips. Android-first Kotlin Multiplatform app with a native Compose interface. Release application ID: `app.plainoss.speedometer` (debug: `app.plainoss.speedometer.debug`). Minimum Android version: 8.0 (API 26).

## Features

- **Live speed**: opens straight to the speed, with no splash, trial or rating prompt. km/h, mph or knots (mph by default in the US, UK, Liberia and Myanmar); tap the unit chip to cycle. A GPS pill shows Searching with satellite counts, Weak, or the accuracy in metres. Landscape layout, keeps the screen on while visible.
- **Gauges**: Numeral (default; giant tabular digits with a limit bar), Dial (270° analog), Tape and Ambient. Swipe sideways on the live screen to switch.
- **Float**: a small speed widget over other apps (pill or round, three sizes, 60–100 % opacity). Drag it; it snaps to the nearest side and remembers its position. Tap for a mini card with speed, limit and trip distance; drag to the close target to stop; long-press for its style panel. Runs in a location foreground service with a "Float is running" notification (Stop, Open).
- **Picture-in-picture**: offered only when the overlay permission is refused or unavailable, as the fallback for Float.
- **HUD**: black full-brightness screen with horizontally mirrored digits for reading in the windshield. Tap to show Exit and the mirror toggle; double-tap toggles the mirror.
- **Stats sheet** (swipe up): 90-second sparkline, max (long-press to reset), moving average, trip distance, moving time, altitude, heading, odometer and a "Speed only" toggle.
- **Speed alert**: long-press the number to set a limit on a ruler dial. Over the limit the digits and bar turn red, the edge pulses and a "+N over" tag appears; optional vibration once per crossing and a chime at most every 30 s.
- **Trips**: optional automatic start when moving and pause when stopped. The summary shows a speed-over-time chart (max marked, time over the limit shaded), distance, duration, average and max. History keeps the newest 50 trips on the device; history can be turned off. A running trip and an open summary are checkpointed (no coordinates), so they survive Android killing the app: within 2 hours the trip comes back paused (or the summary reopens); an older one is finished at its last checkpoint and saved to history.
- **20 languages**: English, Arabic, Bengali, Chinese (Simplified and Traditional), French, German, Hindi, Indonesian, Italian, Japanese, Korean, Marathi, Portuguese, Russian, Spanish, Tamil, Telugu, Turkish, Urdu and Vietnamese, with right-to-left layouts for Arabic and Urdu.
- **Accessibility**: TalkBack announces the speed at most every 10 s and alerts immediately; all controls are labelled with 48 dp targets.

## Architecture

```
shared/src/commonMain/kotlin/app/plainoss/speedometer/
├── core/   LocationSample, SpeedFilter (1-D Kalman), MotionDetector, FixQuality,
│           TripAccumulator, SpeedAlert, Units (km/h, mph, knots; default by country), Geo
├── trip/   TripSummary, SpeedSeries (peak-preserving downsampling), TripCodec, TripCheckpoint (versioned text)
├── gauge/  GaugeScale (full-scale range and ticks per unit), AmbientPalette
└── state/  SpeedState, SpeedActions (pure reducers: onSample, onTick, trips, limit, unit)
androidApp/src/main/kotlin/app/plainoss/speedometer/
├── SpeedometerApp.kt   owns the single SpeedSession (StateFlow<SpeedState>) for UI, service, Float and PiP
├── MainActivity.kt     permissions, picture-in-picture, keep screen on
├── HudActivity.kt      mirrored full-brightness HUD
├── location/           GPS LocationManager source (1 Hz), GNSS satellite status, permissions
├── service/            TripService (location foreground service), TripNotification, AlertPlayer
├── overlay/            OverlayController (Float window, drag, snap, close target), OverlayPermission
├── data/               SettingsStore (DataStore), TripStore (one file per trip), TripCheckpointStore, odometer
└── ui/                 SpeedApp, live/, gauge/, float/, hud/, pip/, trip/, settings/, onboarding/, components/, theme/
```

The speed engine is pure Kotlin in `shared` (standard library only, times in elapsed milliseconds) and covered by `commonTest`: unit conversions, Kalman filter response, zero clamp, position fallback, spike rejection, stale fixes, stationary jitter, tunnel gaps, auto-pause, alert hysteresis, gauge scales, series downsampling and codec round trips. Doppler speed is used when its reported accuracy is good; otherwise speed is derived from position changes. Platform code (GPS, service, overlay, persistence, Compose UI) stays in `androidApp`, so an iOS app can reuse `shared` unchanged.

## Privacy and permissions

No account, ads, analytics or Google Play services, and no `INTERNET` permission: nothing can leave the phone. Trips and settings are stored in private app storage and excluded from cloud backup and device transfer. See [the privacy policy](../../docs/speedometer-privacy.md).

- **Location** (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`): GPS speed. Approximate-only location gets a recovery screen asking for precise location.
- **Foreground service** (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`): keeps measuring while Float or a trip runs with the app in the background. Started only from the visible app.
- **Notifications** (`POST_NOTIFICATIONS`, Android 13+): the required foreground-service notification with speed, Stop and Open.
- **Display over other apps** (`SYSTEM_ALERT_WINDOW`): Float only. Optional; picture-in-picture is the fallback.
- **Vibration** (`VIBRATE`): speed alert.

`ACCESS_BACKGROUND_LOCATION` is never requested. GPS is registered only while the app is visible, in picture-in-picture, or while the service runs. After 30 minutes auto-paused without Float, the service notifies and stops itself.

## Translations

English strings live in `androidApp/src/main/res/values/strings_*.xml` with comments for translators; each language has the same files in `values-<locale>/`. After changing strings, update every language and run `python3 tools/check_android_translations.py apps/speedometer-mobile` from the repository root, which checks keys, placeholders, arrays and escaping. Store listings for each language are in `androidApp/src/main/play/listings/`.

## Release size

Release builds are shrunk with R8 and resource shrinking, bundle no fonts or Play services, and keep only the app's 21 locales. Upload `androidApp/build/outputs/mapping/release/mapping.txt` with each bundle so Play can deobfuscate crash reports.

## Build and test

Install JDK 17 or 21 and Android SDK Platform 37. Set `ANDROID_HOME`, or create an untracked `local.properties` with `sdk.dir=/absolute/path/to/Android/sdk`.

From the repository root:

```bash
pnpm run speedometer:check
pnpm run speedometer:install
```

Or from this directory:

```bash
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleDebug
./gradlew :androidApp:connectedDebugAndroidTest   # Compose UI tests on a device or emulator
```

The debug APK is written to `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.

## Device checks before a release

1. First launch: the live screen shows at once and asks for location in place. Deny it, then choose approximate only; both show the recovery card with Open settings. Grant precise; the GPS pill moves from Searching to an accuracy within a minute outdoors.
2. Drive or ride with a reference (car speedometer or a second GPS app): the reading follows acceleration without jumping and shows 0 when parked.
3. Start Float, then open a navigation app with turn-by-turn guidance. The widget stays on top, can be dragged and snaps to the side, does not block taps elsewhere, and the close target stops it. Refuse the overlay permission and check the picture-in-picture fallback.
4. Start a trip, turn the screen off and drive for 20 minutes. The notification keeps updating, and the summary's distance matches the route within a few percent.
5. Drive through a tunnel or under a long bridge: the speed dims and shows Searching, then recovers without a spike; the trip distance bridges the gap.
6. Set a speed alert slightly below cruising speed: red digits, edge pulse, one vibration per crossing, chime no more than every 30 s, no flapping at the limit.
7. HUD at night under the windshield: digits read correctly in the glass, brightness is full, Exit is easy to find.
8. Repeat Float, trip and notification checks on Android 8, 12, 14 and 15 or later (overlay permission screen, notification permission, foreground-service type, PiP auto-enter on 12+).
9. Check landscape, 200 % font size, Arabic (right-to-left) and TalkBack.

## Release

Listing text, release notes and graphics are in `androidApp/src/main/play/`. The icon and feature graphic are rendered from `tools/store-artwork/*.svg`, and the screenshots are real emulator captures cropped to Play's 2:1 limit: `python3 -I tools/store-artwork/render.py <live> <float> <hud> <alert> <trip>`. Signed bundles are built, verified and published by `.github/workflows/publish-speedometer-internal.yml` and `publish-speedometer-production.yml`, the same pipeline as AR Ruler's, each paused behind its own repository variable. See [Speedometer releases](../../docs/speedometer-releases.md) for the one-time Play Console and GitHub setup and the pre-filled Data safety, foreground-service, content-rating and audience answers, and [Android releases](../../docs/android-releases.md) for how the shared pipeline works.
