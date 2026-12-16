// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "PlainOssUI",
    platforms: [
        .iOS(.v17),
    ],
    products: [
        .library(
            name: "PlainOssUI",
            targets: ["PlainOssUI"]
        ),
        .library(
            name: "PlainOssSnapshotTesting",
            targets: ["PlainOssSnapshotTesting"]
        ),
    ],
    targets: [
        .target(
            name: "PlainOssUI",
            path: "Sources/PlainOssUI"
        ),
        .target(
            name: "PlainOssSnapshotTesting",
            dependencies: ["PlainOssUI"],
            path: "Sources/PlainOssSnapshotTesting"
        ),
        .testTarget(
            name: "PlainOssUITests",
            dependencies: ["PlainOssUI", "PlainOssSnapshotTesting"],
            path: "Tests/PlainOssUITests"
        ),
    ]
)
