# PlainOSS Architecture & System Design

PlainOSS is a monorepo containing a collection of standalone, single-purpose, privacy-first, ad/bloat-free utility tools.

---

## Core Tenets

1. **Standalone Deployment**: Every tool is an independent application on both Web (e.g. `suntracker.plainoss.app`, `arruler.plainoss.app`) and Mobile (distinct bundle ID `app.plainoss.<tool>`, independent APK/AAB).
2. **Strict Layering**:
   - `packages/core`: Pure TypeScript web business logic, math, astronomical calculations, parsing, and algorithms. Zero DOM, React, or Mobile dependencies.
   - `apps/web-<tool>`: Lightweight Vite + React + TypeScript static web apps adhering to Google Modern Web Baseline standards.
   - `apps/baby-monitor-signal`: Cloudflare Worker + Durable Objects signalling relay (TypeScript, Vitest).
   - `apps/<tool>-mobile/shared/src/commonMain`: Portable Kotlin Multiplatform business logic, math, units, and state. Common code has no Android or Apple API dependencies; tests live in `shared/src/commonTest`.
   - `apps/<tool>-mobile/ui/src/commonMain`: Shared Compose Multiplatform UI and string resources (`composeResources`) shared across Android and iOS.
   - `apps/<tool>-mobile/androidApp`: Native Android entry point and platform APIs (camera, sensors, permissions, lifecycle, services, persistence).
   - `apps/<tool>-mobile/iosApp`: Native iOS host app and Swift/Kotlin platform adapters (Xcode / XcodeGen).
   - Web and native calculation engines are separate TypeScript and Kotlin implementations where both exist. Keep their behavior aligned using the same reference inputs, expected results, and edge cases.
3. **Zero Bloat Policy**:
   - No tracking, telemetry, ad SDKs, heavy UI libraries, or extraneous runtime dependencies.
   - Prioritize browser-native and OS-native primitives.

---

## Directory Organization

```plaintext
plainoss/
├── apps/                              # Standalone applications
│   ├── web-<tool>/                    # Standalone Web app (Vite + React)
│   ├── baby-monitor-signal/           # Cloudflare Worker signalling relay
│   └── <tool>-mobile/                 # Kotlin Multiplatform + Compose Multiplatform project
│       ├── shared/src/                # Portable Kotlin logic & commonTest
│       ├── ui/src/                    # Shared Compose Multiplatform UI & resources
│       ├── androidApp/                # Native Android platform APIs
│       ├── iosApp/                    # Native iOS platform APIs & Xcode host app
│       └── tools/                     # App-specific scripts & store artwork
├── packages/
│   ├── core/                          # Web computational engines + Vitest tests
│   └── tsconfig/                      # Shared tsconfig bases
├── tools/                             # Cross-repo automation, release & scaffolding scripts
├── .agents/                           # System instructions & agent guidelines
└── .github/workflows/                 # CI/CD pipelines
```

---

## Developer & Agent Workflows

### 1. Verification Commands

```bash
# Typecheck web apps and TypeScript packages
pnpm run typecheck

# Run TypeScript engine unit tests hermetically
pnpm run test

# Check code formatting (automated on git commit via nano-staged & husky)
pnpm run format:check

# Run formatting on staged files
pnpm run nano-staged

# Test AR Ruler Kotlin logic, lint Android, and assemble a debug APK
pnpm run android:check

# Check another native tool via tools/android.ts or its Gradle wrapper
pnpm exec tsx tools/android.ts check --app <tool-name>
cd apps/<tool>-mobile
./gradlew :shared:jvmTest :androidApp:lintDebug :androidApp:assembleDebug
```

### 2. Adding a New Tool

Always follow the blueprint in [.agents/TOOL_BLUEPRINT.md](TOOL_BLUEPRINT.md) using:

```bash
pnpm run scaffold-tool <tool-name>
```

The scaffolder creates both web and native projects. Use `apps/ar-ruler-mobile` as the existing example of a shared Kotlin core with a native Android API adapter. Keep native builds separate from pnpm/Turbo web builds.
