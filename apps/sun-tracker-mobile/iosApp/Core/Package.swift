// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "SunTrackerCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14),
    ],
    products: [
        .library(
            name: "SunTrackerCore",
            targets: ["SunTrackerCore"]
        ),
    ],
    targets: [
        .target(
            name: "SunTrackerCore"
        ),
        .testTarget(
            name: "SunTrackerCoreTests",
            dependencies: ["SunTrackerCore"]
        ),
    ]
)
