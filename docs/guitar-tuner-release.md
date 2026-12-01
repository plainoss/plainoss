# Plain Tuner Android release

Application: `app.plainoss.tuner`; debug installs use `.debug`. Native project: `apps/guitar-tuner-mobile`.

## What the repository provides

- Release build: `./gradlew :androidApp:bundleRelease` (R8 shrinking and resource shrinking, about 4 MB AAB and 1.5 MB APK). Version code and name come from `ANDROID_VERSION_CODE` and `ANDROID_VERSION_NAME`; signing from `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`, checked before any release build.
- Store listing in English and 20 languages (22 Play locales; Spanish and Portuguese each have two variants) under `androidApp/src/main/play/`, checked by `tools/check_android_translations.py`.
- Icon, feature graphic and six phone screenshots under `listings/en-US/graphics/`. The screenshots are real renders of the app driven through its pitch engine by synthetic strings (`StoreScreenshotTest`), captioned by `tools/store-artwork/tuner-cards.py`. Declare the captions as AI-assisted in Console, as for AR Ruler.
- Privacy policy: [guitar-tuner-privacy.md](guitar-tuner-privacy.md).
- CI job `verify-guitar-tuner`: shared engine tests, UI flow tests, lint, debug and androidTest builds.

## Console steps before the first release

These need the maintainer's Play Console and are not automated.

1. Create the app **Plain Tuner** (`app.plainoss.tuner`), free, category Music & Audio, contact `help@plainoss.app`.
2. Generate an upload key under ignored `.release/guitar-tuner/` and back it up, as described for AR Ruler in [android-releases.md](android-releases.md). Enable Play App Signing.
3. App content declarations:
   - **Data safety:** no data collected or shared. Microphone audio is processed on the device only and never stored or transmitted, and the app has no internet permission.
   - **Advertising ID:** No (the merged manifest declares no `AD_ID` permission).
   - **Ads:** No. **Target audience:** 13 and over (general audience). **Content rating:** questionnaire with no objectionable content.
   - **Privacy policy URL:** the published `docs/guitar-tuner-privacy.md`.
4. Upload the listing text and graphics (Gradle Play Publisher can push them once a service account has store-listing access for this app only).
5. Upload a signed AAB to the internal track and install it from Play on a physical phone. Tune a real guitar and a bass: all strings lock, Drop D shows the "loosen" warning, reference tones play, and permission refusal and recovery work.
6. Promote to production when the internal build checks out.

Deferred after the first release: capo support (shift all targets by the capo fret), a memory of the last steady reading for intonation, and the recorded-noise benchmark run on a larger set of real rooms.

To automate internal and production publishing, copy `publish-ar-ruler-internal.yml` and `publish-ar-ruler-production.yml` with a dedicated service account scoped to this app only.
