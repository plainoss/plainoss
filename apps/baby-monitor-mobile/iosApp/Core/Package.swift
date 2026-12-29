// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "BabyMonitorCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14),
    ],
    products: [
        .library(
            name: "BabyMonitorCore",
            targets: ["BabyMonitorCore"]
        ),
    ],
    targets: [
        .target(
            name: "BabyMonitorCore"
        ),
        .testTarget(
            name: "BabyMonitorCoreTests",
            dependencies: ["BabyMonitorCore"]
        ),
    ]
)
