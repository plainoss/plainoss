# PlainOSS Dual-Native Specifications & Parity Contracts

Each mobile app has a single behavioral and parity specification under `specs/<app>/` that drives both the pure-Android (Kotlin / Jetpack Compose M3) and pure-iOS (Swift 6 / SwiftUI) implementations.

## Directory Layout

```text
specs/<app>/
├── SPEC.md          # Authoritative behavior, state machine, UI rules, and explicit platform exceptions
├── vectors/*.json   # Deterministic cross-platform golden test vectors (JUnit + Swift Testing [+ Vitest])
└── assets/*         # Shared immutable binary assets (e.g. stringnet-weights.bin, tzmap.bin, yamnet.tflite)
```

## Parity Rules

1. **Single Spec, Dual Native:** Android and iOS implement the exact same domain behavior, state transitions, and edge-case semantics defined in `specs/<app>/SPEC.md`. Any intentional platform asymmetry (e.g. Android-only floating overlays or iOS-only hardware restrictions) must be declared explicitly in `SPEC.md`.
2. **Golden Test Vectors:** Every deterministic core module (math, DSP, astronomy, GPS filtering, codecs, crypto, state engines) is tested against the exact same JSON/binary fixtures under `specs/<app>/vectors/` in both:
   - Android (`./gradlew :androidApp:testDebugUnitTest`)
   - iOS (`swift test` inside `apps/<app>-mobile/iosApp/Core` and/or `xcodebuild test`)
   - Exact equality is required for codecs, enums, notes, crypto, and state transitions; explicit tolerances (`eps`, e.g. `1e-4f`) are documented for floating-point DSP/trig math.
3. **Single-Source Localizations:** For migrated apps, all 21/22 locale strings live in `apps/<app>-mobile/i18n/*.json` and are compiled deterministically via `tools/i18n/generate_strings.py` into:
   - Android `apps/<app>-mobile/androidApp/src/main/res/values*/strings.xml`
   - iOS `Localizable.xcstrings` and `InfoPlist.xcstrings`
     Never edit generated `strings.xml` or `.xcstrings` files by hand; CI enforces `--check` drift parity via `tools/check_android_translations.py`.
4. **Zero-Bloat Target State:**
   - **Android:** Pure Android Kotlin + Jetpack Compose M3 in `:androidApp` (no KMP/CMP runtime or `composeResources` `.cvr` asset bloat).
   - **iOS:** Pure Swift 6 + SwiftUI (`iOS 17+`, `#available(iOS 26, *)` Liquid Glass via `packages/ios-foundation`) with zero Gradle, zero JDK, zero Kotlin/Native, and zero Skia/Skiko.
