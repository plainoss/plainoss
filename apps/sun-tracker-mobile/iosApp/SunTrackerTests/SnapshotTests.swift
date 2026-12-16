import PlainOssSnapshotTesting
import SunTrackerShared
import SwiftUI
import UIKit
import XCTest
@testable import SunTracker

private final class StubPlaceLookupBridge: NSObject, IosPlaceLookupBridge {
    var canSearchAddresses: Bool { true }

    func hasLocationPermission() -> Bool { false }

    func currentPlace(completion: @escaping (LocationResult) -> Void) {
        completion(LocationResultPermissionMissing.shared)
    }

    func search(query: String, completion: @escaping ([Place]?, String?) -> Void) {
        completion([], nil)
    }

    func placeAt(point: GeoPoint, completion: @escaping (Place) -> Void) {
        let tz = IosSun.shared.zoneFor(point: point, countryCode: nil)
        completion(
            Place(
                name: "Pinned",
                detail: Format.shared.coordinates(latitude: point.latitude, longitude: point.longitude),
                point: point,
                zoneId: tz
            )
        )
    }
}

final class SnapshotTests: XCTestCase {
    private let munich = Place(
        name: "Munich",
        detail: "Marienplatz, Bavaria, Germany",
        point: GeoPoint(latitude: 48.1371, longitude: 11.5754),
        zoneId: "Europe/Berlin"
    )

    private let bridge = StubPlaceLookupBridge()

    override func setUp() {
        super.setUp()
        SunStrings.populateFormatLabels()
    }

    private func makeUiState(
        place: Place? = nil,
        epochMillis: Int64,
        followNow: Bool = false,
        poleHeightMeters: Double = 2.0,
        unit: LengthUnit = .meters,
        mapStyle: MapStyle = .streets
    ) -> SunUiState {
        let activePlace = place ?? munich
        let sunState = SunState(
            place: activePlace,
            placeSource: .saved,
            epochMillis: epochMillis,
            followNow: followNow,
            poleHeightMeters: poleHeightMeters,
            unit: unit
        )
        return SunUiState(
            sun: sunState,
            recents: [activePlace],
            favorites: [activePlace],
            locating: .idle,
            canSearchAddresses: true,
            mapStyle: mapStyle,
            ready: true
        )
    }

    @MainActor
    private func makePreviewController(epochMillis: Int64) -> SunController {
        let settings = SavedSettings(
            lastPlace: munich,
            recents: [munich],
            favorites: [munich],
            poleHeightMeters: KotlinDouble(double: 2.0),
            unit: .meters,
            mapStyle: .streets
        )
        return IosSun.shared.createPreviewController(
            bridge: bridge,
            initial: settings,
            epochMillis: epochMillis
        )
    }

    @MainActor
    private func captureWithoutAnimations<Content: View>(
        name: String,
        device: SnapshotDevice,
        preset: SnapshotPreset,
        @ViewBuilder content: () -> Content
    ) throws {
        let wasAnimationsEnabled = UIView.areAnimationsEnabled
        UIView.setAnimationsEnabled(false)
        defer { UIView.setAnimationsEnabled(wasAnimationsEnabled) }
        try SnapshotHarness.capture(name: name, device: device, preset: preset, testCase: self) {
            content().transaction { $0.animation = nil }
        }
    }

    @MainActor
    func test01AppStoreSkyArAndChartsScreenshots() throws {
        // 2026-06-21 15:30 UTC (17:30 Munich CEST, golden afternoon)
        let dayMillis: Int64 = 1_782_055_800_000
        // 2026-11-28 20:30 UTC (21:30 Munich CET, clear starry night)
        let nightMillis: Int64 = 1_795_897_800_000

        let dayUi = makeUiState(epochMillis: dayMillis, mapStyle: .streets)
        let nightUi = makeUiState(epochMillis: nightMillis, mapStyle: .dark)
        let dayController = makePreviewController(epochMillis: dayMillis)
        let nightController = makePreviewController(epochMillis: nightMillis)
        defer {
            dayController.close()
            nightController.close()
        }

        let yearGraph = YearBands.shared.compute(
            year: dayUi.sun.date.year,
            latitude: dayUi.sun.latitude,
            longitude: dayUi.sun.longitude,
            zoneId: dayUi.sun.zoneId
        )

        let arPose = CameraPose.companion.fromHeadingPitch(
            heading: dayUi.sun.sun.azimuth - 5.0,
            pitch: 22.0,
            roll: 0.0
        )

        for device in SnapshotDevice.allCases {
            try SnapshotHarness.capture(name: "01-sky-day", device: device, preset: .light, testCase: self) {
                SunRootView(
                    ui: dayUi,
                    controller: dayController,
                    selectedTab: .constant(.sky),
                    onOpenSearch: {},
                    onRequestLocation: {},
                    onOpenSettings: {}
                )
            }

            try SnapshotHarness.capture(name: "02-sky-night", device: device, preset: .dark, testCase: self) {
                SunRootView(
                    ui: nightUi,
                    controller: nightController,
                    selectedTab: .constant(.sky),
                    onOpenSearch: {},
                    onRequestLocation: {},
                    onOpenSettings: {}
                )
            }

            try captureWithoutAnimations(name: "04-ar-sun-path", device: device, preset: .dark) {
                SunRootView(
                    ui: dayUi,
                    controller: dayController,
                    selectedTab: .constant(.ar),
                    onOpenSearch: {},
                    onRequestLocation: {},
                    onOpenSettings: {},
                    poseOverride: arPose,
                    cameraAccessOverride: .drawnSkyOnly
                )
            }

            try SnapshotHarness.capture(name: "05-shadow-panel", device: device, preset: .dark, testCase: self) {
                VStack(spacing: 16) {
                    ShadowPanelView(
                        state: dayUi.sun,
                        onPoleHeightChange: { _ in },
                        onUnitChange: { _ in }
                    )
                    YearCardView(
                        sun: dayUi.sun,
                        precomputedGraph: yearGraph,
                        onSelectDate: { _ in }
                    )
                }
                .readableWidth()
                .padding(20)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(SunThemeColors.ink)
            }
        }
    }

    @MainActor
    func test02AppStoreMapScreenshots() throws {
        // 2026-06-21 15:30 UTC (17:30 Munich CEST, golden afternoon)
        let dayMillis: Int64 = 1_782_055_800_000
        let dayUi = makeUiState(epochMillis: dayMillis, mapStyle: .streets)
        let dayController = makePreviewController(epochMillis: dayMillis)
        defer { dayController.close() }

        for device in SnapshotDevice.allCases {
            try captureWithoutAnimations(name: "03-map-sun-path", device: device, preset: .light) {
                SunRootView(
                    ui: dayUi,
                    controller: dayController,
                    selectedTab: .constant(.map),
                    onOpenSearch: {},
                    onRequestLocation: {},
                    onOpenSettings: {}
                )
            }
        }
    }

    @MainActor
    func test03StandardSnapshotMatrixAndAccessibility() throws {
        // 2026-06-21 15:30 UTC (17:30 Munich CEST, sunny afternoon)
        let dayMillis: Int64 = 1_782_055_800_000
        let ui = makeUiState(epochMillis: dayMillis)
        let controller = makePreviewController(epochMillis: dayMillis)
        defer { controller.close() }

        let arLocale = Locale(identifier: "ar")

        for device in SnapshotDevice.allCases {
            var captured: [String: Data] = [:]
            for preset in SnapshotPreset.standardMatrix {
                let locale = (preset.name == "rtl") ? arLocale : Locale(identifier: "en")
                let url = try SnapshotHarness.capture(
                    name: "sky",
                    device: device,
                    preset: preset,
                    testCase: self
                ) {
                    SunRootView(
                        ui: ui,
                        controller: controller,
                        selectedTab: .constant(.sky),
                        onOpenSearch: {},
                        onRequestLocation: {},
                        onOpenSettings: {}
                    )
                    .environment(\.locale, locale)
                }
                captured[preset.name] = try Data(contentsOf: url)
            }
            if let light = captured["light"], let rt = captured["reduce-transparency"] {
                XCTAssertNotEqual(light, rt, "Reduce Transparency snapshot must differ from Light on \(device.rawValue)")
            }
        }
    }

    func test04LocalizationAndFormatLabels() {
        XCTAssertNotNil(Format.shared.labels, "Format.shared.labels must be populated at startup")
        XCTAssertEqual(GeneratedStringArrays.skyCompassNames.count, 16)
        XCTAssertEqual(GeneratedStringArrays.mapWindNames.count, 8)

        let formattedDuration = Format.shared.duration(millis: 3_900_000)
        XCTAssertFalse(formattedDuration.contains("%"))
        XCTAssertFalse(formattedDuration.isEmpty)

        let skyText = SunStrings.skyDescription(altitude: 42.0, azimuth: 180.0, phase: .daylight)
        XCTAssertFalse(skyText.contains("%"))
        XCTAssertTrue(skyText.contains("42"))
    }
}
