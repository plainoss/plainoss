// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "ArRulerCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14),
    ],
    products: [
        .library(
            name: "ArRulerCore",
            targets: ["ArRulerCore"]
        ),
    ],
    targets: [
        .target(
            name: "ArRulerCore"
        ),
        .testTarget(
            name: "ArRulerCoreTests",
            dependencies: ["ArRulerCore"]
        ),
    ]
)
