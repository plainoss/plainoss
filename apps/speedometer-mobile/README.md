# Speedometer Mobile

Android-first Kotlin Multiplatform app with a native Compose Material 3 interface. The shared module contains portable calculation logic and common Kotlin tests; Android platform code stays in androidApp. No Node dependencies are required to build this mobile project.

## Build

Install JDK 17 or 21 and Android SDK Platform 37. Set ANDROID_HOME to the SDK directory, or create an untracked local.properties containing sdk.dir=/absolute/path/to/Android/sdk. Select the same JDK as Android Studio's Gradle JDK.

Run from this directory (use gradlew.bat on Windows):

```bash
./gradlew :shared:jvmTest :androidApp:lintDebug :androidApp:assembleDebug
./gradlew :androidApp:installDebug
```

The debug APK is written to androidApp/build/outputs/apk/debug/androidApp-debug.apk. Release application ID: app.plainoss.speedometer; debug ID: app.plainoss.speedometer.debug. Minimum Android version: 8.0 (API 26).

## Development

- Implement reusable Kotlin logic in shared/src/commonMain and tests in shared/src/commonTest. Keep behavior aligned with the web engine in packages/core/src/speedometer.
- Build platform interactions and Compose UI in androidApp. Native projects run independently of the repository's pnpm/Turbo web commands.
- Add iOS targets/frameworks to shared and an iOS app when ready; Android builds do not need Xcode.

The scaffolder copies the verified Gradle wrapper and pinned toolchain from ar-ruler-mobile and excludes its AR-specific dependencies. This app has no camera permission, ARCore dependency, telemetry, or network permission by default.
