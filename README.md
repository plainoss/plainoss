# PlainOSS

> Free, simple, ad/bloat-free tools for Web & Mobile.

PlainOSS is a monorepo housing a collection of standalone, single-purpose utility tools. Each tool is built with a focus on simplicity, privacy, speed, and offline capability.

## Architecture Highlights

- **Multi-App Monorepo**: Each tool has independent web and native mobile projects, with platform releases built separately. Web apps deploy independently (e.g. `suntracker.plainoss.app`, `arruler.plainoss.app`).
- **Core Separation**: Web mathematical engines live in `packages/core` with pure TypeScript and hermetic unit tests. Native apps keep portable Kotlin logic and tests in their Kotlin Multiplatform `shared` modules. Equivalent engines follow the same behavior and reference cases across both languages.
- **Modern Web Standards**: Built using Google Chrome's `modern-web-guidance` and Web Baseline standards (native dialogs, popovers, container queries, CSS `:has()`, view transitions).
- **Modern Mobile (Agent-Native MVI)**: Native apps share portable Kotlin state, math, and protocol engines (`shared/`) via Kotlin Multiplatform, paired with platform-native UIs: **Jetpack Compose** (Material 3) in `androidApp/` with **Roborazzi** visual regression tests, and **SwiftUI** (iOS 26 Liquid Glass) in `iosApp/` with **Icon Composer** (`AppIcon.icon`) and **SwiftUI snapshot tests** (`PlainOssSnapshotTesting`). Translations live canonically in `i18n/` and generate both Android `strings.xml` and Apple `.xcstrings`. [AR Ruler Mobile](apps/ar-ruler-mobile/README.md) adds native camera and ARCore/ARKit integration; [Sun Tracker Mobile](apps/sun-tracker-mobile/README.md) adds maps, sensor-based AR and a NOAA sun engine; [Speedometer Mobile](apps/speedometer-mobile/README.md) adds a filtered GPS speed engine, a floating overlay over other apps and a location foreground service, with no network permission; [Plain Tuner Mobile](apps/guitar-tuner-mobile/README.md) adds a pure Kotlin pitch engine with microphone-only access; [Baby Monitor Mobile](apps/baby-monitor-mobile/README.md) pairs two phones over WebRTC using on-device cry detection and [Baby Monitor Signal](apps/baby-monitor-signal/README.md), a zero-knowledge Cloudflare Worker signalling relay.

- **Agent-Driven**: Structured for seamless collaboration with AI coding agents with sub-2s verification loops and strict typing.

## Repository Layout

```
plainoss/
├── apps/                       # Independent standalone Web, Worker & Mobile applications
│   ├── web-<tool>/             # Vite + React web app
│   ├── baby-monitor-signal/    # Cloudflare Worker signalling relay (TypeScript, Vitest)
│   └── <tool>-mobile/          # Agent-Native KMP project
│       ├── shared/src/         # Portable Kotlin MVI engine (commonMain / commonTest)
│       ├── androidApp/         # Native Android Jetpack Compose UI, Roborazzi snapshots & platform APIs
│       ├── iosApp/             # Native SwiftUI (iOS 26 Liquid Glass) host app, AppIcon.icon & snapshot tests
│       ├── i18n/               # Canonical localized strings (generates Android XML & iOS xcstrings)
│       └── tools/              # App-specific scripts & store artwork
├── packages/                   # Shared packages
│   ├── core/                   # 100% pure math/logic engines (Vitest)
│   ├── kmp-foundation/         # Shared Kotlin Multiplatform utilities
│   ├── ios-foundation/         # Shared SwiftUI design tokens (PlainOssUI) & snapshot harness (PlainOssSnapshotTesting)
│   └── tsconfig/               # Shared TypeScript configuration
├── tools/                      # Cross-repo scaffolding, release & CI tooling
└── .agents/                    # Agent blueprints & system standards
```

## Quick Start

### Prerequisites

- Node.js >= 22.23.4
- pnpm 10.34.9 (pinned in `package.json`)
- For Android development: JDK 17 or 21 and Android SDK Platform 37.

### Installation

```bash
pnpm install
```

### Common Commands

```bash
# Typecheck web apps and TypeScript packages
pnpm run typecheck

# Run TypeScript unit tests
pnpm run test

# Build web apps and TypeScript packages
pnpm run build

# Build AR Ruler's Android debug APK (JDK 17 or 21 + Android SDK 37)
pnpm run android:build

# Test AR Ruler's shared Kotlin core, lint Android, and build its debug APK
pnpm run android:check

# Install AR Ruler's Android app on a connected device
pnpm run android:install

# The same for Sun Tracker (also runs its app unit tests via Gradle)
pnpm run sun-tracker:check
pnpm run sun-tracker:install

# The same for Speedometer
pnpm run speedometer:check
pnpm run speedometer:install

# The same for Plain Tuner
pnpm run guitar-tuner:check
pnpm run guitar-tuner:install

# The same for Baby Monitor
pnpm run baby-monitor:check
pnpm run baby-monitor:install

# Scaffold a new tool (Core engine + Web app + Mobile app)
pnpm run scaffold-tool <tool-name>
```

## Adding a New Tool

See [.agents/TOOL_BLUEPRINT.md](.agents/TOOL_BLUEPRINT.md) for the exact step-by-step process.

The scaffolder creates a TypeScript core, web app, and Kotlin Multiplatform project in `apps/<tool>-mobile`. Each native Gradle project builds independently of pnpm/Turbo. Open its directory in Android Studio, or run its checked-in Gradle wrapper to test `shared` and build `androidApp`. The root `android:*` commands are shortcuts for AR Ruler and `sun-tracker:*`, `speedometer:*`, `guitar-tuner:*`, and `baby-monitor:*` select the other apps (`tsx tools/android.ts <action> --app <name>` selects any app); see [AR Ruler Mobile](apps/ar-ruler-mobile/README.md) for setup and device testing.

## Android releases

AR Ruler uses the permanent Play application ID `app.plainoss.arruler`. Pull requests verify release bundles with disposable signing keys. The trusted **AR Ruler Internal Release** workflow builds signed bundles on Android changes merged to `main`; Play uploads use GitHub OIDC and remain paused until Console bootstrap is complete. See [Android release setup and recovery](docs/android-releases.md). Production automation is deferred until Play installation, upgrade and physical-device validation succeed.

## iOS releases

Sun Tracker, AR Ruler, Guitar Tuner, Speedometer and Baby Monitor build signed App Store packages on `main` with `xcodebuild` and the App Store Connect API, upload them to TestFlight, and submit an already-tested build for review from a manual workflow. Every switch starts off. See [iOS releases](docs/ios-releases.md) for the pipeline and the one-time App Store Connect setup, and [Baby Monitor release runbook](docs/baby-monitor-release.md) for Baby Monitor's signalling Worker, APNs, and Live Activity details.

## License

[MIT](LICENSE)
