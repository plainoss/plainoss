#!/bin/bash
# Xcode build phase: builds the shared Kotlin code (engines + Compose UI) as the static BabyMonitorKit framework
# for the active configuration, SDK and architectures, via Kotlin's embedAndSignAppleFrameworkForXcode task.
# Set BM_SKIP_GRADLE=1 to reuse the last framework (fast Swift-only iterations).
set -euo pipefail

if [ "${BM_SKIP_GRADLE:-0}" = "1" ]; then
  echo "BM_SKIP_GRADLE=1: reusing the existing BabyMonitorKit framework"
  exit 0
fi

# Xcode runs build phases with a minimal environment: find a JDK 21 (Gradle and AGP need 17+).
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME}/bin/java" ]; then
  for candidate in \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    /usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    "$(/usr/libexec/java_home -v 21 2>/dev/null || true)" \
    "$(/usr/libexec/java_home -v 17+ 2>/dev/null || true)"; do
    if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      break
    fi
  done
fi
if [ -z "${JAVA_HOME:-}" ]; then
  echo "error: no JDK 17+ found; install one (brew install openjdk@21) or set JAVA_HOME" >&2
  exit 1
fi

cd "$SRCROOT/.."
./gradlew --console=plain :ui:embedAndSignAppleFrameworkForXcode -Pbm.ios=true
