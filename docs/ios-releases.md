# iOS releases

Sun Tracker, AR Ruler, Guitar Tuner (Plain Tuner), Speedometer and Baby Monitor ship to the App Store with the same shape of pipeline as the [Android releases](android-releases.md): a trusted signed build on `main`, static verification of the exact file to be shipped, an immutable artifact, automatic upload to TestFlight, and a one-button submission of an already-tested build to App Store review. No fastlane: `xcodebuild` builds and signs, `xcrun altool` uploads, and the Python helpers in `tools/release/asc*.py` talk to the App Store Connect (ASC) API.

Every switch starts unset, which counts as off. Merging this pipeline builds nothing, needs no secrets and produces no failing runs until you work through [one-time setup](#one-time-setup).

## Pipeline

```
push to main ─► publish-<app>-ios-testflight.yml ─► ios-testflight.yml
                  build   (macos-26, <app>-ios-release):  iOS tests, archive, sign, export, verify ─► artifact <app>-ios-release-<run-id>
                  publish (macos-26, <app>-ios-release):  verify artifact ─► altool upload ─► wait until VALID ─► TestFlight

Run workflow ─► publish-<app>-ios-appstore.yml ─► ios-appstore.yml
                  submit  (ubuntu, <app>-ios-production, required reviewers):
                          find the tested run ─► verify its artifact ─► [listing] ─► submit that build for review
```

The per-app files (`publish-sun-tracker-ios-testflight.yml`, `publish-ar-ruler-ios-testflight.yml`, `publish-guitar-tuner-ios-testflight.yml`, `publish-speedometer-ios-testflight.yml`, `publish-baby-monitor-ios-testflight.yml` and the matching `-ios-appstore.yml`) only hold the trigger, the switches and the concurrency group. The jobs live once in the reusable workflows [`ios-testflight.yml`](../.github/workflows/ios-testflight.yml) and [`ios-appstore.yml`](../.github/workflows/ios-appstore.yml).

**Build.** [`tools/release/build-ios.sh`](../tools/release/build-ios.sh) runs the app's pre-build script if configured (`fetch-tflite.sh` for Baby Monitor), runs its Kotlin iOS simulator tests (`:shared:iosSimulatorArm64Test`; Guitar Tuner adds `-Ptuner.ios=true`, Baby Monitor adds `-Pbm.ios=true`), then `xcodebuild archive` and `-exportArchive` with the app's `iosApp/ExportOptions.plist` (`app-store-connect`, automatic signing, `teamID` filled in from `APPLE_TEAM_ID`). Signing is headless: `-allowProvisioningUpdates` with the ASC API key lets Xcode use Apple's cloud-managed distribution certificate and create the App Store profile (for Baby Monitor, automatic signing covers both `app.plainoss.babymonitor` and the embedded `app.plainoss.babymonitor.LiveActivity` extension without per-target entries in `ExportOptions.plist`). It then checks the `.ipa` itself: bundle ID, `CFBundleShortVersionString`, `CFBundleVersion`, `ITSAppUsesNonExemptEncryption = NO`, an arm64-only main executable, a valid signature by an Apple Distribution identity of `APPLE_TEAM_ID`, an App Store profile (no device list, no `get-task-allow`), and exact embedded frameworks/extensions matching `apps.py` (`embeddedFrameworks` and `embeddedExtensions`, i.e. none for the 4 offline apps where the shared Kotlin engine is a static framework linked into the app, and `Frameworks/LiveKitWebRTC.framework` + `PlugIns/BabyMonitorLiveActivity.appex` for Baby Monitor, including arm64, distribution signature, and no `get-task-allow` checks on `.appex` extensions). It writes `<Scheme>.ipa`, `<Scheme>-dSYMs.zip`, `release.json` (`app`, `bundleId`, `version`, `buildNumber`, `commit`, `sha256`, `ipa`) and `SHA256SUMS`.

**Publish to TestFlight.** The publish job downloads the artifact, checks `SHA256SUMS` (`shasum -a 256`) and the source commit, and runs `asc-state.py release`, which reports `upload` or `published`. On `upload` it runs `xcrun altool --upload-package`. altool can exit 0 after a failed upload, so its exit code is not trusted: `asc-state.py release --verify` waits until ASC reports the build `VALID`, and only then does `asc-testflight.py release` hand it to testers.

**Submit to the App Store.** Open the app's **Publish … to the App Store** workflow, choose **Run workflow** on `main`, and enter the version you installed from TestFlight and tested (`1.0.7`, or build number `7` plus any offset). The workflow resolves it to the one successful TestFlight run with that run number, requires that run's `publish` job to have succeeded, downloads its artifact, and checks app, bundle ID, version, build number, source commit and checksum. Then, after the environment's required reviewers approve, it runs `asc-submit.py release` (with `--dry-run` if you tick **dry run**). It never rebuilds or uploads: the build App Store Connect already processed is the one submitted. An expired artifact (after 90 days) cannot be submitted; ship a newer build instead.

### Versions, freshness and retries

Each TestFlight run uses `CFBundleShortVersionString = <versionPrefix>.<run number>` (`versionPrefix` from `python3 tools/release/apps.py --ios versionPrefix`) and `CFBundleVersion = <APP>_IOS_BUILD_OFFSET + <run number>`. Both are passed to `xcodebuild` as `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION`; `project.yml` keeps local defaults. Run numbers keep growing while the build switch is off, which only leaves gaps. If you ever upload a build by hand, or rename a workflow (which restarts run numbers), raise the offset above the highest build number already in ASC.

One concurrency group per app (`asc-app-plainoss-<app>`) serializes TestFlight and App Store runs. A build must equal the current `main` commit before building and before uploading; superseded runs fail. Rerunning a run downloads its own artifact again, checks it, and keeps its version; `asc-state.py` turns an already-uploaded build into a no-op.

## Switches, secrets and variables

Repository variables (checked when a job starts, so they cannot live in an environment). `<APP>` is `SUN_TRACKER`, `AR_RULER`, `GUITAR_TUNER`, `SPEEDOMETER` or `BABY_MONITOR`.

| Variable                          | Effect                                                                                          |
| --------------------------------- | ----------------------------------------------------------------------------------------------- |
| `<APP>_IOS_RELEASE_BUILD_ENABLED` | `true`: pushes to `main` build and verify a signed `.ipa`. Otherwise nothing runs.              |
| `<APP>_IOS_TESTFLIGHT_ENABLED`    | `true`: the verified build is uploaded and handed to TestFlight.                                |
| `<APP>_IOS_APPSTORE_ENABLED`      | `true`: the App Store workflow may submit. Otherwise it fails before contacting Apple.          |
| `<APP>_IOS_LISTING_ENABLED`       | `true`: the App Store workflow uploads the listing (`asc-upload-listing.py`) before submitting. |
| `<APP>_IOS_BUILD_OFFSET`          | Added to the run number for `CFBundleVersion`. Default `0`.                                     |
| `APPLE_TEAM_ID`                   | The 10-character Apple Developer team ID (Membership details).                                  |

Secrets in both `<app>-ios-release` and `<app>-ios-production`:

| Secret          | Value                                                                 |
| --------------- | --------------------------------------------------------------------- |
| `ASC_KEY_ID`    | Key ID of the App Store Connect API key                               |
| `ASC_ISSUER_ID` | Issuer ID shown above the key list                                    |
| `ASC_KEY_P8`    | Full contents of `AuthKey_<ID>.p8`, including the `BEGIN`/`END` lines |

Optional, in `<app>-ios-release` only, see [Signing](#signing): `APPLE_DEV_CERT_P12` (base64 of an Apple Development `.p12`) and `APPLE_DEV_CERT_PASSWORD`.

The workflows write the `.p8` to `$RUNNER_TEMP` with `umask 077` only for the steps that need a file (`xcodebuild`, `altool`) and delete it on exit; the Python helpers read `ASC_KEY_P8` from the environment. Nothing prints a secret.

## Signing

Xcode's cloud signing needs an API key with the **Admin** role: with it, `-allowProvisioningUpdates` signs the export with an Apple-managed distribution certificate whose private key never leaves Apple, and creates or refreshes the App Store provisioning profile. No certificate or profile is stored in the repository or in GitHub.

Not yet verified on a fresh runner: whether `xcodebuild archive` (which signs for development before export re-signs for distribution) also needs an **Apple Development** certificate in the keychain. If it does, the build fails with an error naming the missing certificate, and `build-ios.sh` adds a hint. The fallback:

1. On a Mac signed in to the team in Xcode, export an Apple Development certificate with its private key from Keychain Access as a `.p12` with a strong password. Use a dedicated certificate for CI so it can be revoked on its own.
2. Store `base64 -i ci-development.p12` as `APPLE_DEV_CERT_P12` and the password as `APPLE_DEV_CERT_PASSWORD` in each `<app>-ios-release` environment.

When `APPLE_DEV_CERT_P12` is set, the build step imports it into a temporary keychain that is deleted at the end of the step. Watch the Certificates list in the Developer portal after the first runs: if every run creates a new Apple Development certificate, set up this fallback, since Apple limits how many can exist.

## Checks in pull requests

The **iOS Simulator Build & Tests** job in `ci.yml` runs on `macos-26` with Xcode 26.6 for each app a change touches (`apps/<app>-mobile/{iosApp,shared,i18n,gradle}`, its Gradle build files, `packages/ios-foundation/`, `tools/release/build-ios.sh`, `tools/release/apps.py` or `ci.yml`). A small Ubuntu job picks the apps from the changed files, so PR triggers stay unfiltered and other PRs skip the macOS job. For each app it:

- regenerates the project with checksum-pinned XcodeGen 2.46.0 and fails if the checked-in `.xcodeproj` differs from `project.yml`;
- runs any iOS-specific Kotlin tests on the simulator (`:shared:iosSimulatorArm64Test`);
- builds the SwiftUI app for the simulator with `CODE_SIGNING_ALLOWED=NO` and runs the XCTest / SwiftUI snapshot suite (`PlainOssSnapshotTesting`) on an iPhone simulator.

End-to-end local verification across all 5 gates (canonical `i18n` + App Store listing checks, Kotlin/iOS compile, Android `:shared` + `:androidApp` + Roborazzi visual verification, iOS Simulator XCTest + SwiftUI snapshot verification on iPhone and iPad, and store compliance including `AppIcon.icon` `actool` compilation and `nm` symbol audit) runs via:

```bash
bash tools/verify-prod-ready.sh <app>
```

To check the release archive path locally without credentials:

```bash
RELEASE_APP=speedometer BUILD_IOS_UNSIGNED=1 IOS_VERSION=1.0.1 IOS_BUILD_NUMBER=1 \
  bash tools/release/build-ios.sh /tmp/ios-release
```

This runs the tests, archives with signing off and checks the unsigned app's bundle ID, versions, architecture and embedded code. It skips signing, export and the signature checks, and writes no `release.json` or `SHA256SUMS`, so its output can never be published. Gradle needs JDK 17 or newer in `JAVA_HOME`.

## One-time setup

Do these in order. All of them are web-only except the helper scripts. Nothing reaches Apple before step 7.

1. **Apple Developer Program.** Enroll the organization, and as Account Holder accept the latest Program License Agreement in the developer account and the Free Apps agreement under **App Store Connect → Business**. Uploads fail while an agreement is pending. Note the team ID from **Membership details**.
2. **API key.** In **App Store Connect → Users and Access → Integrations → App Store Connect API**, generate a team key with the **Admin** role (needed for cloud signing and profile creation). Download the `.p8` (only possible once) and store it, its key ID and the issuer ID in your password manager.
3. **Bundle IDs.** Register the bundle IDs with the helper (see the script's `--help`):
   `python3 tools/release/asc-bundle-ids.py`
   The main app IDs are `app.plainoss.suntracker`, `app.plainoss.arruler`, `app.plainoss.tuner`, `app.plainoss.speedometer` and `app.plainoss.babymonitor`. The four offline apps need no extra capabilities. Baby Monitor additionally requires the WidgetKit Live Activity extension bundle ID `app.plainoss.babymonitor.LiveActivity` registered in the Apple Developer portal, plus Associated Domains, Push Notifications, and Time Sensitive Notifications enabled on `app.plainoss.babymonitor` (matching `BabyMonitor.entitlements`).
4. **App records.** In **App Store Connect → Apps → +**, create each app: platform iOS, its name, primary language English (U.S.) (`en-US`), its bundle ID, and a SKU (for example the bundle ID). Copy each numeric **Apple ID** from **App Information** into `ascApp` for that app in `tools/release/apps.py` and merge.
5. **App Privacy.** For the four offline apps (`sun-tracker`, `ar-ruler`, `guitar-tuner`, `speedometer`), answer **Data Not Collected**: none of them has accounts, analytics, ads or a server, and location, camera, microphone and measurements stay on the device. For **Baby Monitor**, declare **Device ID** (App Functionality, not linked to the user's identity, not used for tracking) matching `NSPrivacyCollectedDataTypeDeviceID` in `BabyMonitor/PrivacyInfo.xcprivacy` and [Baby Monitor Privacy](baby-monitor-privacy.md). Check each answer against the app's privacy policy ([Sun Tracker](sun-tracker-privacy.md), [AR Ruler](ar-ruler-privacy.md), [Guitar Tuner](guitar-tuner-privacy.md), [Speedometer](speedometer-privacy.md), [Baby Monitor](baby-monitor-privacy.md)) and use the policy's URL as the Privacy Policy URL. The policies cover both platforms, including Apple Maps and Apple's geocoding in Sun Tracker and ARKit in AR Ruler. Apple's own services processing data does not make it data the app collects.
6. **Age rating, content rights, category.** Complete the age rating questionnaire (no objectionable content), declare that the app does not use third-party content, and pick categories (Sun Tracker, Speedometer: Navigation or Utilities; AR Ruler, Guitar Tuner: Utilities, or Music for the tuner; Baby Monitor: Utilities). Export compliance is answered by `ITSAppUsesNonExemptEncryption = NO` in each `Info.plist`: the offline apps use no encryption beyond what iOS provides, and Baby Monitor's open-source libsodium/WebRTC DTLS-SRTP qualifies under the BIS 15 CFR § 742.15(b) TSU exemption. Each app ships an Icon Composer `AppIcon.icon` bundle (checked with `xcrun actool`) and a privacy manifest, `PrivacyInfo.xcprivacy`, next to its `Info.plist`: no tracking, empty collected data (except `NSPrivacyCollectedDataTypeDeviceID` for Baby Monitor), and the required-reason APIs found by `nm` in the binaries (for example file timestamps `C617.1`, system boot time `35F9.1`, `UserDefaults` `CA92.1`). If an upload warns about a missing reason (ITMS-91053), add it there and verify with `tools/release/check-store-compliance.py`.
7. **GitHub.** Create, for each app, the environments `<app>-ios-release` and `<app>-ios-production`, both restricted to branch `main`, with the three ASC secrets. Give `<app>-ios-production` required reviewers: their approval is the release decision. Set the repository variable `APPLE_TEAM_ID`. Then turn the switches on one at a time:
   1. `<APP>_IOS_RELEASE_BUILD_ENABLED=true`, then **Run workflow** on the TestFlight workflow. Download `<app>-ios-release-<run-id>` and check `release.json`. If signing fails, see [Signing](#signing).
   2. `<APP>_IOS_TESTFLIGHT_ENABLED=true` and run it again. Check the build in TestFlight, add testers, install it and rerun the same run once to see the retry is a no-op.
   3. After the listing, screenshots and the steps above are complete: `<APP>_IOS_LISTING_ENABLED=true` if the listing is managed from the repository, then `<APP>_IOS_APPSTORE_ENABLED=true`. Run the App Store workflow once with **dry run**, then for real with the tested version.

## Pause and recovery

- Set `<APP>_IOS_TESTFLIGHT_ENABLED=false` to stop uploads; signed builds continue. Set `<APP>_IOS_RELEASE_BUILD_ENABLED=false` to stop building too. Cancel a running job separately.
- Set `<APP>_IOS_APPSTORE_ENABLED=false` to block new submissions. It does not withdraw a submission already in review; do that in App Store Connect.
- For a failed upload or submission, inspect the run and App Store Connect, then rerun the same run so it keeps its build and version. Never upload a different build under the same version.
- To revoke CI access, revoke the API key in App Store Connect and remove the environments' secrets (and revoke the optional development certificate).
- For a bad release, pause the switches, fix on `main`, test the new TestFlight build, and submit it. iOS cannot downgrade installed apps; you can remove an app from sale in App Store Connect.
