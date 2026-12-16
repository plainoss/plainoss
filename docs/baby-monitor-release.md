# Baby Monitor: release runbook

Application ID `app.plainoss.babymonitor` (Android) and bundle ID `app.plainoss.babymonitor` (iOS). Native project: `apps/baby-monitor-mobile`. Signalling server: `apps/baby-monitor-signal`, deployed to `https://babymonitor.plainoss.app` on the `plainoss` Cloudflare account.

## Server

```sh
cd apps/baby-monitor-signal
pnpm test && pnpm typecheck
npx wrangler deploy                                   # plainoss account (account_id in wrangler.jsonc)
node scripts/smoke.mjs https://babymonitor.plainoss.app
```

- **Deploy before shipping.** Deploy server changes before shipping app versions that depend on them. Protocol changes must stay backwards compatible: old apps stay installed for months.
- **TURN relay (optional).** Create a TURN key in the Cloudflare dashboard (Realtime → TURN), then run `npx wrangler secret put TURN_KEY_ID` and `npx wrangler secret put TURN_KEY_API_TOKEN`. Without these secrets the server hands out STUN only:

  - same Wi‑Fi works;
  - most cross-network pairs work;
  - phones behind strict carrier NAT (CGNAT) can't get live sound or video, though alerts still arrive.

  The first 1,000 GB a month are free.

## Android build

The upload key and passwords are in the git-ignored `.release/baby-monitor/` of the main checkout. That folder holds `upload.jks`, `signing.json` and `upload-certificate.pem`. **Back them up to the password manager.**

```sh
cd apps/baby-monitor-mobile
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
eval "$(python3 -c 'import json,subprocess;root=subprocess.check_output(["git","rev-parse","--path-format=absolute","--git-common-dir"],text=True).strip()+"/..";d=json.load(open(root+"/.release/baby-monitor/signing.json"));print("\n".join(f"export {k}={v!r}" for k,v in d.items()))')"
ANDROID_VERSION_CODE=100001 ANDROID_VERSION_NAME=1.0.0 ./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:lintRelease :androidApp:bundleRelease
```

The bundle is `androidApp/build/outputs/bundle/release/androidApp-release.aab`. Upload `androidApp/build/outputs/mapping/release/mapping.txt` with it.

### GitHub Actions publishing pipeline

Baby Monitor uses the same reusable keyless Android release workflows as AR Ruler, Speedometer and Plain Tuner ([`android-internal.yml`](../.github/workflows/android-internal.yml) and [`android-production.yml`](../.github/workflows/android-production.yml)):

- **Internal workflow:** [`publish-baby-monitor-internal.yml`](../.github/workflows/publish-baby-monitor-internal.yml) → environment `baby-monitor-release` (`main`-only), WIF pool `baby-monitor`, service account `play-baby-monitor@plainoss-releases.iam.gserviceaccount.com` (testing tracks only).
- **Production promotion:** [`publish-baby-monitor-production.yml`](../.github/workflows/publish-baby-monitor-production.yml) → environment `baby-monitor-production` (`main`-only, no signing secrets), WIF pool `baby-monitor-production`, service account `play-baby-monitor-production@plainoss-releases.iam.gserviceaccount.com` (production release only).
- **Switches & version offset:** `BABY_MONITOR_RELEASE_BUILD_ENABLED`, `BABY_MONITOR_PLAY_INTERNAL_ENABLED`, `BABY_MONITOR_PLAY_PRODUCTION_ENABLED`, and `BABY_MONITOR_VERSION_CODE_OFFSET=100010` (version prefix `1.1`, so CI runs start at `1.1.1` / `100011`, cleanly above manually shipped `1.0.9` / `100010`).

## Verified before the first release (2 December 2026)

- **Automated:**
  - shared JVM: 39 tests, including end-to-end engine tests with both phones and a fake server, and the noise benchmark on 340 real recordings;
  - UI renders: 10;
  - Android unit tests: 22;
  - Android instrumented tests: 10, including an in-process WebRTC call, Keystore and the foreground services;
  - lint: clean;
  - Worker: 82 tests;
  - production smoke test against `babymonitor.plainoss.app`.
- **Manual, against production:**
  - **Release (R8) Android nursery with a debug Android parent, on one emulator:**
    - pairing by code;
    - live video;
    - test alert, which raises the full-screen alert and notification;
    - hold to stop, after which the parent shows "nursery stopped" and no alarm sounds;
    - a force-stopped nursery, after which the alarm sounds 30 s later, "Quiet 5 min" returns to the monitor, and the link recovers on its own when the nursery is back.
  - **iOS simulator nursery with an Android parent:** pairing, video, talk-back and test alert.
- **R8 and WebRTC:** release builds must keep `org.jni_zero.**` (see `androidApp/proguard-rules.pro`). Without it libwebrtc aborts in `JNI_OnLoad` as soon as a session starts. Debug builds don't show the problem.
- **Not verified yet:**
  - **Real phones:** overnight soak, OEM battery managers, real camera low light, real microphone detection. The emulator and simulator had no working host microphone on the test Mac.
  - **iOS audio after the threading fix:** the Mac's simulator audio service was wedged. Re-run `scripts/build-ios.sh --test "iPhone 17"` after restarting the Simulator.

### Done on 2 December 2026

All App content declarations are filled in: privacy policy, no ads, sign-in details (two-device pairing instructions for reviewers), target audience 18+, content rating (everyone / PEGI 3), data safety (device IDs only, for app functionality, encrypted in transit, deletable by unpairing), no advertising ID, not a government app, no financial or health features, trader status as for the other apps. The foreground service, full-screen intent and battery declarations appear once a bundle is uploaded.

### Re-verified on 3 December 2026 (1.0.1)

- shared JVM: 41 tests;
- UI: 11 tests;
- Android unit: 22 tests;
- Android instrumented on the emulator: 10 tests;
- iOS on the simulator: 8 tests, including camera flips while filming and talk-back that starts while the nursery records;
- Worker: 83 tests.

On the iPad: camera flips while filming, and an iOS-parent talk-back test.

### Version history (1.0.2 – 1.0.9)

- **1.0.2 – 1.0.6:** Post-launch fixes and Polish/verification updates across the signalling Worker, shared session engines, and Android/iOS platform layers.
- **1.0.7 (7 December 2026):** Parent always plays through the loudspeaker (connected headsets/Bluetooth still take over; removed the loudspeaker toggle); a parent phone that lost its pairing can pair again with the same key on approval; iOS audio route fixes so headphones unplug back to the loudspeaker rather than the earpiece.
- **1.0.8 (7 December 2026):** Unified parent start screen (`BabyPhones` picker after pairing, interrupted sessions, or switching), warning notification and chime when a session finds the baby phone not listening after Start or in the background, and monotonic-clock / iOS-Android audio & packaging parity fixes.
- **1.0.9 (9 December 2026):** Fix Android nursery camera aspect ratio and orientation by undoing Camera2's sensor-orientation transform matrix before encoding and following physical phone orientation via `OrientationEventListener` even when auto-rotate is off.

## Store listing

Listings in 23 locales are in `androidApp/src/main/play/listings/`:

- title, short and full description;
- six phone screenshots, rendered from the real UI;
- the en-US icon and feature graphic.

To verify visual snapshots after UI or string changes:

```sh
./gradlew :androidApp:verifyRoborazziDebug
```

## Play Console: first release (manual)

1. **Create the app** in Console (account slot `/u/0/`): Baby Monitor, App, Free, default language en-US.
2. **Grant API access.** Add the app to the `play-sun-tracker` service account's app permissions so that `tools/release/upload-listing.py` and the Play publisher can use it.
3. **Privacy policy URL:** `https://babymonitor.plainoss.app/privacy`, served by the Worker. After editing `docs/baby-monitor-privacy.md`, run `node scripts/gen-privacy.mjs` in `apps/baby-monitor-signal` and deploy. The data deletion link is `https://babymonitor.plainoss.app/privacy#delete-your-data`.
4. **App access:** all features are available without special access. Explain that the app needs two phones; reviewers can install it on two devices, or on one device plus an emulator.
5. **Ads:** no ads.
6. **Content rating questionnaire:** Utility/Productivity. There is no user-generated content shared with others: audio and video go only between the user's own paired phones.
7. **Target audience:** 18+ (parents and caregivers). It is not designed for children, and the store listing does not target children.
8. **Data safety:**
   - **Collected or shared data:** none, except what is needed to provide the service. Device identifiers are random per install.
   - **Audio and video:** processed on device or sent end to end encrypted between the user's own devices, never stored. Under Play's definitions, data sent end to end encrypted between the user's devices is not "collected".
   - **Encryption:** data is encrypted in transit.
   - **Deletion:** users can delete their data by unpairing or uninstalling.
   - **Re-check:** review this answer against the current Play definitions before submitting.
9. **Foreground service declarations.** Each needs a short video showing the feature.

   - `microphone` (nursery phone, user-started monitoring session, screen off);
   - `camera` (nursery phone, live video only while a parent watches);
   - `mediaPlayback` (parent phone: plays the nursery's live sound and keeps the alert connection while monitoring).

   The FGS declaration videos can be unlisted YouTube uploads.

10. **Full-screen intent (`USE_FULL_SCREEN_INTENT`):** declare it as an alarm-like use: crying and connection-lost alerts. If Play rejects it, the app falls back to high-priority notifications without code changes. Users can still grant it in system settings.
11. **`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`:** core function is overnight monitoring, and OEM battery managers stop the connection. Justify it in the declaration, or remove the direct prompt and keep only the settings link.
12. **Countries:** all.
13. **Release:** upload the AAB to internal testing first. Install it from Play on two phones and run the device checklist below. Then promote to production.

## Testing talk-back and live sound without a microphone

Emulators started with `-no-audio` capture silence. Debug builds can send a tone instead:

```sh
adb shell am broadcast -a app.plainoss.babymonitor.TEST_TONE --ef hz 440 -p app.plainoss.babymonitor.debug   # 0 = off
```

On 3 December 2026, an Android emulator parent with this tone talking to an iOS simulator nursery logged talk-back on, playout running and a received level of 0.158. Talk-back silence seen once on a real iPad nursery with a Pixel parent is not explained yet; the iPad build logs the talk-back state ("Nursery audio direction", "Audio device (talk-back …)") for the next device test.

## Device checklist (two real phones)

- **Pairing:** pair by QR code and by 6-digit code. Pair a second parent phone. Unpair, then pair again.
- **Night run:** nursery screen off, parent locked, at least one hour.
  - A cry alerts the parent within about 3 s, "Play a test alert" on the nursery at once. Other loud sounds (clapping, a door, talking) don't alert.
  - Live sound opens on its own.
  - "I'm going" silences the alarm.
- **Wi‑Fi off on the nursery:** "Reconnecting" appears on the parent, then the alarm after 30 s. When Wi‑Fi returns, the link recovers on its own.
- **Network switch:** the parent switches between Wi‑Fi and mobile data without losing the session.
- **Video:** turn Watch on and off. It stops on its own after 10 min, and works in low light with Glow.
- **Talk-back:** works in both directions with no echo on the parent.
- **Low battery:** below 15 % unplugged, the parent shows a warning.
- **Android 14+ restart:** kill the app from Recents while monitoring. The foreground service keeps running, or the "Monitoring stopped — tap to resume" notification appears; opening the app then shows the choice screen with "Monitoring stopped unexpectedly at … · Start again" (nothing starts by itself).
- **No auto-connect:** with a baby phone listening, force-stop and reopen the parent app: it opens on the choice screen and connects nothing until Start. Reopen the baby phone's app on the choice screen: the parent's list shows it Off, not Listening, within 45 s of the old session's end.

## iOS & App Store compliance

- Build for the simulator with `xcodegen generate && xcodebuild build -project BabyMonitor.xcodeproj -scheme BabyMonitor -destination 'generic/platform=iOS Simulator'` (or `tools/verify-prod-ready.sh baby-monitor`).
- Release builds use `https://babymonitor.plainoss.app` (`BMServerURL`).
- **Pairing links (Universal Links):** `apps/baby-monitor-signal` serves `/.well-known/apple-app-site-association` for `app.plainoss.babymonitor`, matching `applinks:babymonitor.plainoss.app` in `BabyMonitor.entitlements`. Configure `APNS_TEAM_ID` (Apple Team ID) in the Worker environment.
- **Background alerts (APNs — no silent audio keep-alive):** `UIBackgroundModes` retains `audio` strictly for genuine live nursery capture and live `Hear everything` monitoring. Backgrounded `Alerts only` parent sessions receive zero-PII localized APNs pushes (`loc-key` + `alarm.caf`, `interruption-level: time-sensitive`) plus Durable Object liveness-alarm `connection_lost` pushes. Configure Worker secrets `APNS_PRIVATE_KEY`, `APNS_KEY_ID`, `APNS_TEAM_ID`, and `APNS_BUNDLE_ID`.
- **Export compliance (BIS 15 CFR § 742.15(b) TSU exemption):** `Info.plist` sets `ITSAppUsesNonExemptEncryption = false`. The sealed messaging encryption (`libsodium` ChaCha20+HMAC / XChaCha20-Poly1305) and WebRTC DTLS-SRTP are publicly available open-source encryption code exempt under BIS 15 CFR § 742.15(b) (TSU).
- **App Privacy (`PrivacyInfo.xcprivacy`):** Declares `NSPrivacyCollectedDataTypeDeviceID` (`Linked: false`, `Tracking: false`, `AppFunctionality`) for random device identifiers and optional APNs device tokens.
- **Live Activity extension & signing (`ExportOptions.plist`):** `PlugIns/BabyMonitorLiveActivity.appex` (`app.plainoss.babymonitor.LiveActivity`) is embedded alongside `Frameworks/LiveKitWebRTC.framework`. `iosApp/ExportOptions.plist` uses `signingStyle = automatic` with `method = app-store-connect`, so `xcodebuild -exportArchive -allowProvisioningUpdates` automatically signs and generates App Store provisioning profiles for both the main app and the Live Activity extension without manual `provisioningProfiles` mappings; ensure both `app.plainoss.babymonitor` (with Associated Domains, Push Notifications, and Time Sensitive Notifications) and `app.plainoss.babymonitor.LiveActivity` are registered in the Apple Developer portal. `tools/release/apps.py`, `tools/release/build-ios.sh`, and `tools/release/check-store-compliance.py` verify both embedded binaries and Baby Monitor's `Device ID` privacy manifest.
