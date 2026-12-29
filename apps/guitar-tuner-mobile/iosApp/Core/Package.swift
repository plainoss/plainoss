// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "TunerCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14),
    ],
    products: [
        .library(
            name: "TunerCore",
            targets: ["TunerCore"]
        ),
    ],
    targets: [
        .target(
            name: "TunerCore",
            resources: [
                .copy("Resources/stringnet-weights.bin"),
            ]
        ),
        .testTarget(
            name: "TunerCoreTests",
            dependencies: ["TunerCore"]
        ),
    ]
)
