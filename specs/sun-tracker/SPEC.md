# Sun Tracker (`sun-tracker-mobile`) — Dual-Native Specification

## 1. Identity & Packaging

- **App Name:** Sun Tracker
- **Android Application ID / Namespace:** `app.plainoss.suntracker` (`minSdk` from `plainoss.android.app`, `targetSdk = 36`, module `:androidApp`)
- **iOS Bundle ID / Scheme:** `app.plainoss.suntracker` / `SunTracker` (iOS 17.0+, Swift 6, `#available(iOS 26, *)` Liquid Glass via `PlainOssUI`)
- **Shared Binary Asset:** `specs/sun-tracker/assets/tzmap.bin` — offline `TZQ1` quadtree time-zone boundary map (~1 km resolution at borders, built from `timezone-boundary-builder`, ODbL © OpenStreetMap contributors).
- **Permissions & Privacy:**
  - Zero account, ads, or analytics. Network use is strictly limited to base map tiles (Google Maps on Android, Apple Maps on iOS) and the platform geocoder for address search.
  - Location and camera permissions are optional; the app opens immediately on the live Sky view with the Greenwich fallback location (`51.4769, -0.0005`, `Europe/London`) until the user grants location or picks a place.
  - iOS: `NSLocationWhenInUseUsageDescription`, `NSCameraUsageDescription`, `NSMotionUsageDescription`; `ITSAppUsesNonExemptEncryption = false`; `CADisableMinimumFrameDurationOnPhone = true`; `PrivacyInfo.xcprivacy` declares `CA92.1` (`UserDefaults`), `C617.1` (file timestamp), and `35F9.1` (system boot time).

---

## 2. Astronomy & Time Engine

### `SolarCalculator` (NOAA / Meeus)

- Input: `epochMillis: Int64`, `latitude: Double`, `longitude: Double`.
- `julianDay = epochMillis / 86_400_000.0 + 2_440_587.5`
- `t = (julianDay - 2_451_545.0) / 36_525.0`
- Mean longitude, mean anomaly, eccentricity, equation of center, omega, apparent longitude, mean/true obliquity, declination, equation of time (minutes), true solar time, hour angle, zenith, azimuth (`norm360`), `geometricAltitude = 90 - zenith`, `altitude = geometricAltitude + refractionDegrees(geometricAltitude)`.
- Atmospheric refraction piecewise model (`> 85°`, `> 5°`, `> -0.575°`, else; clamped to `0` if `|arcSeconds| > 3600`).
- `isUp = geometricAltitude > -0.833`.
- Golden tolerance: `<= 1e-6°` for azimuth/altitude/declination, `<= 1e-6 min` for equation of time.

### `SunEvents` & `SunDay`

- 12 named `SunEvent` thresholds (on `geometricAltitude`):
  - Rising: `AstronomicalDawn (-18.0)`, `NauticalDawn (-12.0)`, `CivilDawn (-6.0)`, `BlueHourMorningEnd (-4.0)`, `Sunrise (-0.833)`, `GoldenHourMorningEnd (6.0)`.
  - Setting: `GoldenHourEveningStart (6.0)`, `Sunset (-0.833)`, `BlueHourEveningStart (-4.0)`, `CivilDusk (-6.0)`, `NauticalDusk (-12.0)`, `AstronomicalDusk (-18.0)`.
- Sample interval `STEP_MILLIS = 5 * 60_000` over `[dayStartMillis, dayEndMillis]` (inclusive of `dayEndMillis`, DST-aware 23h/24h/25h local calendar days).
- Rising crossings pick the **first** upward crossing (`a < 0 && b >= 0`); setting crossings pick the **last** downward crossing (`a >= 0 && b < 0`), bisected to `<= 500 ms`.
- Solar noon & solar midnight refined via ternary search to `<= 1000 ms`.
- `PolarCondition`: `MidnightSun` if all samples `> -0.833`, `PolarNight` if all samples `<= -0.833`, else `None`.
- `dayLengthMillis`: exact piecewise integration above `-0.833` using bisected crossings.
- Golden tolerance: `<= 2000 ms` on event times / day length, `<= 1e-4°` on noon/midnight altitudes.

### `SunPhase` & `PhaseTimeline`

- Thresholds on `geometricAltitude`: `Night (-∞)`, `AstronomicalTwilight (-18.0)`, `NauticalTwilight (-12.0)`, `BlueHour (-6.0)`, `GoldenHour (-4.0)`, `Daylight (6.0)`.
- `PhaseTimeline.spans` samples every `2` minutes and bisects phase transitions to `<= 1000 ms`.

### `Shadow` & `ShadowSweep`

- `MIN_ALTITUDE = 0.5°` (apparent `altitude`). Below `0.5°` → `null`.
- `length = poleHeight / tan(altitude * π / 180)`, `azimuth = norm360(sun.azimuth + 180)`.
- `ShadowSweep.sample`: every `60` minutes from `dayStartMillis` to `dayEndMillis`, capping `length <= poleHeight * 12`.

### `SunCalendar` & `Seasons`

- Local day bounds `[local midnight, next local midnight]` in the place's IANA time zone (fallback `UTC`).
- `withDate` preserves local wall-clock time when switching dates.
- `Seasons.forYear(year)`: March/September equinoxes (zero crossings of declination, bisected to `<= 1 s`), June/December solstices (declination extrema, ternary search to `<= 60 s`).

### `Units` & `Format`

- `LengthUnit`: `Meters (1.0, "m")`, `Feet (0.3048, "ft")`.
- `Format`: 16-point compass (`round(norm360(az) / 22.5) % 16`), duration (`"8 h 49 min"`), signed delta (`"+2 min 3 s"` / `"−1 min 58 s"` with Unicode minus `U+2212`), `fixed` (`0..6` decimals), `length` (`<10` → 2 dec, `<100` → 1 dec, else 0 dec), `coordinates` (4 decimals + localized N/S/E/W).

---

## 3. Geography, Offline Time Zones & Geomagnetism

- `GeoPoint(latitude: -90..90, longitude: -180..180)`: haversine `distanceTo` (`R = 6_371_008.8 m`), spherical `destination(bearing, meters)`, `parse("48.137, 11.575")` (accepts comma/semicolon/whitespace).
- `TimeZoneMap`: binary `TZQ1` quadtree reader with varint-encoded subtrees (NW, NE, SW, SE order; `0 = split`, `1 = ocean/null`, `>= 2 = zoneIds[value - 2]`). Open ocean falls back to nautical `Etc/GMT` / `Etc/GMT-n` / `Etc/GMT+n` (`round(lon / 15).coerceIn(-12, 12)`).
- `TimeZoneResolver`: offline city-table fallback when `tzmap.bin` lacks a zone or the OS TZDB rejects a newer IANA ID; prefers single-clock country match or nearest country's primary zone if same Jan/Jul clock.
- `GeomagneticDeclination`: World Magnetic Model 2025 (`WMM2025`, degree 12, epoch `2025.0`, decimal year clamped to `2025.0..2030.0`), east-positive degrees.

---

## 4. Sky, Map, Charts & AR Math

- `SkyPalette`: 9 altitude keyframes (`-90, -18, -12, -6, -4, 0, 6, 15, 90`) linearly interpolating zenith, horizon, glow ARGB and `starAlpha`; `isDark = altitude < 2.0`.
- `SkyFrame` & `SunTrack`: 10-minute track samples, faces equator (`180°` north, `0°` south), field `240°..330°` with `8°` margin, `altitudeScale = (maxAltitude * 1.35).coerceIn(40, 90)`, horizon crossing interpolation, wrap-around splitting, `nearestArcTime`.
- `MapGeometry`: `polar`, Liang–Barsky `clip`, `zoomForLength` (`3..22`), `ringRadius`, `spacedIndices`, `windIndex (0..7)`, `sideElevation`.
- `DayOverlay`: `PATH_MIN_ALTITUDE = -6°`, 5-minute runs, hourly `ShadowSweep`, `fitLength` (`min 15 m`).
- `PoleHeight`: `0.1..500.0 m`, logarithmic slider (`0..1`), magnitude-aware `tidy` steps (`0.05, 0.1, 1, 5`), presets (`1 m, 1.8 m (Person), 3 m, 10 m` / `3 ft, 6 ft (Person), 10 ft, 30 ft`), decimal comma support.
- `DayClock`, `YearBands`, `EventRows`: wall-clock minutes (`0..1440`) for DST-honest plotting, 4 twilight/daylight levels over night background, 13-row event list (6 morning + Solar noon + 6 evening, only first missing event shows missing explanation).
- `AR Math`:
  - `SkyProjection`: pinhole projection `(width, height, verticalFovDegrees)` + off-screen `directionAngle`.
  - `PoseMath`: 3×3 ENU rotation matrix + display quarter-turn remap + true-north declination rotation + `heading`/`pitch`.
  - `PoseSmoother`: adaptive quaternion slerp (`minFraction = 0.12`, `fastAngleDegrees = 15°`).
  - `CameraFov`: crop + sensor rotation + `FILL_CENTER` aspect crop (`FALLBACK_PORTRAIT_DEGREES = 60°`).
  - `Horizon.line`, `SunPath` (5-minute samples + hourly marks + sunrise/sunset), `SunGuidance` (`edgeArrow`, `turnFor`, `describe` 4×3 phrase matrix), `HeadingAlignment` (`MIN_SUN_ALTITUDE = 1.0°`).

---

## 5. State Machine & Persistence

- `Place.key = "${Int64(lat * 1e4)},${Int64(lon * 1e4)}"`.
- `PlaceCodec`: tab-separated `name\tdetail\tlat\tlon\tzoneId` (sanitizing `\t\n\r` to space), newline-separated lists.
- `SunState`: `place`, `placeSource`, `epochMillis`, `followNow`, `poleHeightMeters` (default `2.0`, range `0.1..500.0`), `unit` (default `Meters`).
- `SunActions`:
  - `scrubTo`: sets `epochMillis`, `followNow = false`.
  - `tick`: updates `epochMillis` only when `followNow == true` (15 s timer + foreground resume).
  - `backToNow`: sets `epochMillis = now`, `followNow = true`.
  - `selectDate`: preserves local wall-clock time in place's zone, `followNow = false`.
  - `selectPlace`: if `followNow`, keeps `now`; else preserves local wall-clock date & time at the new place's zone. Non-device selection cancels in-flight GPS locate.
- Persistence: last place, up to 8 recents (MRU deduplicated by `key`), favorites (toggled by `key`), pole height & unit (debounced 400 ms), `MapStyle` (`Default`, `Streets`, `Dark`, `Satellite`).

---

## 6. UI Contract & Explicit Platform Asymmetries

### Shared UI Contract

- 3 top-level tabs (`Sky`, `Map`, `AR`) sharing one `SunState` (time, date, place, pole height, unit) and one `LocationSearchSheet`.
- **Sky:** Full-bleed altitude-driven gradient sky, deterministic 120-star field (twinkle disabled when Reduce Motion is on), 3-layer silhouette hills with night window lights, interactive sun arc (tap glides time unless Reduce Motion), location chip + favorite star, Greenwich fallback card, hero time/phase/altitude/azimuth/shadow, scrollable dark details sheet (sunrise/sunset/day length + next-event countdown including multi-day polar search, day-length change, solar noon, golden/blue hour windows, Year Sun Graph + solstice/equinox chips, 13-row Sun Events list, About footer with `44pt` min link touch targets), scrolled portrait status-bar backing strip (`zenith` / `ink`), docked `TimeRibbon` + `DateBar` with expandable `YearStrip` & `NowChip`.
- **Map:** Base map + real-time sun compass ring, phase-colored day path, sunrise/sunset/sun/shadow rays, true-scale pole shadow + hourly sweep + tip trace, direct pin drag with grip handle + long-press & move-pin confirm bar, North-Up / Style / Recenter / My Location floating controls, collapsible bottom card with `TimeRibbon`, `DateBar`, and expandable `ShadowPanel` (`ElevationDiagram`, unit toggle, numeric input, log slider, presets).
- **AR:** Camera explanation screen → live camera (or painted-sky fallback with notice) + horizon & compass tape + sun path (solid above, dashed below) + hour ticks + sunrise/sunset + now-sun ring + sun disc + off-screen edge arrow & turn cue, top HUD pill + live direction text + compass/no-sensor hints, Sun Align crosshair & panel (`alignPanel` buttons wrap via `FlowHStack`), bottom Find Sun / Align + `TimeRibbon` + `DateBar`. Screen kept awake while AR tab is active.
- **RTL & Accessibility:** Full RTL support for Arabic & Urdu while keeping `TimeRibbon`, `YearStrip`, and prev/next date controls strictly LTR (earlier → later). Dynamic Type / font scaling supported; tabular numerals on all live readouts. Both platforms gate AR `sunDirectionLine` live announcements on `guiding == true` (matching Find Sun), announce `compassHint` and `alignPanel` instructions, and unify sun readouts with `Alt` / `Az` prefixes across Sky, Map, and AR. Minimum `44pt` touch targets on `CompassHint` close, AR action buttons, `LocationSearchSheet` row actions, and `AboutFooter` links.

### Explicit Platform Asymmetries

- **Android:** Pure Kotlin + Jetpack Compose Material 3 (`:androidApp`), landscape `NavigationRail`, Google Maps SDK (with `map_unavailable` fallback when Play Services / API key absent), Material 3 `Snackbar`, CameraX `PreviewView`, `SensorManager` rotation-vector sensor + `GeomagneticField` / WMM2025, `DataStore<Preferences>`, `LocationManager` + `Geocoder`, Sky landscape split at `width > height`.
- **iOS:** Pure Swift 6 + SwiftUI (`iOS 17+`, `#available(iOS 26, *)` Liquid Glass via `PlainOssUI`), `TabView` (bottom tab bar) in both portrait and landscape (no `NavigationRail`), native `Menu` for map style selection, `.sheet` + `.searchable` for `LocationSearchSheet`, graphical `DatePicker` sheet, 3 s capsule toast instead of `Snackbar`, single-prompt camera permission flow with `cameraInterrupted` session-interruption fallback, Apple `MapKit` (always available, no API key needed; `map_unavailable` is Android-only), `AVCaptureSession` back wide-angle camera + `activeFormat.videoFieldOfView`, `CMMotionManager` true-north (with magnetic-north + WMM2025 fallback) + `showsDeviceMovementDisplay`, `UserDefaults` persistence (`CA92.1`), `CLLocationManager` + `MKLocalSearch` / `CLGeocoder`, adaptive iPhone / iPad layouts with floating card width caps (`540 pt` map bottom card, `520 pt` pin confirm bar) and Sky landscape split threshold `width > height && width >= 560 pt` (avoiding splits on narrow multitasking windows).
- **Status Bar Polarity (both platforms):** View-driven dynamic icon polarity — Sky adapts to `palette.isDark` (and in portrait when the dark details card scrolls under the status bar), Map adapts to `Dark` / `Satellite` vs light base styles, and AR is always light icons on dark camera/sky.
