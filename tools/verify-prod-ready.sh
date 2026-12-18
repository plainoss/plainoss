#!/usr/bin/env bash
# End-to-end 5-gate verification loop for a PlainOSS mobile app.
# Writes <project>/build/prod-ready-report.json with per-gate status.
#
# Usage: bash tools/verify-prod-ready.sh <app-or-path>
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
app_arg="${1:?Usage: bash tools/verify-prod-ready.sh <app-or-path>}"

if [[ -d "$app_arg" ]]; then
  project="$(cd "$app_arg" && pwd)"
  app_name="$(basename "$project" | sed 's/-mobile$//')"
else
  app_name="${app_arg%-mobile}"
  project="$root/apps/${app_name}-mobile"
fi
[[ -d "$project" ]] || { echo "Missing mobile project: $project" >&2; exit 1; }

export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/Users/manu/Library/Android/sdk}"

mkdir -p "$project/build"
report_path="$project/build/prod-ready-report.json"
gates_log="$(mktemp "${TMPDIR:-/tmp}/prod-ready-gates.XXXXXX")"
trap 'rm -f "$gates_log"' EXIT

overall_ok=true

run_gate() {
  local name="$1"
  shift
  local start_ts end_ts elapsed status=0
  start_ts="$(date +%s)"
  echo "==> Gate [$name]: $app_name"
  if "$@"; then
    status=0
  else
    status=$?
    overall_ok=false
  fi
  end_ts="$(date +%s)"
  elapsed=$((end_ts - start_ts))
  printf '%s\t%s\t%s\n' "$name" "$([[ $status -eq 0 ]] && echo true || echo false)" "$elapsed" >> "$gates_log"
  return "$status"
}

write_report() {
  python3 - "$app_name" "$project" "$overall_ok" "$gates_log" "$report_path" <<'PY'
import json, sys, datetime
app_name, project, overall_ok, gates_log, report_path = sys.argv[1:6]
gates = []
for line in open(gates_log, encoding="utf-8"):
    name, passed, secs = line.rstrip("\n").split("\t")
    gates.append({"gate": name, "passed": passed == "true", "durationSeconds": int(secs)})
doc = {
    "app": app_name,
    "project": project,
    "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
    "overallPassed": overall_ok == "true",
    "gates": gates,
}
with open(report_path, "w", encoding="utf-8") as fh:
    json.dump(doc, fh, indent=2)
    fh.write("\n")
print(f"Wrote {report_path}")
PY
}
trap 'write_report; rm -f "$gates_log"' EXIT

gate_1_i18n_and_listings() {
  if [[ -f "$project/i18n/en.json" ]]; then
    python3 "$root/tools/i18n/generate_strings.py" --check --app "$project"
  fi
  python3 "$root/tools/check_android_translations.py" "$project" --check-ios-lproj
  if python3 -c 'import sys; sys.path.insert(0, "'"$root"'/tools/release"); import apps; sys.exit(0 if "'"$app_name"'" in apps.IOS and apps.IOS["'"$app_name"'"].get("hasAppstoreListing", True) else 1)'; then
    python3 "$root/tools/release/asc-validate-listings.py" --app "$app_name"
  fi
}

gate_2_kmp_and_ios_compile() {
  local gradle_tasks=(:shared:jvmTest :shared:iosSimulatorArm64Test)
  local flags=()
  local raw_flags=""
  local pre_build_script=""
  if python3 -c 'import sys; sys.path.insert(0, "'"$root"'/tools/release"); import apps; sys.exit(0 if "'"$app_name"'" in apps.IOS else 1)'; then
    raw_flags="$(RELEASE_APP="$app_name" python3 "$root/tools/release/apps.py" --ios gradleFlags)"
    pre_build_script="$(RELEASE_APP="$app_name" python3 "$root/tools/release/apps.py" --ios preBuildScript)"
  fi
  if [[ -n "$raw_flags" ]]; then
    read -r -a flags <<< "$raw_flags"
  fi
  (cd "$project" && ./gradlew --no-daemon ${flags[@]+"${flags[@]}"} "${gradle_tasks[@]}")

  if [[ -n "$pre_build_script" ]]; then
    [[ -f "$project/$pre_build_script" ]] || { echo "Missing preBuildScript: $project/$pre_build_script" >&2; return 1; }
    (cd "$project" && bash "$pre_build_script")
  fi

  local ios_dir="$project/iosApp"
  if [[ -f "$ios_dir/project.yml" ]]; then
    (cd "$ios_dir" && xcodegen generate --quiet)
  fi
  local xcodeproj scheme
  xcodeproj="$(find "$ios_dir" -maxdepth 1 -name '*.xcodeproj' | head -n 1)"
  [[ -n "$xcodeproj" ]] || { echo "No .xcodeproj found in $ios_dir" >&2; return 1; }
  scheme="$(basename "$xcodeproj" .xcodeproj)"
  xcodebuild build -project "$xcodeproj" -scheme "$scheme" -configuration Debug \
    -destination 'generic/platform=iOS Simulator' ARCHS=arm64 CODE_SIGNING_ALLOWED=NO
}

gate_3_android_verify() {
  local tmp_ks=""
  if [[ -z "${ANDROID_KEYSTORE_PATH:-}" ]]; then
    tmp_ks="$(mktemp "${TMPDIR:-/tmp}/plainoss-verify-ks.XXXXXX")"
    rm -f "$tmp_ks"
    tmp_ks="${tmp_ks}.jks"
    export ANDROID_KEYSTORE_PATH="$tmp_ks"
    export ANDROID_KEYSTORE_PASSWORD="plainoss-ephemeral-verify"
    export ANDROID_KEY_PASSWORD="$ANDROID_KEYSTORE_PASSWORD"
    export ANDROID_KEY_ALIAS="verify"
    export ANDROID_VERSION_CODE="${ANDROID_VERSION_CODE:-1}"
    export ANDROID_VERSION_NAME="${ANDROID_VERSION_NAME:-0.1.0-verify}"
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$ANDROID_KEYSTORE_PATH" \
      -storetype JKS -alias "$ANDROID_KEY_ALIAS" -keyalg RSA -keysize 3072 \
      -validity 2 -dname 'CN=PlainOSS Local Verify' \
      -storepass:env ANDROID_KEYSTORE_PASSWORD -keypass:env ANDROID_KEY_PASSWORD >/dev/null 2>&1
  fi
  local tasks=(:shared:jvmTest :androidApp:testDebugUnitTest :androidApp:lintRelease :androidApp:bundleRelease)
  if grep -q 'plainoss.android.roborazzi' "$project/androidApp/build.gradle.kts" 2>/dev/null; then
    tasks+=(:androidApp:verifyRoborazziDebug)
  fi
  local status=0
  (cd "$project" && ./gradlew --no-daemon "${tasks[@]}" -x :androidApp:lintVitalRelease) || status=$?
  if [[ -n "$tmp_ks" ]]; then
    rm -f "$tmp_ks"
    unset ANDROID_KEYSTORE_PATH ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_PASSWORD ANDROID_KEY_ALIAS
  fi
  return "$status"
}

gate_4_ios_simulator_tests() {
  local ios_dir="$project/iosApp"
  local xcodeproj scheme
  xcodeproj="$(find "$ios_dir" -maxdepth 1 -name '*.xcodeproj' | head -n 1)"
  scheme="$(basename "$xcodeproj" .xcodeproj)"

  local sim_json iphone_id ipad_id
  sim_json="$(xcrun simctl list devices available -j)"
  read -r iphone_id ipad_id < <(python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
def pick(family, preferred):
    devs = [d for rt, ds in devices.items() if "SimRuntime.iOS" in rt for d in ds if family in d["name"]]
    pref = [d for d in devs if d["name"] == preferred] or devs
    return pref[0]["udid"] if pref else "-"
print(pick("iPhone", "iPhone 17 Pro Max"), pick("iPad", "iPad Pro 13-inch (M5)"))
' <<< "$sim_json")
  [[ "$iphone_id" == "-" ]] && iphone_id=""
  [[ "$ipad_id" == "-" ]] && ipad_id=""

  local snapshot_dir="$project/build/ios-snapshots"
  mkdir -p "$snapshot_dir"
  export TEST_RUNNER_PLAINOSS_SNAPSHOT_DIR="$snapshot_dir"

  local has_tests=false
  if xcodebuild -project "$xcodeproj" -list 2>/dev/null | grep -qE 'Tests$'; then
    has_tests=true
  fi
  if [[ "$has_tests" != true ]]; then
    echo "No XCTest target in $xcodeproj; skipping simulator test run."
    return 0
  fi
  if [[ -z "$iphone_id" && -z "$ipad_id" ]]; then
    echo "No available iOS simulator (iPhone or iPad) found via xcrun simctl." >&2
    return 1
  fi
  if [[ -n "$iphone_id" ]]; then
    xcodebuild test -project "$xcodeproj" -scheme "$scheme" \
      -destination "platform=iOS Simulator,id=$iphone_id" CODE_SIGNING_ALLOWED=NO
  fi
  if [[ -n "$ipad_id" ]]; then
    xcodebuild test -project "$xcodeproj" -scheme "$scheme" \
      -destination "platform=iOS Simulator,id=$ipad_id" CODE_SIGNING_ALLOWED=NO
  fi
}

gate_5_store_compliance() {
  python3 "$root/tools/release/check-store-compliance.py" "$app_name"
}

run_gate "i18n_and_listings" gate_1_i18n_and_listings
run_gate "kmp_and_ios_compile" gate_2_kmp_and_ios_compile
run_gate "android_verify" gate_3_android_verify
run_gate "ios_simulator_tests" gate_4_ios_simulator_tests
run_gate "store_compliance" gate_5_store_compliance
