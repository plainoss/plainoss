#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
test_class="app.plainoss.arruler.ui.StoreArtworkCaptureTest"
test_source="$root/apps/ar-ruler-mobile/androidApp/src/androidTest/kotlin/app/plainoss/arruler/ui/StoreArtworkCaptureTest.kt"

if [[ ! -f "$test_source" ]]; then
  cat >&2 <<EOF
Error: $test_class is not present at:
  ${test_source#"$root/"}

StoreArtworkCaptureTest was removed when AR Ruler's legacy Compose Multiplatform
:ui module was retired in favor of pure Jetpack Compose M3.

Committed native source captures remain in tools/store-artwork/screenshots/native/
and can still be exported with:
  python3 tools/store-artwork/render.py

To recapture from an emulator, restore $test_class (with -e storeArtwork true
support) under apps/ar-ruler-mobile/androidApp/src/androidTest/ and re-run.
EOF
  exit 1
fi

: "${JAVA_HOME:?Set JAVA_HOME to JDK 17 or 21}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${ANDROID_SERIAL:?Select an emulator using ANDROID_SERIAL (for example emulator-5554)}"
adb="$ANDROID_HOME/platform-tools/adb"
[[ "$("$adb" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || {
  echo 'Store-artwork fixtures run only on an emulator.' >&2
  exit 1
}
(
  cd "$root/apps/ar-ruler-mobile"
  ./gradlew --no-configuration-cache :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest
)
"$adb" install -r "$root/apps/ar-ruler-mobile/androidApp/build/outputs/apk/debug/androidApp-debug.apk"
"$adb" install -r "$root/apps/ar-ruler-mobile/androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk"
result="$("$adb" shell am instrument -w \
  -e class "$test_class" -e storeArtwork true \
  app.plainoss.arruler.debug.test/androidx.test.runner.AndroidJUnitRunner)"
printf '%s\n' "$result"
[[ "$result" == *'OK (1 test)'* ]] || exit 1
mkdir -p "$root/tools/store-artwork/screenshots/native"
"$adb" pull /sdcard/Android/data/app.plainoss.arruler.debug/files/store-artwork/. \
  "$root/tools/store-artwork/screenshots/native/"
