#!/bin/bash
# Downloads the TensorFlow Lite C runtime (Vendor/README.md) into iosApp/Vendor/TensorFlowLiteC.xcframework, which is
# not committed: Google's archive at a pinned version, checked against its SHA-256. Does nothing if it is there.
set -euo pipefail

VENDOR="$(cd "$(dirname "$0")/../Vendor" && pwd)"
TARGET="$VENDOR/TensorFlowLiteC.xcframework"
URL="https://dl.google.com/tflite-release/ios/prod/tensorflow/lite/release/ios/release/32/20240729-115310/TensorFlowLiteC/2.17.0/0c10b3543e01f547/TensorFlowLiteC-2.17.0.tar.gz"
SHA256="9667b476015f136e5b332ce040e12822c4ac6d5c58947882ddc809cdff0fb99e"

[ -d "$TARGET" ] && exit 0
# Unpacked next to the target and moved in with one rename, so an interrupted run never leaves a partial framework.
TMP="$(mktemp -d "$VENDOR/.fetch.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT
echo "Downloading TensorFlowLiteC 2.17.0 (80 MB)…"
curl -fsSL "$URL" -o "$TMP/tflite.tar.gz"
echo "$SHA256  $TMP/tflite.tar.gz" | shasum -a 256 -c - >/dev/null
tar -xzf "$TMP/tflite.tar.gz" -C "$TMP"
FOUND="$(find "$TMP" -type d -name TensorFlowLiteC.xcframework -path '*Frameworks*' | head -1)"
[ -n "$FOUND" ] || { echo "TensorFlowLiteC.xcframework not in the archive" >&2; exit 1; }
mv "$FOUND" "$TARGET"
echo "TensorFlowLiteC.xcframework ready"
