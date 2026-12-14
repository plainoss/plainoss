# Baby Monitor (mobile)

Two phones as a baby monitor. One stays in the nursery and listens; the other stays with you. Pair once with a QR
code (or a 6-digit code) and Allow on the baby phone, then every night is one tap. Free, no account, no ads, nothing
recorded.

- **Alerts** when the baby cries: an on-device sound classifier (YAMNet) recognises crying, so other noise doesn't
  wake you. Or alert for all baby sounds (whimpering, babbling, a child calling out), or for any sound clearly louder
  than the room's usual level (fans and white noise learned). A loud alarm or a gentle chime. While the parent's
  screen is open it shows what the nursery hears ("Hears: talking").
- **Hear and see:** listen live and watch video on demand, phone to phone and end-to-end encrypted (WebRTC).
- **Talk back** (hold to talk) and a **night light**.
- **A connection-lost alarm** after 30 s, a low-battery warning and **Tonight**, a list of
  the night's events on the monitor screen.
- **Night colours** (Horizon) on the parent phone, and a black nursery screen.

Application ID `app.plainoss.babymonitor` (debug `.debug`), Android 8.0+; iOS 16+.
Product and protocol: [plan](../../docs/baby-monitor-plan.md), [protocol](../../docs/baby-monitor-protocol.md),
[privacy policy](../../docs/baby-monitor-privacy.md), [cry detection bench](docs/noise-bench.md). The signalling
server is [`apps/baby-monitor-signal`](../baby-monitor-signal/README.md), deployed at `https://babymonitor.plainoss.app`.

## Phones and pairings

A phone is either the **baby phone** or a **parent phone**, chosen on the mode screen where every launch starts (the
start screens' back arrow returns to it); nothing connects or starts by itself at launch. A session that ended without
a Stop is said there ("Monitoring stopped unexpectedly at 03:12 · Start again", from `RunningSession` in the store);
only Android restarting a session's foreground service moments after the system ended it continues the session
(`AppController.resumeAfterSystemRestart`). Each baby phone owns one room on the server; a phone keeps at most one room of its own and one
pairing per baby phone it listens to (`session/Store.kt`: `Pairings`), so a partner's phone can become a baby phone on
holiday and both keep their pairings. A parent phone lists its baby phones with how they stand ("Listening",
"Not listening · since 22:14", "Can't reach · since 22:14" when it went away without a Stop, "Checking…", "Couldn't
check" when the server didn't answer, "This phone is offline"), read with one signed request per room (no connection),
and monitors one at a time ("Switch" changes it without Stop). Its start screen offers Start only while the chosen
baby phone listens; until then the same circle says what it waits for, and the states are asked every 5 s instead of
every 15 s, so Start shows within seconds of the baby phone starting (never starting by itself). While monitoring, where it stands is decided from the
server's answer within about a second (`session/ParentConn.kt`), and "Monitoring" is green only while something
arrives from the baby phone. The baby phone shows which parent phones listen right now.

Pairing (`session/Pairing.kt`, `session/ParentRequests.kt`): the QR code's secret never leaves the phones; a 6-digit
code (its own invite and secret, which the server learns) is made only on "Show a code instead". A parent phone that
joins waits ("Waiting for approval on the baby phone…") until the baby phone allows it; the baby phone asks on its
pairing screen, or on its dark listening screen with a notification. Both show the same four-digit check number, so
the phone that gets allowed is the one in the user's hand. Every message between the phones is sealed
under their pair key (`signal/PeerLink.kt`, `pairing/Box.kt`), so the server sees only types and addressing.

## Architecture

```
shared/     protocol (kotlinx-serialization), pairing crypto, AlertDetector and RoomLevel, SignalClient (reconnect, heartbeat),
            NurseryEngine / ParentEngine (alerts, calls, video, talk-back, link alarm), night log,
            AppController (the one object the UI talks to), Platform interfaces
ui/         Compose Multiplatform screens for both platforms (Moonlight + Horizon themes, 21 languages)
testkit/    host-test fakes: an in-memory signalling server with the Worker's routing and fake phones
androidApp/ Android platform layer: org.webrtc, AudioRecord, YAMNet (LiteRT), foreground services, Keystore, CameraX + ZXing
iosApp/     iOS host app and platform layer (Swift): WebRTC, AVAudioEngine, YAMNet (TensorFlow Lite C), Secure Enclave, AVFoundation
```

## Build and test

JDK 17 or 21 (`export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`) and Android SDK 37.

```sh
./gradlew :shared:jvmTest            # protocol, pairing, cry detection, end-to-end engine tests (two phones, fake server)
./gradlew :ui:jvmTest                # screens rendered from real engine states → ui/build/screens/*.png
./gradlew :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleDebug
ANDROID_SERIAL=<device> ./gradlew :androidApp:connectedDebugAndroidTest   # WebRTC loopback, Keystore, services, YAMNet
./gradlew :androidApp:assembleDebug -Pbm.signalUrl=https://babymonitor.plainoss.app   # debug build on production
```

Debug builds talk to `http://10.0.2.2:8787` (the emulator's view of `pnpm --filter baby-monitor-signal dev`) unless
`bm.signalUrl` is set; release builds use `https://babymonitor.plainoss.app`. The cry detection benchmark runs YAMNet
on the device and needs the bench sounds (`python3 -I tools/fetch-bench-sounds.py`, then `-Pbm.benchSounds` for
Android); without them it is skipped. See [docs/noise-bench.md](docs/noise-bench.md).

Quick iterations on a test phone: `-Pbm.abi=arm64-v8a` builds a debug APK for that one ABI (about half the size, so
much quicker to install over wireless debugging). Gradle's build cache and parallel execution are on in
`gradle.properties`; run one Gradle build at a time, since concurrent builds in the same checkout wait on each
other's locks.

Testing both phones together: run the nursery on one device and the parent on another (any mix of Android and
iOS), both on the same server. On the nursery screen, tap to wake and use "Play a test alert" to check alerts.

## iOS

Needs a Mac with Xcode 16+, XcodeGen (`brew install xcodegen`) and a JDK 17+ (`brew install openjdk@21`).

```sh
scripts/build-ios.sh                       # Debug build for the simulator
scripts/build-ios.sh --run "iPhone 17"     # build, boot, install and launch
scripts/build-ios.sh --test "iPhone 17"    # platform tests (keys, storage, WebRTC loopback, microphone)
CONFIGURATION=Release scripts/build-ios.sh
```

For a test iPhone or iPad, build the Debug configuration against the production server; it links the Kotlin
framework without release optimisation, which is much faster than Release (keep Release for the final check):
`xcodebuild -project BabyMonitor.xcodeproj -scheme BabyMonitor -configuration Debug -destination "id=<device>"
BM_SERVER_URL=https://babymonitor.plainoss.app build`, then `xcrun devicectl device install app --device <device> <app>`.

Or `iosApp/scripts/fetch-tflite.sh && cd iosApp && xcodegen generate && open BabyMonitor.xcodeproj`. The Xcode
project is generated from `iosApp/project.yml` and not checked in, and the TensorFlow Lite runtime is downloaded
(`scripts/build-ios.sh` does both).

How it fits together:

- **Shared code.** The "Build BabyMonitorKit" build phase runs `./gradlew :ui:embedAndSignAppleFrameworkForXcode
-Pbm.ios=true` for the active configuration, SDK and architecture. The result is the static `BabyMonitorKit`
  framework (engines + Compose UI, exporting `:shared`). `BM_SKIP_GRADLE=1` skips it for Swift-only rebuilds.
- **Platform layer** (`iosApp/BabyMonitor`): Swift implementations of `Platform` from
  `shared/.../platform/Platform.kt`. `DevicePlatform` is Kotlin (`shared/src/iosMain/.../IosDevicePlatform.kt`)
  because it exposes StateFlows.
  - WebRTC: LiveKit's `webrtc-xcframework` 144.7559.15 (Swift Package, same M144 line as Android) with its
    AVAudioEngine audio device. On the nursery, WebRTC's audio device owns the microphone for the whole session
    (`initAndStartRecording`, even without a call) and a tap on its engine's input node feeds cry detection at
    16 kHz, so calls starting and ending never interrupt detection. The parent's microphone runs only while it
    talks.
  - The camera runs only while a parent watches and never in the background (iOS doesn't allow it). The simulator
    sends a moving test pattern instead.
  - Keys: ECDSA P-256 in the Secure Enclave (Keychain software key on the simulator), signatures converted to IEEE
    P1363. Secrets in the Keychain (`AfterFirstUnlockThisDeviceOnly`), settings in UserDefaults.
  - Threading: nothing that can block in Core Audio (audio session activation, WebRTC recording start/stop,
    engine start/stop, closing calls) runs on the main thread. It all goes through one serial audio queue
    (`AudioSessionManager.queue`), in call order, and the calls the Kotlin engines make return at once.
  - Background: the `audio` background mode. The nursery keeps recording; the parent keeps a live call in
    "Hear everything" and a silent audio output in "Alerts only" (opening WebRTC on demand for alerts) so the
    connection-lost alarm can still sound.
- **Server URL**: Info.plist `BMServerURL`, `http://localhost:8787` for Debug (the simulator reaches
  `pnpm --filter baby-monitor-signal dev` on the Mac) and `https://babymonitor.plainoss.app` for Release.
  Plain http is allowed only for local hosts (`NSAllowsLocalNetworking`).
- **Assets**: `swift iosApp/scripts/generate-assets.swift` redraws the icon and colours.

Microphone tests on the simulator need the permission granted up front (the test script does it):
`xcrun simctl privacy <udid> grant microphone app.plainoss.babymonitor`.
