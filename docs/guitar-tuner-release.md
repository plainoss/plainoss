# Plain Tuner Android release

Application: `app.plainoss.tuner`; debug installs use `.debug`. Native project: `apps/guitar-tuner-mobile`. Release tooling is shared with AR Ruler (`tools/release/`, see [android-releases.md](android-releases.md)); `RELEASE_APP=guitar-tuner` selects this app in `tools/release/apps.py`.

## What is ready

- **Signed bundle 1.0.0 (code 100001)**, built and verified by `tools/release/build.sh` under ignored `.release/guitar-tuner/bundles/1.0.0-100001/`: `androidApp-release.aab`, `release.json`, `SHA256SUMS`, `verification.txt`. The verification covers the upload signature and certificate, the manifest (package, versions, SDK levels, not debuggable), the only permission being `RECORD_AUDIO` (no internet), and 16 KB page alignment.
- **Upload key** under `.release/guitar-tuner/`: `upload.jks`, `signing.json` (passwords), `upload-certificate.pem`, `upload-certificate.sha256`. **Back up `upload.jks` and `signing.json` to your password manager before deleting this checkout.** Play App Signing keeps the separate app-signing key; the upload key can be reset through Play support if lost, but not quickly.
- **Listing** in 23 Play locales (English and 20 languages) under `androidApp/src/main/play/listings/`, release notes under `release-notes/<locale>/default.txt`, and graphics: icon, feature graphic and six phone screenshots per locale. The screenshots are real renders of the app driven by synthetic strings through its pitch engine (`StoreScreenshotTest`), captioned by `apps/guitar-tuner-mobile/tools/store-artwork/tuner-cards.py`.
- **Privacy policy:** <https://github.com/plainoss/plainoss/blob/main/docs/guitar-tuner-privacy.md> (live after merge).
- **Upload script:** `tools/release/upload-listing.py` pushes all listings and graphics, and optionally the first bundle as a draft internal release, in one Play edit.
- **CI:** `verify-guitar-tuner` also builds and verifies a release bundle with a disposable key on every PR. `publish-guitar-tuner-internal.yml` and `publish-guitar-tuner-production.yml` call the shared `android-internal.yml` and `android-production.yml` pipelines; they stay paused until `GUITAR_TUNER_RELEASE_BUILD_ENABLED` and the switches below are set.

Rebuild the bundle (for example after a fix) with:

```bash
D=.release/guitar-tuner
eval "$(python3 -c "import json,shlex;[print(f'export {k}={shlex.quote(v)}') for k,v in json.load(open('$D/signing.json')).items()]")"
export RELEASE_APP=guitar-tuner ANDROID_VERSION_CODE=100001 ANDROID_VERSION_NAME=1.0.0 \
  ANDROID_UPLOAD_CERTIFICATE_SHA256=$(cat $D/upload-certificate.sha256) \
  JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home ANDROID_HOME=$HOME/Library/Android/sdk
bash tools/release/build.sh "$PWD/$D/bundles/$ANDROID_VERSION_NAME-$ANDROID_VERSION_CODE"
```

Each upload needs a higher version code than the last.

## Console: first public release

Play's API cannot create an app or answer policy declarations, so these steps happen in [Play Console](https://play.google.com/console/u/0/developers/4770520382078237373/app-list) (organisation account `schibum`, outside the 12-tester/14-day rule).

### 1. Create the app

**Create app**, then fill in:

- App name: `Plain Tuner: Guitar & Bass`
- Default language: English (United States)
- App or game: App
- Free or paid: Free

Then accept the developer policies and US export laws declarations yourself.

### 2. Give the upload script access (optional, saves the manual listing work)

**Users and permissions → Invite new users** with the service account that `~/.plainoss-keys/play-sun-tracker.json` belongs to (`play-sun-tracker@plainoss-releases.iam.gserviceaccount.com`). Scope it to **Plain Tuner only**, with:

- View app information
- Manage store presence
- Release apps to testing tracks

Then run:

```bash
RELEASE_APP=guitar-tuner python3 tools/release/upload-listing.py --key ~/.plainoss-keys/play-sun-tracker.json \
  --bundle .release/guitar-tuner/bundles/1.0.0-100001/androidApp-release.aab --dry-run
```

Drop `--dry-run` to commit. The script uploads the 23 listings with all graphics and the bundle as a draft internal release with release notes in every language. If you skip this step, upload the AAB in **Test and release → Internal testing → Create new release** and enter the listing in **Grow users → Store presence → Main store listing**. Either way, Play asks you to **enable Play App Signing** with a Google-generated key when the first bundle arrives: accept that.

### 3. App content (Policy and programs → App content)

| Declaration        | Answer                                                                                                                                                                                                                                                                                                                                               |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Privacy policy     | `https://github.com/plainoss/plainoss/blob/main/docs/guitar-tuner-privacy.md`                                                                                                                                                                                                                                                                        |
| App access         | All functionality is available without special access                                                                                                                                                                                                                                                                                                |
| Ads                | No, the app does not contain ads                                                                                                                                                                                                                                                                                                                     |
| Content rating     | Category "All other app types". Answer No to every question (no violence, sexuality, language, controlled substances, gambling, user interaction or sharing, location sharing, digital purchases). Expected result: rated for everyone (IARC 3+/Everyone).                                                                                           |
| Target audience    | 13–15, 16–17 and 18+. Not designed for children: Families policy does not apply, and the app has no ads or data collection either way.                                                                                                                                                                                                               |
| Data safety        | "Does your app collect or share any of the required user data types?" **No**. Microphone audio is analysed on the device in real time, never stored or transmitted, and the app has no internet permission, so it is neither collected nor shared under Play's definitions. Encryption in transit: not applicable. Deletion request: not applicable. |
| Advertising ID     | No (the merged manifest has no `AD_ID` permission)                                                                                                                                                                                                                                                                                                   |
| Government app     | No                                                                                                                                                                                                                                                                                                                                                   |
| Financial features | None                                                                                                                                                                                                                                                                                                                                                 |
| Health             | None                                                                                                                                                                                                                                                                                                                                                 |
| News app           | No                                                                                                                                                                                                                                                                                                                                                   |

### 4. Store settings

- **App category:** Music & Audio. Tags: Tuner, Music.
- **Contact details:** email `help@plainoss.app`, website `https://github.com/plainoss/plainoss`.
- **Generative AI declaration (if asked):** the screenshot captions and listing translations were drafted with AI assistance, as for AR Ruler.

### 5. Internal test on a phone

Roll out the internal release to the internal testers list (create `Plain Tuner internal` with your own account) and install from the opt-in link on the Pixel. A local or debug install does not prove the Play build installs. Check:

- every guitar string locks in Auto and in Pick mode;
- the low B and E of a bass tune;
- Drop D shows the "loosen" warning when the low string is too high;
- reference tones play;
- refusing and then allowing the microphone works.

### 6. Production

**Test and release → Production → Countries/regions:** add all countries. **Create new release**, choose the same bundle from the library (do not rebuild), keep the release notes, **Review release → Start rollout to production**. Keep managed publishing off. Google's review of a new app typically takes a few days.

## Automating later releases (optional)

Only needed if later versions should publish from CI on merge, the way AR Ruler does. It requires its own cloud identities, so each item needs its own go-ahead:

1. Create GitHub environments `guitar-tuner-release` (secrets `ANDROID_UPLOAD_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`; variables `ANDROID_UPLOAD_CERTIFICATE_SHA256`, `GCP_WORKLOAD_IDENTITY_PROVIDER`, `PLAY_SERVICE_ACCOUNT`, `PLAY_RELEASE_STATUS=completed`) and `guitar-tuner-production` (the variables only), both restricted to `main`.
2. Create Plain Tuner service accounts and workload identity providers in `plainoss-releases`, pinned to the two tuner workflows exactly as described for AR Ruler, with Play permissions scoped to Plain Tuner only.
3. Set repository variables `TUNER_VERSION_CODE_OFFSET=100001` (CI builds start at 100002, above the manual 1.0.0 upload), then `GUITAR_TUNER_RELEASE_BUILD_ENABLED=true`, `TUNER_PLAY_INTERNAL_ENABLED=true` and `TUNER_PLAY_PRODUCTION_ENABLED=true`.

CI versions are `1.0.<run number>` with code `TUNER_VERSION_CODE_OFFSET + run number`. Publish to production by running **Publish Plain Tuner to Production** with the exact version name or code tested from internal.

## Deferred

Capo support (shift all targets by the capo fret) and a memory of the last steady reading for intonation work.
