# Sun Tracker Mobile

Where the sun is, where it will be, and what shadow it throws, for any place and time. Android-first Kotlin Multiplatform app whose Compose Material 3 interface is shared Compose Multiplatform code, ready for an iOS app. Release application ID: `app.plainoss.suntracker` (debug: `app.plainoss.suntracker.debug`). Minimum Android version: 8.0 (API 26).

## Features

- **Sky**: the home screen is the sky, coloured by the sun's real altitude, with today's sun arc, the phase (night, twilight, blue hour, golden hour, daylight) and a details sheet with the next event.
- **Map**: Google map in Streets (default), Dark or Satellite hybrid style. Sunrise, sunset and current-sun bearings, the sun's path ring around the pin, and the pole shadow at true scale with an hourly sweep and tip trace. Long-press to move the pin.
- **Sun times** (in the Sky details): day length always visible, then an altitude chart, a year chart with solstices and equinoxes, and every event from astronomical dawn to astronomical dusk. Handles polar night, midnight sun and DST days.
- **AR**: CameraX preview with the sun path, hour marks, sunrise and sunset points, an arrow to the sun and an optional ground shadow. Uses the rotation-vector sensor with magnetic declination correction; ARCore is not required.
- **20 languages**: English, Arabic, Bengali, Chinese (Simplified and Traditional), French, German, Hindi, Indonesian, Italian, Japanese, Korean, Marathi, Portuguese, Russian, Spanish, Tamil, Telugu, Turkish, Urdu and Vietnamese, with right-to-left layouts for Arabic and Urdu. Dates, months and weekdays follow the device locale.
- **One time control everywhere**: the phase-coloured time ribbon with momentum, snapping to sunrise, noon and sunset, plus a date bar whose year strip reaches any day of the year in one drag, and a Now chip.

## Architecture

```
shared/src/commonMain/kotlin/app/plainoss/suntracker/
├── core/   SolarCalculator (NOAA), SunEvents, SunPhase/PhaseTimeline, Shadow/ShadowSweep,
│           SunCalendar (zone-aware days, year series), Seasons, Units/Format
├── geo/    GeoPoint, TimeZoneMap (offline boundary quadtree), TimeZoneResolver fallback
├── sky/    SkyProjection (az/alt → screen for a camera pose), SkyPalette
└── state/  SunState, Place, SunActions (pure reducers)
ui/src/commonMain/  Compose Multiplatform (Android + iOS)
├── kotlin/app/plainoss/suntracker/
│   ├── SunViewModel.kt   shared state, clock, persistence
│   ├── data/             PlaceStore (DataStore), PlaceLookup interface, MapStyle
│   ├── platform/         SunPlatform: map, camera, sensors, status bar (implemented per platform)
│   └── ui/               SunApp (tabs), sky/, map/, ar/, charts/, components/, theme/, i18n/
└── composeResources/     strings in every language
ui/src/iosMain/           MainViewController (the entry point an iOS app embeds), iOS date formatting
androidApp/src/main/kotlin/app/plainoss/suntracker/
├── MainActivity.kt   wires the view model, permissions and platform together
└── platform/         AndroidSunPlatform (Google Maps, CameraX, rotation-vector sensor),
                      AndroidPlaceLookup (LocationManager + Geocoder), SettingsStore
```

All astronomy is in `shared` and covered by `commonTest` reference cases from the NOAA Solar Calculator and published equinox/solstice times. Sunrise, sunset and twilight use the geometric altitude thresholds (−0.833°, −6°, −12°, −18°); displayed altitudes include atmospheric refraction. The whole interface and app state live in `ui`; only what talks to the operating system (sensors, camera, map, location, permissions) is in `androidApp`, behind the `SunPlatform` and `PlaceLookup` interfaces. An iOS app implements those in Kotlin (MapKit, AVFoundation, Core Motion, Core Location) and shows `MainViewController` from the `SunTrackerUi` framework that `ui` builds; `./gradlew :ui:linkDebugFrameworkIosSimulatorArm64` checks that it links. iOS targets build only on macOS.

Time zones: a place from the device uses the phone's zone. Searched and map-picked places use a bundled offline boundary map (`androidApp/src/main/assets/tzmap.bin`, about 1 km at borders) built from [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder) (ODbL, © OpenStreetMap contributors). Open ocean uses the nautical zone for the longitude. To rebuild it for a new release, download `timezones-with-oceans.geojson.zip`, unzip it and run `python3 -I tools/build_tz_map.py combined-with-oceans.json androidApp/src/main/assets/tzmap.bin <release>` (needs numpy and Pillow).

### Google Maps

The Map tab uses the Google Maps SDK (Google's normal, dark and satellite/hybrid maps). It needs a Maps API key in the build and Google Play services on the phone; otherwise the tab shows the sun data and a note instead of the map. Create the key in Google Cloud with **Maps SDK for Android** enabled and restrict it to the package names `app.plainoss.suntracker` and `app.plainoss.suntracker.debug` with your debug, upload and Play app-signing SHA-1 certificates. Then add it to `~/.gradle/gradle.properties` (never commit it) and set the same value as a CI secret for release builds:

```properties
sunTracker.mapsApiKey=YOUR_MAPS_API_KEY
```

The current key is "Sun Tracker Android (Maps SDK)" in the `plainoss` Google Cloud project, restricted to Maps SDK for Android, to the debug app with the local debug certificate, and to `app.plainoss.suntracker` with the upload key's and the Play app-signing key's SHA-1. Release builds get it as `SUN_TRACKER_MAPS_API_KEY` or the Gradle property.

Without a key the app builds and runs without a map. Google's logo must stay visible; the map's bottom padding keeps it above the card.

## Privacy and network

No account, ads or analytics. Network use is limited to Google Maps and the platform geocoder for address search. Location and camera are optional. See [the privacy policy](../../docs/sun-tracker-privacy.md).

## Translations

English strings live in `ui/src/commonMain/composeResources/values/strings_*.xml` with comments for translators; each language has the same files in `values-<locale>/`. These are Compose Multiplatform resources: write apostrophes plainly (no backslash before them) and use only numbered placeholders such as `%1$s`. Compose picks a folder by the exact language code the device reports, so the build adds copies of `values-in` as `values-id` and of `values-zh-rTW` as `values-b+zh+Hant`; edit only the originals. Only the app name stays in Android resources (`androidApp/src/main/res/values*/strings_app.xml`), for the launcher and the per-app language list. After changing strings, update every language and run `python3 tools/check_android_translations.py apps/sun-tracker-mobile` from the repository root, which checks keys, placeholders, arrays and escaping. Store listings for each language are in `androidApp/src/main/play/listings/`.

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
./gradlew :shared:jvmTest :ui:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleDebug
./gradlew :ui:connectedAndroidDeviceTest   # Compose UI tests on a device or emulator, always in English
./gradlew :ui:iosSimulatorArm64Test :ui:linkDebugFrameworkIosSimulatorArm64   # macOS only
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
