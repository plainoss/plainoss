# Speedometer Android releases

Application: `app.plainoss.speedometer`; debug installs use `.debug`. Native project: `apps/speedometer-mobile`. Target SDK 36, minimum SDK 26, Gradle Play Publisher 4.1.1.

Speedometer uses the same release pipeline as AR Ruler, described in [Android releases](android-releases.md): a trusted signed build on `main`, static bundle verification, an immutable artifact, keyless Play publishing to internal testing, and a one-button promotion of an already-tested bundle to production. Read that document for how versions, freshness checks, retries, the production button and recovery work. This document covers what differs for Speedometer, the one-time setup, and the Play Console declarations.

## What is different from AR Ruler

|                                         | AR Ruler                                | Speedometer                                                                                     |
| --------------------------------------- | --------------------------------------- | ----------------------------------------------------------------------------------------------- |
| Internal workflow                       | `publish-ar-ruler-internal.yml`         | [`publish-speedometer-internal.yml`](../.github/workflows/publish-speedometer-internal.yml)     |
| Production workflow                     | `publish-ar-ruler-production.yml`       | [`publish-speedometer-production.yml`](../.github/workflows/publish-speedometer-production.yml) |
| GitHub environments                     | `android-release`, `android-production` | `speedometer-release`, `speedometer-production`                                                 |
| Build switch (repository variable)      | none, always builds                     | `SPEEDOMETER_RELEASE_BUILD_ENABLED`                                                             |
| Internal switch (repository variable)   | `PLAY_INTERNAL_ENABLED`                 | `SPEEDOMETER_PLAY_INTERNAL_ENABLED`                                                             |
| Production switch (repository variable) | `PLAY_PRODUCTION_ENABLED`               | `SPEEDOMETER_PLAY_PRODUCTION_ENABLED`                                                           |
| Version offset (repository variable)    | `ANDROID_VERSION_CODE_OFFSET`           | `SPEEDOMETER_VERSION_CODE_OFFSET` (default `100000`)                                            |
| Artifact                                | `ar-ruler-release-<run-id>`             | `speedometer-release-<run-id>`                                                                  |
| Concurrency group                       | `play-app-plainoss-arruler`             | `play-app-plainoss-speedometer`                                                                 |
| Release notes read by the helpers       | `release-notes/en-US/internal.txt`      | `release-notes/en-US/default.txt`                                                               |
| Extra bundle checks                     | ARCore required, AR camera required     | no `INTERNET`, no `ACCESS_BACKGROUND_LOCATION`, a `location` foreground service                 |

The release helpers in `tools/release/` take `--app speedometer` or `RELEASE_APP=speedometer` (both workflows set it); without either they release AR Ruler as before. App identities live in `tools/release/release_apps.py`. PR CI also builds and verifies a Speedometer release bundle with a disposable key, so a change that adds the internet permission or background location fails before merge.

Every switch starts unset, which counts as off. Until `SPEEDOMETER_RELEASE_BUILD_ENABLED=true`, both jobs of the internal workflow are skipped, so merging creates no environment, needs no secrets and produces no failing runs. Run numbers still advance on skipped runs; that only leaves gaps in version codes.

Release notes: GPP uploads `default.txt` in all 21 languages for internal releases. Orphan-upload recovery and production promotion send only the English `default.txt` from the tested commit, as AR Ruler does. Write it for public users before merging. Check the translated notes in Console after the first production submission.

## One-time setup

Do these in order. Nothing is published before step 8.

### 1. Upload key

Generate a dedicated upload key under the ignored `.release/speedometer/` directory; do not reuse AR Ruler's key:

```bash
mkdir -m 700 -p .release/speedometer && cd .release/speedometer
keytool -genkeypair -keystore upload.jks -storetype PKCS12 -alias upload \
  -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=PlainOSS Speedometer upload'
keytool -exportcert -rfc -keystore upload.jks -alias upload > upload-certificate.pem
keytool -exportcert -keystore upload.jks -alias upload | shasum -a 256 | cut -d ' ' -f 1
chmod 600 upload.jks
```

The last command prints the upload certificate SHA-256 used below. **Back up `upload.jks`, its passwords and alias to your password manager.** GitHub secrets cannot be read back. With a PKCS12 keystore the key password equals the store password.

### 2. GitHub environments, secrets and variables

Create environment `speedometer-release`, restricted to branch `main`, with these secrets:

| Secret                           | Value                                                |
| -------------------------------- | ---------------------------------------------------- |
| `ANDROID_UPLOAD_KEYSTORE_BASE64` | `base64 -i .release/speedometer/upload.jks`          |
| `ANDROID_KEYSTORE_PASSWORD`      | Keystore password                                    |
| `ANDROID_KEY_ALIAS`              | `upload`                                             |
| `ANDROID_KEY_PASSWORD`           | Key password (same as the store password for PKCS12) |

And these environment variables:

| Variable                            | Value                                                                                                      |
| ----------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `ANDROID_UPLOAD_CERTIFICATE_SHA256` | Fingerprint from step 1                                                                                    |
| `GCP_WORKLOAD_IDENTITY_PROVIDER`    | `projects/590337448554/locations/global/workloadIdentityPools/github-speedometer/providers/github-actions` |
| `PLAY_SERVICE_ACCOUNT`              | `play-speedometer@plainoss-releases.iam.gserviceaccount.com`                                               |
| `PLAY_RELEASE_STATUS`               | `draft` (until step 8)                                                                                     |

Create environment `speedometer-production`, restricted to branch `main`, with no secrets and no required reviewer, and these variables:

| Variable                            | Value                                                                                                                 |
| ----------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| `ANDROID_UPLOAD_CERTIFICATE_SHA256` | Fingerprint from step 1                                                                                               |
| `GCP_WORKLOAD_IDENTITY_PROVIDER`    | `projects/590337448554/locations/global/workloadIdentityPools/github-speedometer-production/providers/github-actions` |
| `PLAY_SERVICE_ACCOUNT`              | `play-speedometer-production@plainoss-releases.iam.gserviceaccount.com`                                               |

Keep these values in the environments, not as repository variables: a repository-level `PLAY_SERVICE_ACCOUNT` would also be visible to AR Ruler's jobs. Repository variables: leave `SPEEDOMETER_RELEASE_BUILD_ENABLED`, `SPEEDOMETER_PLAY_INTERNAL_ENABLED` and `SPEEDOMETER_PLAY_PRODUCTION_ENABLED` unset for now. Optionally set `SPEEDOMETER_VERSION_CODE_OFFSET`; the default `100000` makes run _n_ version code `100000 + n` and name `0.1.<n>`. Do not change the offset after the first upload.

### 3. Google Cloud identities

No service-account key is created. Each workflow gets its own pool, so neither AR Ruler's nor the other Speedometer workflow's tokens can impersonate these accounts:

```bash
project=plainoss-releases; number=590337448554
for kind in internal production; do
  if [[ $kind == internal ]]; then
    pool=github-speedometer; account=play-speedometer
    environment=speedometer-release; workflow=publish-speedometer-internal.yml
    events="['push', 'workflow_dispatch']"
  else
    pool=github-speedometer-production; account=play-speedometer-production
    environment=speedometer-production; workflow=publish-speedometer-production.yml
    events="['workflow_dispatch']"
  fi
  gcloud iam workload-identity-pools create "$pool" --project="$project" --location=global \
    --display-name="Speedometer $kind"
  gcloud iam workload-identity-pools providers create-oidc github-actions --project="$project" \
    --location=global --workload-identity-pool="$pool" \
    --issuer-uri=https://token.actions.githubusercontent.com \
    --attribute-mapping=google.subject=assertion.sub \
    --attribute-condition="assertion.repository_id == '1338224263' && assertion.repository_owner_id == '318181168' && assertion.ref == 'refs/heads/main' && assertion.environment == '$environment' && assertion.workflow_ref == 'plainoss/plainoss/.github/workflows/$workflow@refs/heads/main' && assertion.event_name in $events"
  gcloud iam service-accounts create "$account" --project="$project" \
    --display-name="Play Speedometer $kind publisher"
  gcloud iam service-accounts add-iam-policy-binding "$account@$project.iam.gserviceaccount.com" \
    --project="$project" --role=roles/iam.workloadIdentityUser \
    --member="principalSet://iam.googleapis.com/projects/$number/locations/global/workloadIdentityPools/$pool/*"
done
```

The service accounts need no Google Cloud roles beyond this binding; their Play access is granted in Play Console (step 5).

### 4. Create the app in Play Console

In the `schibum` developer account (ID `4770520382078237373`):

1. **Create app**: name `Speedometer`, default language English (United States), **App**, **Free**. Accept the declarations yourself.
2. Copy the new app's ID from the dashboard URL and replace the `console` link for `speedometer` in `tools/release/release_apps.py` with `.../app/<app-id>/publishing`. Until then the production summary links to the app list.
3. **Test and release → Testing → Internal testing → Testers**: create a list `Speedometer internal` and add testers deliberately.

The package name is fixed by the first uploaded bundle (`app.plainoss.speedometer`).

### 5. Play permissions for the service accounts

In **Users and permissions → Invite new users**, scoped to **Speedometer only** (app permissions, not account permissions):

- `play-speedometer@plainoss-releases.iam.gserviceaccount.com`: **View app information (read-only)** and **Release apps to testing tracks**.
- `play-speedometer-production@plainoss-releases.iam.gserviceaccount.com`: **View app information (read-only)** and **Release to production, exclude devices, and use Play App Signing**.

Do not grant account-wide, admin, finance, store-listing or other-app permissions.

### 6. First signed build and manual upload

1. Merge this pipeline. Set repository variable `SPEEDOMETER_RELEASE_BUILD_ENABLED=true` and dispatch **Speedometer Internal Release** on `main`. The build job signs and verifies the bundle; publishing is skipped.
2. Download `speedometer-release-<run-id>` and check `release.json`, `SHA256SUMS` and `verification.txt`.
3. In Console, create an internal release, enable **Play App Signing** with a Google-generated app-signing key, and upload that exact AAB. Add the English release notes from `default.txt` and roll out to `Speedometer internal`.
4. Install from the opt-in link on a physical phone. A debug install does not prove the Play build installs.

### 7. Store listing and declarations

Complete the store listing (text and graphics are in `apps/speedometer-mobile/androidApp/src/main/play/`; GPP does not upload listings from CI) and every declaration in [Play Console declarations](#play-console-declarations) below.

### 8. Enable internal publishing

Set `PLAY_RELEASE_STATUS=completed` in `speedometer-release`, then repository variable `SPEEDOMETER_PLAY_INTERNAL_ENABLED=true`. Dispatch the workflow again; it publishes the next version to internal testing. Re-run that same run once to exercise the no-op retry, and test an upgrade from the manually uploaded version.

### 9. Production

Follow [Publish to production](android-releases.md#publish-to-production-one-device-check-one-button) with the Speedometer workflow and the device checks in the [app README](../apps/speedometer-mobile/README.md#device-checks-before-a-release). Select production countries, keep managed publishing off, and do the first production release in Console as described in [First production release](android-releases.md#first-production-release). Then set `SPEEDOMETER_PLAY_PRODUCTION_ENABLED=true`; later releases use **Publish Speedometer to Production** with the tested version name or code.

To pause, set the matching repository variable back to `false` (or unset it). Recovery is the same as for AR Ruler.

## Play Console declarations

Answers below rest on these app facts, each enforced or visible in the source:

- The manifest requests no `android.permission.INTERNET`; release verification rejects a bundle that requests it, and the CI check runs on every PR. Without it the app cannot open a network socket.
- No account, ads, analytics, crash reporting, Firebase or Google Play services libraries, and no `AD_ID` permission.
- Location is read only while the app is visible, in picture-in-picture, or while the location foreground service runs for Float or a trip. `ACCESS_BACKGROUND_LOCATION` is never requested, and verification rejects it.
- Trips (summary and speed series, never coordinates), the odometer and settings are stored in private app storage with backup and device transfer disabled.

Privacy policy URL: `https://github.com/plainoss/plainoss/blob/main/docs/speedometer-privacy.md` (this repository's [policy](speedometer-privacy.md)). Contact email: `help@plainoss.app`. Website: `https://github.com/plainoss/plainoss` (from `play/contact-*.txt`). No phone number.

### Data safety

- **Does your app collect or share any of the required user data types?** **No.**
- Reasoning: Play defines _collected_ as data transmitted off the device, and _shared_ as data transferred to a third party. Data that is processed only on the device and never sent off it does not need to be disclosed. Speedometer uses precise location, but only on the device to compute speed and distance; it has no internet permission, so neither the app nor any bundled library can transmit it. Trip files stay in private storage and are excluded from backup.
- Because nothing is collected, the encryption-in-transit and data-deletion questions do not apply, and the app has no accounts, so there is no account-deletion URL. If the form still asks, answer that users can delete trips in the app or remove all data by clearing storage or uninstalling.
- Google Play and Android may process data independently (installs, updates); that is not the app's collection.

Re-check this answer whenever a dependency is added: a library that adds `INTERNET` fails release verification, and the answer would need to change.

### Foreground service: `FOREGROUND_SERVICE_LOCATION`

**App content → Foreground service permissions.** Declare `FOREGROUND_SERVICE_LOCATION` for `TripService` (`android:foregroundServiceType="location"`). Select the task closest to the description below, or **Other** if none fits, and paste:

> Speedometer shows the user's GPS speed. The location foreground service runs only after the user starts one of two features from the visible app: (1) recording a trip (the user taps Start trip, or turns on "Record trips automatically", which starts a trip when the user moves while the app is open), and (2) Float, a small speed display the user places over other apps such as navigation. Both are used while driving, cycling or travelling with the phone in a holder, usually with a navigation app in front or the screen off, so the app itself is not visible. Location must keep updating so the floating speed stays correct, the speed alert can warn the user, and the trip distance and speed chart have no gaps. The app does not request background location; without this service, speed and trip recording would stop as soon as the user switches to their navigation app. A persistent notification shows "Recording trip", "Trip paused" or "Float is running" with the current speed, the speed limit if set and the trip distance, and offers Stop and Open app buttons. Stopping the trip, closing Float or tapping Stop ends the service and GPS. After 30 minutes paused without Float, the service ends itself and notifies the user.

**Impact if the task is deferred or interrupted:** the floating speed freezes or disappears, the speed alert stops warning the user, and the trip loses distance and time, so the recorded trip is wrong. The task must start immediately when the user asks and cannot be scheduled for later.

**Video.** The declaration needs a link to a short video. The coordinator is recording it to `apps/speedometer-mobile/tools/store-artwork/fgs-declaration.mp4`; upload it as an unlisted YouTube video (or another link Google can open without signing in) and paste the URL. Shot list, about 60–90 s, with the status bar visible, on a real drive (phone in a holder, recorded by a passenger) or on an emulator fed by `apps/speedometer-mobile/tools/drive_sim.py`:

1. Open Speedometer from the launcher; grant precise location. The live speed is visible and changing.
2. Tap **Start trip**. Pull down the notification shade: the "Recording trip" notification shows speed and trip distance with Stop and Open app.
3. Press Home and open a navigation app. Pull down the shade again: the notification's speed and distance keep updating while Speedometer is not visible.
4. Return to Speedometer: the trip distance and chart continued.
5. Tap **Float**, accept the explanation and grant "Display over other apps". Float appears over the navigation app; the notification reads "Float is running".
6. Drag Float to the close target: Float disappears. Tap **Stop** in the notification: the notification disappears and the location indicator in the status bar turns off.

### Other permissions

None of these has a Play Console declaration form today; keep the text ready for review questions and for the listing's permissions section.

- **`SYSTEM_ALERT_WINDOW` (Float):** "Optional, used only for Float, a small speed display drawn over other apps such as navigation, which the user starts from the app and can close at any time. Float only draws its own view; it cannot read the screen or other apps. If the user declines, the app offers picture-in-picture instead." The app explains the permission before opening Android's settings screen.
- **`POST_NOTIFICATIONS` (Android 13+):** "Shows the required foreground-service notification while a trip or Float runs, with Stop and Open app, and one notice when a long-paused trip ends itself. No promotional notifications."
- **`VIBRATE`:** "One short vibration when the user's speed goes over the speed alert limit they set."
- **`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`:** "GPS speed, distance, altitude and heading, computed on the device. Approximate-only location is too coarse for speed, so the app asks for precise location."

### Content rating (IARC questionnaire)

- Category: **All other app types** (utility, not a game, not social or news).
- Violence, fear, sexuality, nudity, profanity or crude humour, drugs, alcohol, tobacco: **No**.
- Gambling or simulated gambling: **No**.
- Can users interact or exchange content with other users? **No.** User-generated content: **No.**
- Does the app share the user's current physical location with other users? **No** (location never leaves the device).
- Digital goods or purchases: **No.** Unrestricted internet or web browsing: **No.**
- Expected result: lowest rating in every region (for example ESRB Everyone, PEGI 3, USK 0).

### Target audience and content

- **Target age groups: 13–15, 16–17 and 18 and over.** Speedometer is a general utility for drivers, but equally for cyclists, runners, sailors and passengers, so limiting it to adults would misdescribe the audience. It is not designed for children, has no child-oriented content or design, and excluding under-13s keeps it outside the Designed for Families programme. With no data collection, ads or social features, there are no teen-specific risks to declare. 18+ only is also defensible if Google questions the driving context.
- **Could the store listing unintentionally appeal to children?** No.
- **Ads:** **No, my app does not contain ads.**
- **Advertising ID:** the app does not use it (no `AD_ID` permission, no ads or analytics SDK).
- **App access:** all functionality is available without special access; no login. Reviewers need GPS reception or a mock location to see a non-zero speed.
- **Government app:** No. **Financial features:** None. **Health:** None. **News app:** No.

### Category and tags

**Category: Maps & Navigation** (recommended over Auto & Vehicles). The app is a GPS tool that works on foot, by bike, by boat or as a passenger, not only in a car, and its main use, Float, runs alongside navigation apps. Auto & Vehicles is centred on car ownership, maintenance and vehicle data, which the app does not cover. Add tags such as speedometer, GPS, travel and navigation-related tools where Console offers them.

### Driving safety

The listing ends with a safety paragraph; keep it. For declarations and review questions:

- No interaction is required while driving: set up Float, HUD and the speed alert before you start; a trip can start and pause by itself.
- The live screen, Float and HUD are glanceable: large digits, high contrast and colour change over the limit. Alerts are a single vibration and a chime at most every 30 s, with no repeated or full-screen interruptions.
- GPS speed can differ from the vehicle's speedometer and drop out in tunnels; the app shows "Searching" rather than a guessed value. Users must follow posted limits and keep their eyes on the road.
- The app does not dispense speed-camera or police-location information.
