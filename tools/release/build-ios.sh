#!/usr/bin/env bash
# Builds, signs and verifies an App Store .ipa for RELEASE_APP. See docs/ios-releases.md.
#
#   bash tools/release/build-ios.sh <out-dir>
#
# Environment: RELEASE_APP, IOS_VERSION, IOS_BUILD_NUMBER, and for signing ASC_KEY_ID,
# ASC_ISSUER_ID, ASC_KEY_PATH (an App Store Connect API key .p8 with the Admin role) and
# APPLE_TEAM_ID. Writes <Scheme>.ipa, release.json, SHA256SUMS and, when Xcode produced them,
# <Scheme>-dSYMs.zip.
#
# BUILD_IOS_UNSIGNED=1 runs the tests and archives with code signing off, then checks the
# unsigned app's identity, version and frameworks. It needs no credentials and writes no release
# artifact (no release.json or SHA256SUMS), so its output can never be published.
set -euo pipefail

verify_ios_app() {
  local app="$1"
  local bundle_id="$2"
  local ios_version="$3"
  local ios_build_number="$4"
  local embedded_frameworks_raw="$5"
  local embedded_extensions_raw="$6"
  local unsigned="$7"
  local apple_team_id="$8"
  local work="$9"

  local plist="$app/Info.plist"
  info() { /usr/libexec/PlistBuddy -c "Print :$1" "$plist" 2>/dev/null || true; }
  fail() { echo "ipa check failed: $*" >&2; exit 1; }
  [[ "$(info CFBundleIdentifier)" == "$bundle_id" ]] || fail "bundle ID $(info CFBundleIdentifier), expected $bundle_id"
  [[ "$(info CFBundleShortVersionString)" == "$ios_version" ]] || fail "version $(info CFBundleShortVersionString), expected $ios_version"
  [[ "$(info CFBundleVersion)" == "$ios_build_number" ]] || fail "build $(info CFBundleVersion), expected $ios_build_number"
  [[ "$(info ITSAppUsesNonExemptEncryption)" == false ]] || fail "ITSAppUsesNonExemptEncryption must be false"
  local executable="$app/$(info CFBundleExecutable)"
  [[ "$(lipo -archs "$executable")" == arm64 ]] || fail "executable is not arm64-only: $(lipo -archs "$executable")"
  # The shared Kotlin engine is a static framework linked into the executable; the Swift runtime
  # ships with iOS 16+. Only frameworks in apps.py embeddedFrameworks and extensions in
  # embeddedExtensions may be embedded.
  local allowed_frameworks=()
  local allowed_extensions=()
  if [[ -n "$embedded_frameworks_raw" ]]; then
    read -r -a allowed_frameworks <<< "$embedded_frameworks_raw"
  fi
  if [[ -n "$embedded_extensions_raw" ]]; then
    read -r -a allowed_extensions <<< "$embedded_extensions_raw"
  fi
  local embedded
  embedded="$(cd "$app" && find Frameworks PlugIns Extensions Watch -mindepth 1 -maxdepth 1 2>/dev/null | sort || true)"
  local expected_items=()
  if (( ${#allowed_frameworks[@]} )); then
    local fw
    for fw in "${allowed_frameworks[@]}"; do
      [[ -d "$app/Frameworks/$fw" ]] || fail "missing expected embedded framework: Frameworks/$fw"
      expected_items+=("Frameworks/$fw")
    done
  fi
  if (( ${#allowed_extensions[@]} )); then
    local ext
    for ext in "${allowed_extensions[@]}"; do
      [[ -d "$app/PlugIns/$ext" ]] || fail "missing expected embedded extension: PlugIns/$ext"
      expected_items+=("PlugIns/$ext")
    done
  fi
  local expected_embedded=""
  if (( ${#expected_items[@]} )); then
    expected_embedded="$(printf '%s\n' "${expected_items[@]}" | sort)"
  fi
  [[ "$embedded" == "$expected_embedded" ]] || fail "unexpected embedded code: $embedded (expected: ${expected_embedded:-none})"

  shopt -s nullglob
  local appex_bundles=("$app"/PlugIns/*.appex)
  shopt -u nullglob
  local appex
  for appex in "${appex_bundles[@]}"; do
    local ext_rel="${appex#"$app"/}"
    local ext_plist="$appex/Info.plist"
    [[ -f "$ext_plist" ]] || fail "missing Info.plist in extension: $ext_rel"
    local ext_exe_name
    ext_exe_name="$(/usr/libexec/PlistBuddy -c "Print :CFBundleExecutable" "$ext_plist" 2>/dev/null || true)"
    [[ -n "$ext_exe_name" && -f "$appex/$ext_exe_name" ]] || fail "missing executable in extension: $ext_rel"
    [[ "$(lipo -archs "$appex/$ext_exe_name")" == arm64 ]] ||
      fail "extension executable is not arm64-only: $ext_rel ($(lipo -archs "$appex/$ext_exe_name"))"
    if [[ -z "$unsigned" ]]; then
      codesign --verify --deep --strict "$appex" || fail "extension signature does not verify: $ext_rel"
      local ext_sig
      ext_sig="$(codesign -dv --verbose=4 "$appex" 2>&1)"
      grep -qE '^Authority=(Apple|iPhone) Distribution' <<< "$ext_sig" || fail "extension not signed for distribution: $ext_rel"
      grep -qx "TeamIdentifier=$apple_team_id" <<< "$ext_sig" || fail "extension signed by another team: $ext_rel"
      codesign -d --entitlements - --xml "$appex" 2> /dev/null > "$work/ext-entitlements.plist"
      [[ "$(/usr/libexec/PlistBuddy -c 'Print :get-task-allow' "$work/ext-entitlements.plist" 2>/dev/null || echo false)" == false ]] ||
        fail "get-task-allow is set on extension: $ext_rel"
    fi
  done

  if [[ -z "$unsigned" ]]; then
    codesign --verify --deep --strict "$app" || fail "signature does not verify"
    local signature
    signature="$(codesign -dv --verbose=4 "$app" 2>&1)"
    grep -qE '^Authority=(Apple|iPhone) Distribution' <<< "$signature" || fail "not signed for distribution"
    grep -qx "TeamIdentifier=$apple_team_id" <<< "$signature" || fail "signed by another team"
    [[ -f "$app/embedded.mobileprovision" ]] || fail "no provisioning profile"
    security cms -D -i "$app/embedded.mobileprovision" > "$work/profile.plist" 2>/dev/null
    ! /usr/libexec/PlistBuddy -c 'Print :ProvisionedDevices' "$work/profile.plist" > /dev/null 2>&1 ||
      fail "the profile lists devices, so it is not an App Store profile"
    codesign -d --entitlements - --xml "$app" 2> /dev/null > "$work/entitlements.plist"
    [[ "$(/usr/libexec/PlistBuddy -c 'Print :get-task-allow' "$work/entitlements.plist" 2>/dev/null || echo false)" == false ]] ||
      fail "get-task-allow is set, so this is a development build"
  fi
}

main() {
root="$(cd "$(dirname "$0")/../.." && pwd)"
output="${1:?Usage: bash tools/release/build-ios.sh /absolute/output/directory}"
unsigned="${BUILD_IOS_UNSIGNED:-}"
: "${RELEASE_APP:?Set RELEASE_APP}"
: "${IOS_VERSION:?Set IOS_VERSION (CFBundleShortVersionString, for example 1.0.7)}"
: "${IOS_BUILD_NUMBER:?Set IOS_BUILD_NUMBER (CFBundleVersion, for example 7)}"
[[ "$IOS_VERSION" =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || { echo "Invalid IOS_VERSION $IOS_VERSION" >&2; exit 1; }
[[ "$IOS_BUILD_NUMBER" =~ ^[1-9][0-9]{0,8}$ ]] || { echo "Invalid IOS_BUILD_NUMBER $IOS_BUILD_NUMBER" >&2; exit 1; }
if [[ -z "$unsigned" ]]; then
  : "${ASC_KEY_ID:?Set ASC_KEY_ID}"
  : "${ASC_ISSUER_ID:?Set ASC_ISSUER_ID}"
  : "${ASC_KEY_PATH:?Set ASC_KEY_PATH to the App Store Connect API key (.p8)}"
  : "${APPLE_TEAM_ID:?Set APPLE_TEAM_ID}"
  [[ -f "$ASC_KEY_PATH" ]] || { echo "ASC_KEY_PATH does not point to a file" >&2; exit 1; }
  [[ "$APPLE_TEAM_ID" =~ ^[A-Z0-9]{10}$ ]] || { echo "APPLE_TEAM_ID must be the 10-character team ID" >&2; exit 1; }
fi

field() { python3 "$root/tools/release/apps.py" --ios "$1"; }
bundle_id="$(field bundleId)"
project="$root/$(field project)"
xcode_project="$project/$(field xcodeProject)"  # relative to the app's project directory
scheme="$(field scheme)"
needs_xcodegen="$(field needsXcodegen)"
pre_build_script="$(field preBuildScript)"
gradle_flags_raw="$(field gradleFlags)"
embedded_frameworks_raw="$(field embeddedFrameworks)"
embedded_extensions_raw="$(field embeddedExtensions)"
[[ -d "$project" ]] || { echo "Missing $project" >&2; exit 1; }
ios_dir="$(dirname "$xcode_project")"

if [[ -n "$pre_build_script" ]]; then
  [[ -f "$project/$pre_build_script" ]] || { echo "Missing preBuildScript $project/$pre_build_script" >&2; exit 1; }
  bash "$project/$pre_build_script"
fi

if [[ "$needs_xcodegen" == true ]]; then
  [[ -f "$ios_dir/project.yml" ]] || { echo "Missing $ios_dir/project.yml for xcodegen" >&2; exit 1; }
  (cd "$ios_dir" && xcodegen generate --quiet)
fi

[[ -d "$xcode_project" ]] || { echo "Missing $xcode_project" >&2; exit 1; }

mkdir -p "$output"
output="$(cd "$output" && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/build-ios.XXXXXX")"
trap 'rm -rf "$work"' EXIT

# 1. The app's iOS tests on the simulator (shared Kotlin engine).
gradle_args=(--no-daemon --no-configuration-cache)
if [[ -n "$gradle_flags_raw" ]]; then
  read -r -a extra_gradle_flags <<< "$gradle_flags_raw"
  gradle_args+=("${extra_gradle_flags[@]}")
fi
ios_checks_raw="$(python3 -c 'import sys; sys.path.insert(0, "'"$root"'/tools/release"); import apps; print(apps.ios_current().get("iosGradleChecks", ""))')"
if [[ -n "$ios_checks_raw" ]]; then
  read -r -a ios_checks <<< "$ios_checks_raw"
else
  ios_checks=(:shared:iosSimulatorArm64Test)
fi
(cd "$project" && ./gradlew "${gradle_args[@]}" "${ios_checks[@]}")

# 2. Archive. Versions are build settings, so project.yml never changes per build.
settings=(MARKETING_VERSION="$IOS_VERSION" CURRENT_PROJECT_VERSION="$IOS_BUILD_NUMBER")
auth=()
if [[ -n "$unsigned" ]]; then
  settings+=(CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY= DEVELOPMENT_TEAM=)
else
  settings+=(DEVELOPMENT_TEAM="$APPLE_TEAM_ID" CODE_SIGN_STYLE=Automatic)
  auth=(-allowProvisioningUpdates -authenticationKeyPath "$ASC_KEY_PATH"
    -authenticationKeyID "$ASC_KEY_ID" -authenticationKeyIssuerID "$ASC_ISSUER_ID")
fi
archive="$work/$scheme.xcarchive"
explain_signing_failure() {
  if grep -qiE 'no signing certificate|no certificate|requires a development team|no account|no profiles for|provisioning profile|certificate.*(not found|missing)|unable to (log in|authenticate)' "$1"; then
    echo '::error::Xcode could not sign. Check that the App Store Connect API key has the Admin role,' \
      'that APPLE_TEAM_ID is its team and that the bundle ID is registered. If archive asks for an' \
      '"Apple Development" certificate, add the optional APPLE_DEV_CERT_P12 and APPLE_DEV_CERT_PASSWORD' \
      'secrets (docs/ios-releases.md, "Signing").' >&2
  fi
}
if ! xcodebuild archive -project "$xcode_project" -scheme "$scheme" -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$archive" -packageAuthorizationProvider netrc \
  ${auth[@]+"${auth[@]}"} "${settings[@]}" > "$work/archive.log" 2>&1; then
  tail -n 80 "$work/archive.log" >&2
  explain_signing_failure "$work/archive.log"
  exit 1
fi
grep -E '^\*\* ARCHIVE SUCCEEDED \*\*' "$work/archive.log"

# 3. Export the .ipa. Xcode re-signs it for App Store distribution with the cloud-managed certificate.
if [[ -n "$unsigned" ]]; then
  # Package the unsigned app the way an export would, only to check its contents below.
  mkdir -p "$work/export/Payload"
  cp -R "$archive/Products/Applications/"*.app "$work/export/Payload/"
  (cd "$work/export" && zip -qry "$scheme.ipa" Payload && rm -rf Payload)
else
  export_options="$work/ExportOptions.plist"
  cp "$ios_dir/ExportOptions.plist" "$export_options"
  plutil -replace teamID -string "$APPLE_TEAM_ID" "$export_options"
  if ! xcodebuild -exportArchive -archivePath "$archive" -exportPath "$work/export" \
    -exportOptionsPlist "$export_options" ${auth[@]+"${auth[@]}"} > "$work/export.log" 2>&1; then
    tail -n 80 "$work/export.log" >&2
    explain_signing_failure "$work/export.log"
    exit 1
  fi
fi
ipa="$work/export/$scheme.ipa"
if [[ ! -f "$ipa" ]]; then
  ipas=("$work/export"/*.ipa)
  if (( ${#ipas[@]} == 1 )) && [[ -f "${ipas[0]}" ]]; then
    ipa="${ipas[0]}"
  else
    echo "Export did not produce $scheme.ipa (or unique .ipa):" >&2
    ls -la "$work/export" >&2
    exit 1
  fi
fi
if [[ -n "${IOS_KEEP_ARCHIVE_DIR:-}" ]]; then
  mkdir -p "$IOS_KEEP_ARCHIVE_DIR"
  rm -rf "$IOS_KEEP_ARCHIVE_DIR/$scheme.xcarchive"
  cp -R "$archive" "$IOS_KEEP_ARCHIVE_DIR/$scheme.xcarchive"
fi

# 4. Verify what will be uploaded, from the .ipa itself.
check="$work/check"
mkdir -p "$check"
unzip -q "$ipa" -d "$check"
apps=("$check"/Payload/*.app)
[[ ${#apps[@]} == 1 && -d "${apps[0]}" ]] || { echo "Expected exactly one app in the ipa" >&2; exit 1; }
app="${apps[0]}"
verify_ios_app "$app" "$bundle_id" "$IOS_VERSION" "$IOS_BUILD_NUMBER" \
  "$embedded_frameworks_raw" "$embedded_extensions_raw" "$unsigned" "${APPLE_TEAM_ID:-}" "$work"
echo "Verified $bundle_id $IOS_VERSION ($IOS_BUILD_NUMBER)${unsigned:+, unsigned}"

if [[ -n "$unsigned" ]]; then
  echo "BUILD_IOS_UNSIGNED: tests, archive and ipa contents passed; signing, export and the release artifact were skipped."
  exit 0
fi

# 5. The release artifact.
cp "$ipa" "$output/$scheme.ipa"
artifacts=("$scheme.ipa")
if compgen -G "$archive/dSYMs/*.dSYM" > /dev/null; then
  (cd "$archive" && ditto -c -k --keepParent dSYMs "$output/$scheme-dSYMs.zip")
  artifacts+=("$scheme-dSYMs.zip")
fi
sha256="$(shasum -a 256 "$output/$scheme.ipa" | cut -d ' ' -f 1)"
python3 - "$output/release.json" <<PY
import json, sys
json.dump({
    "app": "$RELEASE_APP",
    "bundleId": "$bundle_id",
    "version": "$IOS_VERSION",
    "buildNumber": "$IOS_BUILD_NUMBER",
    "commit": "$(git -C "$root" rev-parse HEAD)",
    "sha256": "$sha256",
    "ipa": "$scheme.ipa",
}, open(sys.argv[1], "w"), indent=2)
open(sys.argv[1], "a").write("\n")
PY
artifacts+=(release.json)
(cd "$output" && shasum -a 256 "${artifacts[@]}" > SHA256SUMS && shasum -a 256 --check SHA256SUMS)
cat "$output/release.json"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
