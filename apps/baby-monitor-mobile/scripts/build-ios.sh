#!/bin/bash
# Builds the iOS app for the simulator from the command line, and optionally installs and launches it.
#
#   scripts/build-ios.sh                         # Debug build for the iOS simulator (arm64)
#   scripts/build-ios.sh --run "iPhone 17"       # … then boot that simulator, install and launch
#   scripts/build-ios.sh --test "iPhone 17"      # run the XCTest platform tests on that simulator
#   CONFIGURATION=Release scripts/build-ios.sh   # Release (server: babymonitor.plainoss.app)
#
# Needs Xcode, XcodeGen (brew install xcodegen) and a JDK 17+ (the Gradle build of BabyMonitorKit runs as an
# Xcode build phase). The Debug app talks to http://localhost:8787 (`pnpm --filter baby-monitor-signal dev`);
# set BM_SERVER_URL=https://babymonitor.plainoss.app to use the deployed server instead.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IOS="$ROOT/iosApp"
CONFIGURATION="${CONFIGURATION:-Debug}"
DERIVED="$IOS/build/DerivedData"
ACTION="build"
DEVICE=""

while [ $# -gt 0 ]; do
  case "$1" in
    --run) ACTION="run"; DEVICE="${2:?simulator name or UDID}"; shift 2 ;;
    --test) ACTION="test"; DEVICE="${2:?simulator name or UDID}"; shift 2 ;;
    *) echo "unknown option $1" >&2; exit 2 ;;
  esac
done

if [ -z "${JAVA_HOME:-}" ] && [ -x /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java ]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
fi

"$IOS/scripts/fetch-tflite.sh"
(cd "$IOS" && xcodegen generate --quiet)

# The LiveKit WebRTC package is public: skip the Keychain credential lookup, which can block on a hidden prompt.
XCB=(xcodebuild -project "$IOS/BabyMonitor.xcodeproj" -scheme BabyMonitor -derivedDataPath "$DERIVED"
  -packageAuthorizationProvider netrc)

udid_for() {
  xcrun simctl list devices available -j | /usr/bin/python3 -c '
import json, sys
want = sys.argv[1]
devices = [d for runtime in json.load(sys.stdin)["devices"].values() for d in runtime]
match = [d for d in devices if d["udid"] == want] or [d for d in devices if d["name"] == want]
booted = [d for d in match if d["state"] == "Booted"]
print((booted or match or [{"udid": ""}])[0]["udid"])' "$1"
}

if [ "$ACTION" = "test" ]; then
  UDID="$(udid_for "$DEVICE")"
  [ -n "$UDID" ] || { echo "no simulator named $DEVICE" >&2; exit 1; }
  xcrun simctl privacy "$UDID" grant microphone app.plainoss.babymonitor >/dev/null 2>&1 || true
  "${XCB[@]}" -configuration Debug -destination "id=$UDID" test
  exit 0
fi

"${XCB[@]}" -configuration "$CONFIGURATION" -sdk iphonesimulator \
  -destination "generic/platform=iOS Simulator" ARCHS=arm64 ${BM_SERVER_URL:+BM_SERVER_URL=$BM_SERVER_URL} build

APP="$DERIVED/Build/Products/$CONFIGURATION-iphonesimulator/BabyMonitor.app"
echo "Built $APP"

if [ "$ACTION" = "run" ]; then
  UDID="$(udid_for "$DEVICE")"
  [ -n "$UDID" ] || { echo "no simulator named $DEVICE" >&2; exit 1; }
  xcrun simctl boot "$UDID" 2>/dev/null || true
  xcrun simctl bootstatus "$UDID" -b >/dev/null
  xcrun simctl install "$UDID" "$APP"
  xcrun simctl launch "$UDID" app.plainoss.babymonitor
fi
