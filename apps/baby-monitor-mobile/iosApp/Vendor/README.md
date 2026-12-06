# TensorFlowLiteC.xcframework (downloaded, not committed)

The TensorFlow Lite C runtime that runs YAMNet for the nursery's cry detection
(`BabyMonitor/Media/YamnetClassifier.swift`, with the same `yamnet.tflite` as Android's LiteRT).

- Version: TensorFlowLiteC 2.17.0, Core subspec only (no Metal or Core ML delegates).
- Source: Google's archive named in the CocoaPods trunk podspec `TensorFlowLiteC/2.17.0`:
  https://dl.google.com/tflite-release/ios/prod/tensorflow/lite/release/ios/release/32/20240729-115310/TensorFlowLiteC/2.17.0/0c10b3543e01f547/TensorFlowLiteC-2.17.0.tar.gz
  (downloaded 2026-12-03, 80,242,958 bytes, SHA-256 `9667b476015f136e5b332ce040e12822c4ac6d5c58947882ddc809cdff0fb99e`).
  `Frameworks/TensorFlowLiteC.xcframework` from it, unchanged. `scripts/fetch-tflite.sh` downloads it here and
  checks the SHA-256 (`scripts/build-ios.sh` runs it); the 77 MB of binaries stay out of git.
- Slices: `ios-arm64` (devices) and `ios-arm64_x86_64-simulator`. Static frameworks: linked, not embedded
  (project.yml, `embed: false`); the app adds about 4.7 MB of code.
- Licence: Apache License 2.0 (TensorFlow, https://github.com/tensorflow/tensorflow/blob/master/LICENSE).

Why not MediaPipe's Swift package: it links with `-all_load`, which Xcode passes on to the app's link, where it
force-loads the static Kotlin framework and fails on its duplicate Skia objects; it would also add about 64 MB.

To update: take the `source.http` URL from the newer `TensorFlowLiteC` podspec (cdn.cocoapods.org), check it is on
dl.google.com, and update the URL and SHA-256 in `scripts/fetch-tflite.sh` and the lines above.
