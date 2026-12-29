# Sun Tracker Mobile

Where the sun is, where it will be, and what shadow it throws, for any place and time. Spec-Driven Dual-Native app: pure Kotlin + Jetpack Compose Material 3 on Android (`:androidApp`) and pure Swift 6 + SwiftUI on iOS (`iosApp/`, zero KMP/Gradle/Skiko), sharing the authoritative specification, golden vectors, offline time-zone map (`specs/sun-tracker/`), and canonical localizations (`i18n/`). Release application / bundle ID: `app.plainoss.suntracker` (Android debug: `app.plainoss.suntracker.debug`). Minimum Android version: 8.0 (API 26); minimum iOS version: 17.0 (with iOS 26 Liquid Glass via `packages/ios-foundation`).

## Features

- **Sky**: the home screen is the sky, coloured by the sun's real altitude, with today's sun arc, the phase (night, twilight, blue hour, golden hour, daylight) and a details sheet with the next event.
- **Map**: Google map in Streets (default), Dark or Satellite hybrid style. Sunrise, sunset and current-sun bearings, the sun's path ring around the pin, and the pole shadow at true scale with an hourly sweep and tip trace. Long-press to move the pin.
- **Sun times** (in the Sky details): day length always visible, then an altitude chart, a year chart with solstices and equinoxes, and every event from astronomical dawn to astronomical dusk. Handles polar night, midnight sun and DST days.
- **AR**: CameraX preview with the sun path, hour marks, sunrise and sunset points, an arrow to the sun and an optional ground shadow. Uses the rotation-vector sensor with magnetic declination correction; ARCore is not required.
- **20 languages**: English, Arabic, Bengali, Chinese (Simplified and Traditional), French, German, Hindi, Indonesian, Italian, Japanese, Korean, Marathi, Portuguese, Russian, Spanish, Tamil, Telugu, Turkish, Urdu and Vietnamese, with right-to-left layouts for Arabic and Urdu. Dates, months and weekdays follow the device locale.
- **One time control everywhere**: the phase-coloured time ribbon with momentum, snapping to sunrise, noon and sunset, plus a date bar whose year strip reaches any day of the year in one drag, and a Now chip.

## Architecture

```
specs/sun-tracker/
├── SPEC.md                 authoritative behavior, math, state machine & platform asymmetries
├── vectors/*.json          deterministic golden test vectors verified on both Android & iOS
└── assets/tzmap.bin        shared offline time-zone quadtree boundary map (~1 km at borders)
i18n/*.json                 single-source localizations for all 21 languages (compiled via tools/i18n/generate_strings.py)
androidApp/                 pure Kotlin + Jetpack Compose Material 3 (Google Maps, CameraX, SensorManager, DataStore)
iosApp/
├── Core/                   pure Swift 6 SunTrackerCore SwiftPM package + golden vector tests
├── SunTracker/             pure Swift 6 / SwiftUI app (Apple Maps, AVFoundation, CoreMotion, CoreLocation, UserDefaults)
└── SunTrackerTests/        SwiftUI unit & snapshot matrix tests (iPhone + iPad, Light/Dark/RTL/Dynamic Type)
```

All astronomy, geo, sky, map, chart, and AR math is specified in `specs/sun-tracker/SPEC.md` and verified against `specs/sun-tracker/vectors/*.json` in both Android (`./gradlew :androidApp:testDebugUnitTest`) and iOS (`cd iosApp/Core && swift test`). Sunrise, sunset and twilight use the geometric altitude thresholds (−0.833°, −6°, −12°, −18°); displayed altitudes include atmospheric refraction.

Time zones: a place from the device uses the phone's zone. Searched and map-picked places use the shared offline boundary map (`specs/sun-tracker/assets/tzmap.bin`, about 1 km at borders) built from [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder) (ODbL, © OpenStreetMap contributors). Open ocean uses the nautical zone for the longitude. To rebuild it for a new release, download `timezones-with-oceans.geojson.zip`, unzip it and run `python3 -I tools/build_tz_map.py combined-with-oceans.json specs/sun-tracker/assets/tzmap.bin <release>` (needs numpy and Pillow).

### Google Maps

The Map tab uses the Google Maps SDK (Google's normal, dark and satellite/hybrid maps). It needs a Maps API key in the build and Google Play services on the phone; otherwise the tab shows the sun data and a note instead of the map. Create the key in Google Cloud with **Maps SDK for Android** enabled and restrict it to the package names `app.plainoss.suntracker` and `app.plainoss.suntracker.debug` with your debug, upload and Play app-signing SHA-1 certificates. Then add it to `~/.gradle/gradle.properties` (never commit it) and set the same value as a CI secret for release builds:

```properties
sunTracker.mapsApiKey=YOUR_MAPS_API_KEY
```

The current key is "Sun Tracker Android (Maps SDK)" in the `plainoss` Google Cloud project, restricted to Maps SDK for Android, to the debug app with the local debug certificate, and to `app.plainoss.suntracker` with the upload key's and the Play app-signing key's SHA-1. Release builds get it as `SUN_TRACKER_MAPS_API_KEY` or the Gradle property.

Without a key the app builds and runs without a map. Google's logo must stay visible; the map's bottom padding keeps it above the card.

## iOS

The iOS app under `iosApp/` is pure Swift 6 + SwiftUI (no Gradle, no JDK, no Kotlin/Native, no Skia). Bundle ID `app.plainoss.suntracker`, iOS 17.0+, iPhone and iPad, with iOS 26 Liquid Glass chrome via `packages/ios-foundation`:

- **Map**: Apple Maps through MapKit (Streets, Dark, Satellite hybrid). No API key. Rotation is on, tilt is off; Apple's logo and legal link are kept above the bottom card.
- **AR**: AVFoundation back-camera preview (photo preset, aspect fill). Field of view comes from `activeFormat.videoFieldOfView`. Orientation comes from Core Motion true-north (with magnetic-north + WMM2025 fallback) and `showsDeviceMovementDisplay = true`.
- **Location**: Core Location + `CLGeocoder` + bundled `specs/sun-tracker/assets/tzmap.bin`.
- **Settings**: `UserDefaults` (`CA92.1` in `PrivacyInfo.xcprivacy`).
- **Languages**: Generated `Localizable.xcstrings`, `InfoPlist.xcstrings`, and `GeneratedStringArrays.swift` from `i18n/*.json`.

Build and test (requires only Xcode 26+, plus XcodeGen 2.46.0 when editing `project.yml`):

```bash
cd iosApp/Core && swift test
xcodebuild test -project iosApp/SunTracker.xcodeproj -scheme SunTracker \
  -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO
```

The simulator has no camera or compass, so the AR tab there shows the drawn sky with "no compass" and "no camera" notes; check AR on a device. Release builds need an App Store Connect app record for the bundle ID, a distribution certificate and the App Privacy answers (location and camera, not collected).

## Privacy and network

No account, ads or analytics. Network use is limited to the map (Google Maps on Android, Apple Maps on iOS) and the platform geocoder for address search. Location and camera are optional. See [the privacy policy](../../docs/sun-tracker-privacy.md).

## Translations

Canonical strings for all 21 languages live in `i18n/*.json`. Edit only `i18n/*.json` and run:

```bash
python3 tools/i18n/generate_strings.py --app sun-tracker
python3 tools/check_android_translations.py apps/sun-tracker-mobile --check-ios-lproj
```

This regenerates both Android `androidApp/src/main/res/values*/strings*.xml` and Apple `iosApp/SunTracker/Localizable.xcstrings`, `InfoPlist.xcstrings`, and `GeneratedStringArrays.swift`. Store listings for each language are in `androidApp/src/main/play/listings/` and `iosApp/appstore/`.

## Release size

Release builds are shrunk with R8 and resource shrinking, and keep only the app's 21 locales. Upload `androidApp/build/outputs/mapping/release/mapping.txt` with each bundle so Play can deobfuscate crash reports.

## Build and test

Install JDK 17 or 21 and Android SDK Platform 37. Set `ANDROID_HOME`, or create an untracked `local.properties` with `sdk.dir=/absolute/path/to/Android/sdk`.

From the repository root:

```bash
pnpm run sun-tracker:check
pnpm run sun-tracker:install
```

Or from this directory:

```bash
./gradlew :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleDebug
./gradlew :androidApp:connectedDebugAndroidTest
```

The debug APK is written to `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.

## Device checks before a release

1. First launch without location permission shows the fallback card; granting it moves to your place and the Sky colours match the real sky.
2. Scrub the ribbon across midnight and through sunrise; the haptic snap fires and the Now chip returns to the present.
3. Search an address, pick a recent and a favourite, long-press the map to drop a pin; times and zone match a reference such as timeanddate.com.
4. Set a 10 m pole and compare the shadow direction on the map with a real shadow at midday.
5. Open AR outdoors; after a figure-8 calibration the sun disc sits on the real sun within a few degrees. Deny camera permission and check the drawn-sky fallback.
6. Check Tromsø in December (polar night) and June (midnight sun), and a DST change day.
7. Repeat in dark theme, at 200 % font size, and with TalkBack.

## Release

Listing text, release notes and graphics are in `androidApp/src/main/play/`. The icon and feature graphic are rendered from `tools/store-artwork/*.svg`, and the screenshots are real emulator captures cropped to Play's 2:1 limit: `python3 -I tools/store-artwork/render.py <sky> <map> <charts> <year-strip> <night>`. Store graphics, the Play Console app, Data safety form and a publishing workflow are set up like AR Ruler's; see [Android releases](../../docs/android-releases.md).
