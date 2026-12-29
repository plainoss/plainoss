# PlainOSS — Agent Guidelines

## Dual-Native Architecture

Each mobile app under `apps/<app>-mobile/` ships two pure native clients driven by `specs/<app>/SPEC.md`:

- **Android (`androidApp`)**: Kotlin + Jetpack Compose Material 3
- **iOS (`iosApp`)**: Swift 6 + SwiftUI (iOS 17+, Liquid Glass on iOS 26+ via `PlainOssUI`)

Keep both platforms functionally and visually faithful to the spec. Never leave silent behavior or route divergences between them.

## Mandatory 1:1 Flow & Screen Parity Check

Before marking any mobile feature, port, or parity fix done:

1. **Trace every route from cold launch** — start from a fresh install (zero permissions, zero paired/saved state) and walk step by step on **both** platforms. Never rely solely on high-level spec prose or static snapshot tests.
2. **Verify exact default routes & screen separation** — onboarding, pairing, and permission gates vs. active screens; full-screen takeovers vs. inline cards; default modes (e.g., QR scanner vs. manual code entry).
3. **Verify dismiss & destructive semantics** — swipe-dismiss on unsaved summaries must never silently discard user data (`interactiveDismissDisabled` / save-on-dismiss or confirm); destructive alerts and confirmation dialogs must include clear body copy.
4. **Verify permission timing & recovery UX** — do not prompt unrelated permissions (e.g., notifications) before pairing/onboarding completes; show both Retry and Open Settings when denied; keep system services disabled (e.g., GPS off) distinct from permission denied.
5. **Verify key visual & accessibility parity** — `44pt` minimum touch targets on iOS, VoiceOver live announcements matching Android `liveRegion`, uncropped thumbnails where specified, wrapping rows (`FlowHStack`) for localized button labels, and view-driven dynamic status bar polarity.
6. **Compare real screenshots side-by-side** whenever possible — capture first-run and critical flows on connected devices or simulators.

## Intentional Platform Asymmetries

Every deliberate divergence between Android and iOS (OS APIs, navigation idioms, iPad layouts, unsupported features) must be documented explicitly in `specs/<app>/SPEC.md`.

## Generated Files & Tooling

- **Localization**: Never hand-edit generated `strings*.xml` or `Localizable.xcstrings` files. Edit `apps/<app>-mobile/i18n/*.json` and run:
  ```bash
  python3 tools/i18n/generate_strings.py --app <app>
  ```
- **iOS project generation**: Whenever `.swift` files are added, moved, or deleted, run:
  ```bash
  cd apps/<app>-mobile/iosApp && xcodegen generate
  ```
  Exception: `baby-monitor` sets `needsXcodegen: True` — `BabyMonitor.xcodeproj` is gitignored and generated in CI instead of committed.

## Verification Checklist

For any modified app, run:

1. `python3 tools/i18n/generate_strings.py --all --check`
2. Android unit tests: `cd apps/<app>-mobile && ./gradlew :androidApp:testDebugUnitTest`
3. Core unit tests: `cd apps/<app>-mobile/iosApp/Core && swift test`
4. iOS tests (including snapshots): `xcodebuild test` for the app scheme
5. iOS Release build: `xcodebuild build -configuration Release` for the app scheme
