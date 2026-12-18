import PlainOssSnapshotTesting
import SpeedometerCore
import SwiftUI
import XCTest
@testable import Speedometer

@MainActor
final class SpeedometerTests: XCTestCase {
    private func sampleCruisingState(overLimit: Bool = false) -> SpeedState {
        let limitMps: Double? = overLimit ? 80.0 / 3.6 : 120.0 / 3.6
        var state = SpeedState.initial(
            settings: SpeedSettings(unit: .kmh, limitMps: limitMps, alertVibrate: true, alertChime: false, autoTrip: true, autoPause: true),
            odometerM: 12_450.0
        )
        let speedMps = overLimit ? 92.0 / 3.6 : 86.0 / 3.6
        for i in 0..<12 {
            let t = Int64(i * 1_000)
            state = SpeedActions.onSample(
                state,
                sample: LocationSample(
                    elapsedMs: t,
                    lat: 52.52 + Double(i) * 0.0002,
                    lon: 13.405,
                    hAccM: 4.0,
                    speedMps: speedMps,
                    speedAccMps: 0.4,
                    bearingDeg: 42.0,
                    bearingAccDeg: 4.0,
                    altMslM: 54.0,
                    vAccM: 3.0
                )
            )
        }
        return state
    }

    private func sampleTrip() -> TripSummary {
        var series: [SeriesPoint] = []
        var maxMps = 0.0
        var maxAtOffsetMs: Int64 = 0
        for i in 0..<30 {
            let base = 12.0 + 7.0 * (1.0 + sin(Double(i) / 4.2))
            let boost = (i >= 11 && i <= 19) ? 10.0 * sin(Double(i - 11) / 8.0 * .pi) : 0.0
            let mps = max(2.0, base + boost)
            let offset = Int64(i * 10_000)
            if mps > maxMps {
                maxMps = mps
                maxAtOffsetMs = offset
            }
            series.append(SeriesPoint(offsetMs: offset, minMps: mps * 0.9, maxMps: mps, meanMps: mps * 0.95))
        }
        return TripSummary(
            startEpochMs: 1_764_590_400_000,
            endEpochMs: 1_764_590_700_000,
            durationMs: 300_000,
            movingMs: 280_000,
            distanceM: 6_240.0,
            maxMps: maxMps,
            maxAtOffsetMs: maxAtOffsetMs,
            altMinM: 42.0,
            altMaxM: 88.0,
            limitMps: 80.0 / 3.6,
            series: series,
            overLimit: [OverLimitSegment(startOffsetMs: 120_000, endOffsetMs: 190_000)]
        )
    }

    func testStoreUnitCycleAndLimit() {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let suite = "speedometer.test.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer {
            defaults.removePersistentDomain(forName: suite)
            try? FileManager.default.removeItem(at: dir)
        }

        let stores = SpeedStores(baseDir: dir, defaults: defaults)
        let store = SpeedStore(stores: stores, isPreviewOrTest: true)
        XCTAssertEqual(store.state.settings.unit, .kmh)
        store.cycleUnit()
        XCTAssertEqual(store.state.settings.unit, .mph)
        store.cycleUnit()
        XCTAssertEqual(store.state.settings.unit, .knots)
        store.cycleUnit()
        XCTAssertEqual(store.state.settings.unit, .kmh)

        store.stepLimit(5)
        XCTAssertEqual(store.state.settings.limitInUnit, 50)
        store.stepLimit(5)
        XCTAssertEqual(store.state.settings.limitInUnit, 55)
        store.setLimitInUnit(nil)
        XCTAssertNil(store.state.settings.limitMps)
    }

    func testStoresPersistTripsAndCheckpoints() {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let suite = "speedometer.test.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer {
            defaults.removePersistentDomain(forName: suite)
            try? FileManager.default.removeItem(at: dir)
        }

        let stores = SpeedStores(baseDir: dir, defaults: defaults)
        let trip = sampleTrip()
        let id = stores.saveTrip(trip)
        let loaded = stores.loadTrips()
        XCTAssertEqual(loaded.count, 1)
        XCTAssertEqual(loaded.first?.id, id)
        XCTAssertEqual(loaded.first?.summary.startEpochMs, trip.startEpochMs)

        stores.deleteTrip(id: id)
        XCTAssertTrue(stores.loadTrips().isEmpty)
    }

    func testSnapshots() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("speedometer-snapshots-\(UUID().uuidString)")
        let outputDir = URL(fileURLWithPath: ProcessInfo.processInfo.environment["PLAINOSS_SNAPSHOT_DIR"] ?? dir.path)

        let cruising = sampleCruisingState(overLimit: false)
        let over = sampleCruisingState(overLimit: true)
        let trip = sampleTrip()

        let storeNumeral = SpeedStore(initialState: cruising, initialPrefs: AppPreferences(gaugeStyle: .numeral), locationAccess: .precise, isPreviewOrTest: true)
        try SnapshotHarness.capture(name: "live-numeral", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeNumeral).environment(\.speedPalette, .trueBlack)
        }

        let storeOver = SpeedStore(initialState: over, initialPrefs: AppPreferences(gaugeStyle: .numeral), locationAccess: .precise, isPreviewOrTest: true)
        try SnapshotHarness.capture(name: "live-over-limit", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeOver).environment(\.speedPalette, .trueBlack)
        }

        let storeDial = SpeedStore(initialState: cruising, initialPrefs: AppPreferences(gaugeStyle: .dial), locationAccess: .precise, isPreviewOrTest: true)
        try SnapshotHarness.capture(name: "live-dial", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeDial).environment(\.speedPalette, .trueBlack)
        }

        let storeTape = SpeedStore(initialState: cruising, initialPrefs: AppPreferences(gaugeStyle: .tape), locationAccess: .precise, isPreviewOrTest: true)
        try SnapshotHarness.capture(name: "live-tape", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeTape).environment(\.speedPalette, .trueBlack)
        }

        let storeAmbient = SpeedStore(initialState: cruising, initialPrefs: AppPreferences(gaugeStyle: .ambient), locationAccess: .precise, isPreviewOrTest: true)
        try SnapshotHarness.capture(name: "live-ambient", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeAmbient).environment(\.speedPalette, .trueBlack)
        }

        try SnapshotHarness.capture(name: "hud", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            HudView(store: storeNumeral, onExit: {}).environment(\.speedPalette, .trueBlack)
        }

        try SnapshotHarness.capture(name: "stats", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            StatsSheetView(store: storeNumeral).environment(\.speedPalette, .trueBlack)
        }

        try SnapshotHarness.capture(name: "trip-summary", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            TripSummarySheetView(summary: trip, unit: .kmh, showSaveActions: true, onSave: {}, onDiscard: {})
                .environment(\.speedPalette, .trueBlack)
        }

        try SnapshotHarness.capture(name: "settings", device: .iphone69, preset: .dark, outputDirectory: outputDir, testCase: self) {
            SettingsView(store: storeNumeral).environment(\.speedPalette, .trueBlack)
        }

        try SnapshotHarness.capture(name: "ipad-live-dial", device: .ipad13, preset: .dark, outputDirectory: outputDir, testCase: self) {
            LiveView(store: storeDial).environment(\.speedPalette, .trueBlack)
        }
    }
}
