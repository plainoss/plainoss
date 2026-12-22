# AR Ruler — Dual-Native Specification & Parity Contract

This document defines the authoritative behavior, math, state machine, AR session semantics, persistence format, UI layout rules, and explicit platform asymmetries shared by the pure-Android (Kotlin / Jetpack Compose M3) and pure-iOS (Swift 6 / SwiftUI) implementations of **AR Ruler** (`app.plainoss.arruler`).

## 1. Core Domain Model (`:androidApp` & `ArRulerCore`)

All core math uses IEEE 754 `Double` (64-bit floating-point) in meters, square meters, or degrees (unless `AngleUnit.RADIANS` is explicitly requested).

### 1.1 3D Geometry

- **`Point3D(x, y, z)`**: world coordinates in meters. `isFinite` is true iff all three components are finite (`!isNaN && !isInfinite`). `ZERO = (0, 0, 0)`.
- **`distance3D(a, b)`**: Euclidean distance using `hypot(hypot(b.x - a.x, b.y - a.y), b.z - a.z)`. Requires finite endpoints.
- **`pathLength3D(points)`**: Kahan-compensated sum of consecutive segment distances `points[i-1] -> points[i]`. Returns `0.0` for fewer than 2 points.
- **`perimeter3D(points)`**: `0.0` for fewer than 2 points; otherwise `pathLength3D(points) + distance3D(points.last, points.first)`.
- **`polygonArea3D(points)`**: vector area of an ordered planar polygon in square meters. Returns `0.0` for fewer than 3 points. Translates vertices relative to `points.first` before cross products and accumulates X/Y/Z via Kahan `CompensatedSum`, then returns `hypot(hypot(x, y), z) / 2.0`. Handles concave polygons and arbitrary 3D orientations.
- **`angleBetween3D(a, b, c, unit)`**: angle `A–B–C` with vertex `B`. Returns `0.0` if `|A-B| == 0` or `|C-B| == 0`. Normalizes both vectors before dot/cross products to prevent overflow; computes `atan2(|u × v|, clamp(u · v, -1, 1))`. Converts to degrees (`* 180 / π`) when `unit == DEGREES`.
- **`vectorAdd`, `vectorSubtract`, `dotProduct3D`, `crossProduct3D`, `vectorMagnitude3D`, `vectorNormalize3D`** (returns `ZERO` if magnitude is 0).
- **`midpoint3D(a, b)`**: `(a.x/2 + b.x/2, a.y/2 + b.y/2, a.z/2 + b.z/2)`.
- **`centroid3D(points)`**: `ZERO` when empty; Kahan-compensated mean otherwise.
- **`boundingBox3D(points)`**: `min`, `max`, and `dimensions = max - min`; all `ZERO` when empty.
- **`snapToGrid(point, spacingMeters = 0.5)`**: rounds each coordinate to nearest multiple of `spacingMeters`. Requires finite point and finite positive spacing.

### 1.2 Units & Formatting

- **`DistanceUnit`**:
  - `METERS` (`"m"`, `1.0`)
  - `CENTIMETERS` (`"cm"`, `0.01`)
  - `MILLIMETERS` (`"mm"`, `0.001`)
  - `INCHES` (`"in"`, `0.0254`)
  - `FEET` (`"ft"`, `0.3048`)
  - `YARDS` (`"yd"`, `0.9144`)
- **`AngleUnit`**:
  - `DEGREES` (`"°"`)
  - `RADIANS` (`"rad"`)
- **Conversions**:
  - `convertDistance(value, from, to) = value * from.metersPerUnit / to.metersPerUnit`
  - `convertAreaFromMeters(m2, to) = m2 / (to.metersPerUnit * to.metersPerUnit)`
  - `convertArea(value, from, to) = convertAreaFromMeters(value * from.metersPerUnit * from.metersPerUnit, to)`
  - `convertAngle(value, from, to)`: identity if equal; `value * π / 180` or `value * 180 / π`.
- **Locale-independent formatting** (`decimalString` suppresses trailing zeroes and trailing `.`, uses half-up rounding via `floor(abs(value) * 10^decimals + 0.5)`, returns `"—"` for non-finite values, `"0"` when rounded magnitude is 0, no negative zero `"-0"`):
  - `formatDistance(meters, unit, decimals = 2) = "<val> <symbol>"`
  - `formatArea(squareMeters, unit, decimals = 2) = "<val> <symbol>²"`
  - `formatAngle(degrees, unit = DEGREES, decimals = 1)`: input is always degrees; radians use `decimals + 1` places with `" rad"` suffix, degrees use `decimals` places with `"°"` suffix.

### 1.3 Measurement Modes & State Machine

- **`MeasurementMode`**:
  - `DISTANCE`: `minimumPoints = 2`, `maximumPoints = null` (paired segments: `(0,1), (2,3), ...`)
  - `PATH`: `minimumPoints = 2`, `maximumPoints = null` (open polyline: `(0,1), (1,2), ...`)
  - `AREA`: `minimumPoints = 3`, `maximumPoints = null` (closed only when `areaClosed == true`)
  - `ANGLE`: `minimumPoints = 3`, `maximumPoints = 3` (vertex is index 1)
- **`MeasurementSnapshot(mode, points, areaClosed)`**:
  - `isReady`: `points.size >= mode.minimumPoints && all finite`
  - `isComplete`:
    - `DISTANCE`: `points.size >= 2 && points.size % 2 == 0`
    - `AREA`: `areaClosed`
    - `ANGLE`: `points.size >= 3`
    - `PATH`: `false`
  - `canCloseArea`: `mode == AREA && isReady && !areaClosed`
  - `canSave`: `isReady && (mode != AREA || areaClosed) && (mode != DISTANCE || points.size % 2 == 0)`
  - `value`:
    - `0.0` if `!isReady`
    - `DISTANCE`: latest pair's length (`segments.last.length`)
    - `PATH`: `pathLength3D(points)`
    - `AREA`: `polygonArea3D(points)`
    - `ANGLE`: `angleBetween3D(points[0], points[1], points[2])` (in degrees)
  - `withMode(next)`: resets snapshot if `next != mode`, else returns `self`.
  - `addPoint(point, snapToGrid)`: ignores non-finite points; if `isComplete && mode != DISTANCE`, starts a fresh measurement with `[nextPoint]` and `areaClosed = false`; otherwise appends `nextPoint` with `areaClosed = false`.
  - `closeArea()`: sets `areaClosed = true` iff `canCloseArea`.
  - `movePoint(index, point, snapToGrid)`: ignores out-of-range index or non-finite point; replaces corner in place preserving order and `areaClosed`.
  - `undo()`: if `mode == AREA && areaClosed`, reopens (`areaClosed = false`); otherwise drops the last point.
  - `clear()`: empties points and sets `areaClosed = false`.
- **`measuredSegments(mode, points)`**: returns empty for `AREA` and `ANGLE`; step `2` for `DISTANCE`, step `1` for `PATH`.
- **`MeasurementRecord.formatted`**: for `DISTANCE` with > 1 segments, joins `"<n>: <formatted>"` with `" · "`; otherwise formats `value` for the mode/units.
- **`MeasurementPresets`** (developer/practice tools only): `room` (4×3 m area), `desk` (1.6×0.8 m area), `triangle` (3–4–5 m area), `sloped` (45° angle).

### 1.4 Homogeneous Projection & Clipping

- **`clipSpacePoint(point, matrix)`**: applies column-major 4×4 matrix (`count == 16`, all finite). Retains points outside frustum (including behind camera `w <= 0`) for segment/polygon clipping.
- **`projectToViewport(clipPoint, width, height)`**: strict visibility test (`w > 0`, `x, y, z ∈ [-w, w]`). Origin at top-left pixel `(0, 0)`.
- **`clipSegmentToViewport(a, b, width, height)`**: Liang–Barsky-style clipping against all 6 homogeneous planes (`w ± x, w ± y, w ± z >= 0`) after positive scaling by max absolute coordinate component (prevents overflow).
- **`clipPolygonToViewport(points, width, height)`**: Sutherland–Hodgman clipping against all 6 homogeneous planes before perspective divide; rejects whole polygon if fewer than 3 vertices remain or any input is non-finite.
- **`projectMeasurement(...)`**:
  - Supports live `preview` (either replacing `selectedPointIndex` or appending `target` when not complete).
  - First clips against the camera frustum (`width × height`), then against the unobscured `viewingArea` (`ViewportRect`).
  - `isOutsideView = edges.isNotEmpty && segments.isEmpty && fill.isEmpty`.
  - `isEdgeOn` (in `DISTANCE` mode only) = any edge has both projected endpoints visible with pixel length `<= minimumLengthPixels`.
  - Null anchors keep their original indices and never bridge across missing geometry.

## 2. AR Session Lifecycle & Limits

- Maximum placed anchors per measurement: **128**.
- Frame UI publish throttling: **50 ms** (`FRAME_INTERVAL_MS = 50`).
- Fresh anchor grace period: **1.0 s** (anchor counts as tracked before ARKit/ARCore lists it in the next frame).
- Transient placement error banner duration: **2.0 s**.
- Camera capture timeout on Save: **3.0 s**.
- Raycast priority: detected plane geometry first (`existingPlaneGeometry`), then estimated surface (`estimatedPlane`).
- Mode switch clears current AR points and resets `areaClosed`.
- Moving a selected point replaces the underlying anchor only after the new anchor creation succeeds (failure never erases existing measurement).

## 3. Persistence & Privacy

- **100% on-device**, no network calls, no ads, no analytics.
- **Preferences keys** (shared naming across Android `SharedPreferences` and iOS `UserDefaults`):
  - `unit` (`DistanceUnit` name, default `METERS`)
  - `angle_unit` (`AngleUnit` name, default `DEGREES`)
  - `history_limit` (`Int`, valid values `[20, 50, 100, 200]`, default `20`)
  - `permission_asked` (`Bool`, default `false`)
- **History & Photos**:
  - Stored in app-private no-backup directory (`filesDir` excluded from backup on Android; `Application Support` with `isExcludedFromBackup = true` on iOS).
  - `history.json` stores array of records (`id`, `timestamp`, `mode`, `value`, `unit`, `angleUnit`, `label`, `hasPhoto`, `points: [[x,y,z], ...]`).
  - Photo JPEGs stored as `<id>.jpg`; save is atomic/transactional (photo removed on history write failure).
  - Unreferenced orphan JPEGs are cleaned up on startup and after every history save/delete.
  - ID validation regex: `^[A-Za-z0-9-]+$`.
  - Records capped at `MAX_RECORDS = 200`; legacy history exceeding `DEFAULT_RECORDS = 20` without a saved limit triggers `needsHistoryLimitChoice`.

## 4. UI & Interaction

- **Palette**: Ink `#101512`, Panel `#1A231E`, Lime `#D3F88B`, Muted `#B2BDB5`, OnSurface `#F4F7F1`.
- **Top header**: `RulerMark`, app name, `PLAINOSS` wordmark, History button, Settings button.
- **Status row**: surface/tracking status chip with colored indicator dot + Unit picker pill (`m ▾`, or `° ▾` / `rad ▾` in Angle mode).
- **Center**: Live AR camera + `MeasurementOverlay` (or `PracticeCanvasView` in dev/fallback mode, showing a target reticle circle and `"1–2: "` segment prefix) + reticle (only when camera granted, no error, and not in practice mode) or Camera Permission / Unavailable card.
- **Bottom controls**: `MetricCard` (always-visible `ModeSelector` for Distance/Path/Area/Angle, collapsible details strictly for metadata, segment lengths, and Move point chips, Close area / Save button, guidance/notice banner where `instructionText()` only overrides guidance with `frame.statusKey` when `!tracking || !anchorsTracking`, copy button with Lime emphasis) + `CaptureRow` (Undo — visibly labeled `"Reopen"` when area is closed — primary Place/Move `+` button, Clear with non-modal `"Cleared · Undo"` toast/snackbar that restores cleared points).
- **Keep screen on**: Screen stays awake while the AR ruler view is active (`FLAG_KEEP_SCREEN_ON` on Android; `UIApplication.shared.isIdleTimerDisabled = true` on iOS, restored to `false` on disappear and inactive/background).
- **Dynamic viewing area**: `viewingArea` is measured from the actual camera clear bounds between the top status row and bottom controls (converted into frame pixel coordinates), with a safe fallback before first layout.
- **Responsive layout**: Side-by-side `MetricCard` + `CaptureRow` (`maxWidth 310pt/dp`) in landscape (including iPad landscape split); stacked centered column (`maxWidth 600pt/dp`) in portrait (including iPad portrait).
- **Blocking save progress**: While saving a measurement and annotated photo, a non-dismissible modal progress overlay/dialog (`measure_saving` spinner + label) blocks interaction and prevents concurrent history mutations.
- **Destructive & error alerts with body copy**: Clear history (`history_clear_title` + plural `history_clear_body`), limit-shrink confirmation (`settings_limit_confirm_title` + plural `settings_limit_confirm_body`), and share photo error (`share_photo_error_title` + `share_photo_error_body`).
- **Sheets**: Sheet toolbar dismissal buttons use `"Done"` (not `"OK"`).
  - **History (`HistorySheet`)**: title `"Saved measurements"`, count/limit subtitle (`history_subtitle` / `history_subtitle_no_limit`), `Share all` / `Copy all` / `Clear` action bar pinned above the list, async photo loading with spinner, uncropped `.scaledToFit()` thumbnails (`maxHeight: 220`), `history_no_photo` / `history_photo_unavailable` fallbacks, rename dialog (live 80-char cap, confirm `"Save"` disabled when blank/whitespace), fullscreen photo viewer (`HistoryPhotoModalView`: Lime-tinted `history_photo_subtitle`, fallback copy, Share kept enabled and presenting an error alert if unavailable, close button `history_close_photo`), 1 primary share action (`Share photo` when photo exists, else `Share text`) + `Copy`, and a `⋯` overflow menu containing `Rename`, `Share text` (when photo exists), and `Delete` (with Trash icon), clear all with confirmation.
  - **Units (`UnitsSheet`)**: picker sheet for `DistanceUnit` and `AngleUnit` (showing Angle units first when in Angle mode) with `unit_sheet_subtitle` and leading radio indicators.
  - **Settings**: title `"Settings"`, privacy policy, developer practice canvas toggle (`dev_debug_only`, debug builds only) & grid snap, history limit selector with shrink confirmation (`"Delete older measurements"`), angle units, developer samples (`dev_samples_body`, debug builds only), guidance text.
- **Localization**: Canonical `apps/ar-ruler-mobile/i18n/*.json` across 21 locales compiled deterministically via `tools/i18n/generate_strings.py`.

## 5. Explicit Platform Asymmetries

| Area                    | Android                                                                    | iOS                                                                                                                                                    |
| ----------------------- | -------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| AR Backend              | ARCore (`ArController`, Google Play Services for AR notice & privacy link) | ARKit (`ARSCNView`, `ARWorldTrackingConfiguration`, horizontal & vertical plane detection, LiDAR `.sceneDepth` / `.smoothedSceneDepth` when supported) |
| Unsupported / Simulator | Reports `ar_error_unsupported` with ARCore copy                            | Reports `ar_error_unsupported_arkit` on Simulator / non-ARKit devices; offers clean Practice Canvas fallback in debug/developer builds                 |
| Liquid Glass            | Material 3 (`darkColorScheme`)                                             | SwiftUI `iOS 17+` with `#available(iOS 26, *)` Liquid Glass via `packages/ios-foundation`                                                              |
| Navigation & Sheets     | `ModalBottomSheet` with custom `SheetTitle`, `AlertDialog` confirmations   | `NavigationStack` sheets with `.presentationDetents`, `Form` in Settings, segmented `Picker` for angle units, `.confirmationDialog` for Clear history  |
| Controls & Icons        | Material 3 icon buttons, circular/rounded `+`, custom vector glyphs        | Wide capsule `+` primary capture button, SF Symbols, top capsule toast banner                                                                          |
| Sharing                 | Android sharesheet + `FileProvider`                                        | `UIActivityViewController` (with iPad popover share anchor) + `UIPasteboard`                                                                           |
| Localizations           | Generated `values*/strings_*.xml`                                          | Generated `Localizable.xcstrings` & `InfoPlist.xcstrings`                                                                                              |
