# PlainOSS Tool Blueprint

This is the standard, repeatable recipe for building any new utility tool in PlainOSS.

---

## 3-Phase Tool Development Process

```
┌────────────────────────────────────────────────────────────────┐
│ 1. Define core behavior and matching reference cases            │
│    • Pure calculations, units, state transitions, edge cases    │
│    • TypeScript engine for web; shared Kotlin engine for mobile │
└───────────────────────────────┬────────────────────────────────┘
                                │
             ┌──────────────────┴──────────────────┐
             ▼                                     ▼
┌──────────────────────────────┐    ┌──────────────────────────────┐
│ 2. Web (apps/web-<tool>)      │    │ 3. Native (<tool>-mobile)    │
│    • packages/core + Vitest  │    │    • KMP shared + commonTest │
│    • modern-web-guidance    │    │    • Android Compose first   │
│    • Accessible HTML / CSS  │    │    • Native platform APIs    │
└──────────────────────────────┘    └──────────────────────────────┘
```

---

## Step-by-Step Instructions

Native apps use Kotlin Multiplatform (`shared` with `BaseStore` MVI + SKIE static framework) and native platform UI (`androidApp` Jetpack Compose M3 + Roborazzi, `iosApp` SwiftUI + `PlainOssUI` + XcodeGen). Author strings once in `i18n/en.json` and generate platform resources via `tools/i18n/generate_strings.py`.

### Step 1: Scaffold the Tool

Run the scaffolding CLI:

```bash
pnpm run scaffold-tool <name-of-tool>
# Example: pnpm run scaffold-tool sun-tracker
```

This creates the TypeScript core, web app, and Kotlin Multiplatform mobile project with `shared` and `androidApp` modules.

### Step 2: Implement & Test the Core Engine

1. Implement web business logic and interfaces in `packages/core/src/<tool>/index.ts`.
2. Implement the equivalent portable Kotlin logic in `apps/<tool>-mobile/shared/src/commonMain`. Keep Android and Apple APIs out of common code.
3. Add matching reference cases, edge cases, and precision checks in `packages/core/test/<tool>.test.ts` and the mobile project's `shared/src/commonTest`. These are separate TypeScript and Kotlin implementations whose behavior must agree.
4. Verify both engines:
   ```bash
   pnpm --filter @plainoss/core test
   cd apps/<tool>-mobile
   ./gradlew :shared:jvmTest
   ```

### Step 3: Implement Web App (`apps/web-<tool>`)

1. Before writing UI or CSS, trigger the **`modern-web-guidance`** skill:
   ```bash
   npx -y modern-web-guidance@latest search "<ui-pattern>"
   ```
2. Build responsive, accessible, dark/light theme aware interface in `apps/web-<tool>/src/App.tsx`.
3. Verify web build:
   ```bash
   pnpm --filter web-<tool> build
   ```

### Step 4: Implement Native Mobile App (`apps/<tool>-mobile`)

1. Open the generated Gradle project in Android Studio. Use JDK 17 or 21 and Android SDK Platform 37.
2. Connect the shared `BaseStore` to Jetpack Compose Material 3 (`androidApp`, with Roborazzi snapshot tests in `SnapshotTest.kt`) and native SwiftUI (`iosApp`, observing `store.state` via `PlainOssUI` `StoreObserver`, styled with `plainGlassSurface()`, `AppIcon.icon`, and `SnapshotHarness` XCTests).
3. Use native platform APIs for hardware capabilities (CameraX / ARCore on Android; AVFoundation / ARKit on iOS). Start workflows directly when permissions allow, with accessible recovery states when unavailable.
4. Keep strings synchronized from canonical `i18n/*.json`:
   ```bash
   python3 tools/i18n/generate_strings.py --app apps/<tool>-mobile
   ```
5. Verify the native app end-to-end:
   ```bash
   bash tools/verify-prod-ready.sh <tool-name>
   ```
6. Register the app in `tools/release/apps.py` when ready for Play / App Store Connect release pipelines.
