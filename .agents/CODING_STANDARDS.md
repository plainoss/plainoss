# PlainOSS Coding Standards

## 1. Zero Bloat Philosophy

- **No Unnecessary Dependencies**: Prefer a small implementation using standard TypeScript, CSS, DOM, Kotlin, or platform APIs over an additional runtime dependency.
- **No Telemetry / Ads / Trackers**: PlainOSS tools are strictly private and local-first.
- **Hermetic & Offline-First**: All tools should function without an internet connection whenever possible.

## 2. TypeScript & Code Quality

- Strict mode enabled everywhere (`noImplicitAny`, `strictNullChecks`, `noUnusedLocals`).
- Pure functions must be deterministic and side-effect free in `packages/core`.
- File naming: kebab-case for files (`solar-position.ts`), PascalCase for React components (`CameraOverlay.tsx`).

## 3. Web Development Guidelines

- Mandatory execution of `modern-web-guidance` before writing custom UI components or complex CSS layouts.
- Use semantic HTML5 elements (`<main>`, `<header>`, `<dialog>`, `<section>`, `<article>`).
- Always support dark and light color schemes via CSS custom properties and `prefers-color-scheme`.
- Optimize Core Web Vitals: ensure LCP < 1.2s, INP < 100ms, and CLS = 0.

## 4. Native Mobile (Kotlin Multiplatform) Guidelines

- Create native projects in `apps/<tool>-mobile`, with portable MVI stores (`BaseStore`) and logic in `shared/src/commonMain` and common Kotlin tests in `shared/src/commonTest`. Common code must not import Android or Apple APIs.
- Implement Android UI in Jetpack Compose Material 3 (`androidApp`) with Roborazzi + Robolectric snapshot tests (`sdk=35`, `graphicsMode=NATIVE` via `plainoss.android.roborazzi`). Keep permissions, camera/sensors, session lifecycle, rendering, and persistence in platform modules.
- Implement iOS UI natively in SwiftUI (`iosApp`) targeting iOS 17+ with iOS 26 Liquid Glass chrome (`packages/ios-foundation` `PlainOssUI` `StoreObserver`, `GlassChrome`, `DeviceModifiers`) and `SnapshotHarness` XCTests (`PlainOssSnapshotTesting`). Export the static Kotlin framework via `plainoss.kmp.apple.framework` (SKIE).
- Author all user-facing copy in canonical `apps/<tool>-mobile/i18n/*.json` and generate Android XML + Apple `.xcstrings` via `tools/i18n/generate_strings.py`. Never use `UIScreen.mainScreen` (use `UIWindowScene.screen`) or `SilentKeepAlive` audio hacks.
- Use Material 3 / Apple Human Interface Guidelines components, accessible labels, system insets, Reduce Transparency / Dynamic Type / RTL support, and responsive layouts. Start platform features directly when permissions allow; provide actionable recovery states when unavailable.
- Each native Gradle project builds independently of pnpm/Turbo. Run `bash tools/verify-prod-ready.sh <tool>` for end-to-end verification before release.
- Verify hardware-dependent behavior on a suitable physical device. For AR Ruler, this includes tracking, camera lifecycle, and measurement accuracy on an ARCore-supported device.

## 5. Web and Native Behavior Parity

- Web engines remain TypeScript in `packages/core`; native equivalents are Kotlin in each mobile project's `shared` module.
- Keep calculations, units, state transitions, and edge cases consistent across implementations. Use matching reference cases in Vitest and common Kotlin tests.
- Keep platform presentation and hardware adapters native while preserving the tool's functional behavior.
