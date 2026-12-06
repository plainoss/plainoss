# PlainOSS

> Free, simple, ad/bloat-free tools for Web & Mobile.

PlainOSS is a monorepo housing a collection of standalone, single-purpose utility tools. Each tool is built with a focus on simplicity, privacy, speed, and offline capability.

## Architecture Highlights

- **Multi-App Monorepo**: Each tool has independent web and native mobile projects, with platform releases built separately. Web apps deploy independently (e.g. `suntracker.plainoss.app`, `arruler.plainoss.app`).
- **Core Separation**: Web mathematical engines live in `packages/core` with pure TypeScript and hermetic unit tests. Native apps keep portable Kotlin logic and tests in their Kotlin Multiplatform `shared` modules. Equivalent engines follow the same behavior and reference cases across both languages.
- **Modern Web Standards**: Built using Google Chrome's `modern-web-guidance` and Web Baseline standards (native dialogs, popovers, container queries, CSS `:has()`, view transitions).
- **Modern Mobile**: Native apps use Kotlin Multiplatform in `apps/<tool>-mobile`, starting with Android, Jetpack Compose Material 3, and native platform APIs. iOS targets and platform adapters are added when needed. [AR Ruler Mobile](apps/ar-ruler-mobile/README.md) is the first implementation, with native camera and ARCore integration; [Sun Tracker Mobile](apps/sun-tracker-mobile/README.md) adds maps, sensor-based AR and a NOAA sun engine; [Speedometer Mobile](apps/speedometer-mobile/README.md) adds a filtered GPS speed engine, a floating overlay over other apps and a location foreground service, with no network permission. [Plain Tuner Mobile](apps/guitar-tuner-mobile/README.md) shares its whole UI through Compose Multiplatform, with a pure Kotlin pitch engine.

- **Agent-Driven**: Structured for seamless collaboration with AI coding agents with sub-2s verification loops and strict typing.

## Repository Layout

```
plainoss/
├── apps/               # Independent standalone Web & Mobile applications
│   ├── web-<tool>/     # Vite + React web app
│   └── <tool>-mobile/  # Kotlin Multiplatform Gradle project
│       ├── androidApp/ # Native Android UI and platform APIs
│       └── shared/src/ # Portable Kotlin commonMain and commonTest
├── packages/           # Shared packages
│   ├── core/           # 100% pure math/logic engines (Vitest)
│   └── tsconfig/       # Shared TypeScript configuration
├── tools/              # Scaffolding & CI tooling
└── .agents/            # Agent blueprints & system standards
```

## Quick Start

### Prerequisites

- Node.js >= 20.0.0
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

# Scaffold a new tool (Core engine + Web app + Mobile app)
pnpm run scaffold-tool <tool-name>
```

## Adding a New Tool

See [.agents/TOOL_BLUEPRINT.md](.agents/TOOL_BLUEPRINT.md) for the exact step-by-step process.

The scaffolder creates a TypeScript core, web app, and Kotlin Multiplatform project in `apps/<tool>-mobile`. Each native Gradle project builds independently of pnpm/Turbo. Open its directory in Android Studio, or run its checked-in Gradle wrapper to test `shared` and build `androidApp`. The root `android:*` commands are shortcuts for AR Ruler and `sun-tracker:*` and `speedometer:*` for Sun Tracker and Speedometer (`tsx tools/android.ts <action> --app <name>` selects any app); see its [README](apps/ar-ruler-mobile/README.md) for setup and device testing.

## Android releases

AR Ruler uses the permanent Play application ID `app.plainoss.arruler`. Pull requests verify release bundles with disposable signing keys. The trusted **AR Ruler Internal Release** workflow builds signed bundles on Android changes merged to `main`; Play uploads use GitHub OIDC and remain paused until Console bootstrap is complete. See [Android release setup and recovery](docs/android-releases.md). Production automation is deferred until Play installation, upgrade and physical-device validation succeed.

## iOS releases

Sun Tracker, AR Ruler, Guitar Tuner and Speedometer build signed App Store packages on `main` with `xcodebuild` and the App Store Connect API, upload them to TestFlight, and submit an already-tested build for review from a manual workflow. Every switch starts off. See [iOS releases](docs/ios-releases.md) for the pipeline and the one-time App Store Connect setup.

## License

[MIT](LICENSE)
