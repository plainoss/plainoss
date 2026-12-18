import PlainOssSnapshotTesting
import SpeedometerShared
import SwiftUI
import XCTest
@testable import Speedometer

final class SpeedometerSnapshotTests: XCTestCase {
    private func makeDrivingState(
        kmh: Double = 72.0,
        limitKmh: Int32? = 80,
        unit: SpeedUnit = .kmh,
        seconds: Int = 12,
        pausedTrip: Bool = false
    ) -> SpeedState {
        let limitMps = limitKmh.map { KotlinDouble(double: Double($0) / 3.6) }
        var state = SpeedState.companion.initial(
            settings: SpeedSettings(
                unit: unit,
                limitMps: limitMps,
                alertVibrate: true,
                alertChime: false,
                autoTrip: true,
                autoPause: true
            ),
            odometerM: 124_500.0
        )
        state = SpeedActions.shared.onSatellites(state: state, used: 9, visible: 14)
        let mps = kmh / 3.6
        var lat = 48.1374
        var lon = 11.5755
        let startMs: Int64 = 1_000_000
        for i in 0...seconds {
            state = SpeedActions.shared.onSample(
                state: state,
                sample: LocationSample(
                    elapsedMs: startMs + Int64(i * 1000),
                    lat: lat,
                    lon: lon,
                    hAccM: 4.0,
                    speedMps: KotlinDouble(double: mps),
                    speedAccMps: KotlinDouble(double: 0.3),
                    bearingDeg: KotlinDouble(double: 90.0),
                    bearingAccDeg: KotlinDouble(double: 5.0),
                    altMslM: KotlinDouble(double: 520.0),
                    vAccM: KotlinDouble(double: 3.0),
                    satsUsed: nil,
                    satsVisible: nil
                )
            )
            let next = Geo.shared.destination(lat: lat, lon: lon, bearingDeg: 90.0, meters: mps)
            lat = next.lat
            lon = next.lon
        }
        if pausedTrip {
            state = SpeedActions.shared.startTrip(state: state, nowMs: state.nowMs)
            state = SpeedActions.shared.pauseTrip(state: state, nowMs: state.nowMs)
        }
        return state
    }

    private func makeUiState(
        speed: SpeedState? = nil,
        style: SpeedometerShared.GaugeStyle = .dial,
        trueBlack: Bool = true,
        location: LocationGate = .ready,
        trips: [StoredTrip]? = nil
    ) -> SpeedUiState {
        SpeedUiState(
            speed: speed ?? makeDrivingState(),
            app: AppSettings(
                gaugeStyle: style,
                speedOnly: false,
                trueBlack: trueBlack,
                keepScreenOn: true,
                hudBoost: true,
                saveHistory: true,
                floatShape: .pill,
                floatSize: .medium,
                floatOpacity: 0.9,
                floatX: nil,
                floatY: nil,
                floatExplainerSeen: false,
                hudHintSeen: true,
                locationAsked: true,
                notificationsAsked: false
            ),
            location: location,
            ready: true,
            finished: nil,
            trips: trips,
            floatShowing: false
        )
    }

    private func makeSampleTrip() -> TripSummary {
        let startEpochMs: Int64 = 1_733_050_000_000
        let series: [SeriesPoint] = (0...72).map { i in
            let kmh: Double = (36...42).contains(i) ? 108.0 : 40.0 + Double(i % 30)
            let minMps: Double = (kmh - 4.0) / 3.6
            let maxMps: Double = (kmh + 4.0) / 3.6
            let meanMps: Double = kmh / 3.6
            return SeriesPoint(
                offsetMs: Int64(i * 10_000),
                minMps: minMps,
                maxMps: maxMps,
                meanMps: meanMps,
                count: 1
            )
        }
        return TripSummary(
            startEpochMs: startEpochMs,
            endEpochMs: startEpochMs + 720_000,
            durationMs: 720_000,
            movingMs: 660_000,
            distanceM: 9_800.0,
            maxMps: 112.0 / 3.6,
            maxAtOffsetMs: KotlinLong(value: 400_000),
            altMinM: KotlinDouble(double: 412.0),
            altMaxM: KotlinDouble(double: 530.0),
            limitMps: KotlinDouble(double: 100.0 / 3.6),
            series: series,
            overLimit: [OverLimitSegment(startOffsetMs: 360_000, endOffsetMs: 420_000)]
        )
    }

    @MainActor
    func testStandardSnapshotMatrixAndAccessibility() throws {
        let ui = makeUiState(style: .dial)
        let enUsLocale = Locale(identifier: "en_US")
        let arLocale = Locale(identifier: "ar")

        for device in SnapshotDevice.allCases {
            var captured: [String: Data] = [:]
            for preset in SnapshotPreset.standardMatrix {
                let locale = (preset.name == "rtl") ? arLocale : enUsLocale
                let url = try SnapshotHarness.capture(
                    name: "speedometer",
                    device: device,
                    preset: preset,
                    testCase: self
                ) {
                    SpeedometerRootView(
                        ui: ui,
                        navPath: .constant([]),
                        hudOpen: .constant(false),
                        canRequestTemporaryFullAccuracy: false,
                        onAction: { _ in },
                        onRequestLocation: {},
                        onRequestTemporaryFullAccuracy: {},
                        onOpenAppSettings: {},
                        onOpenLocationSettings: {}
                    )
                    .environment(\.locale, locale)
                }
                captured[preset.name] = try Data(contentsOf: url)
            }
            if let dark = captured["dark"], let rt = captured["reduce-transparency"] {
                XCTAssertNotEqual(dark, rt, "Reduce Transparency snapshot must differ from Dark on \(device.rawValue)")
            }
        }
    }

    @MainActor
    func testAppStoreScreenshots() throws {
        let dialUi = makeUiState(speed: makeDrivingState(kmh: 72.0, limitKmh: 80), style: .dial)
        let numeralUi = makeUiState(speed: makeDrivingState(kmh: 64.0, limitKmh: 80), style: .numeral)
        let tapeUi = makeUiState(speed: makeDrivingState(kmh: 108.0, limitKmh: 100), style: .tape)
        let ambientUi = makeUiState(speed: makeDrivingState(kmh: 72.0, limitKmh: 80), style: .ambient)
        let pausedUi = makeUiState(speed: makeDrivingState(kmh: 48.0, limitKmh: 60, pausedTrip: true), style: .dial)
        let sampleTrip = makeSampleTrip()
        let trips = [StoredTrip(id: "trip-1", summary: sampleTrip)]

        let shots: [(String, SpeedUiState)] = [
            ("01-dial", dialUi),
            ("02-numeral", numeralUi),
            ("03-tape", tapeUi),
            ("04-ambient", ambientUi),
        ]

        let enUsLocale = Locale(identifier: "en_US")

        for device in SnapshotDevice.allCases {
            for (name, st) in shots {
                try SnapshotHarness.capture(name: name, device: device, preset: .dark, testCase: self) {
                    SpeedometerRootView(
                        ui: st,
                        navPath: .constant([]),
                        hudOpen: .constant(false),
                        canRequestTemporaryFullAccuracy: false,
                        onAction: { _ in },
                        onRequestLocation: {},
                        onRequestTemporaryFullAccuracy: {},
                        onOpenAppSettings: {},
                        onOpenLocationSettings: {}
                    )
                    .environment(\.locale, enUsLocale)
                }
            }
            try SnapshotHarness.capture(name: "05-trip-detail", device: device, preset: .dark, testCase: self) {
                NavigationStack {
                    TripDetailView(
                        tripId: "trip-1",
                        trips: trips,
                        unit: .kmh,
                        onRefresh: {},
                        onDelete: { _ in },
                        onBack: {}
                    )
                }
                .environment(\.speedColors, .trueBlack)
                .environment(\.locale, enUsLocale)
                .observeReduceMotion()
                .adaptiveWindowWidthClass()
            }
            try SnapshotHarness.capture(name: "06-settings", device: device, preset: .dark, testCase: self) {
                NavigationStack {
                    SettingsView(ui: dialUi, onAction: { _ in })
                }
                .environment(\.speedColors, .trueBlack)
                .environment(\.locale, enUsLocale)
                .observeReduceMotion()
                .adaptiveWindowWidthClass()
            }
            try SnapshotHarness.capture(name: "07-paused-trip", device: device, preset: .dark, testCase: self) {
                SpeedometerRootView(
                    ui: pausedUi,
                    navPath: .constant([]),
                    hudOpen: .constant(false),
                    canRequestTemporaryFullAccuracy: false,
                    onAction: { _ in },
                    onRequestLocation: {},
                    onRequestTemporaryFullAccuracy: {},
                    onOpenAppSettings: {},
                    onOpenLocationSettings: {}
                )
                .environment(\.locale, enUsLocale)
            }
        }
    }

    func testLocalizedPluralsResolveCleanly() {
        let kmh72 = SpeedStrings.spokenSpeed(72, unit: .kmh, formattedNumber: "72")
        XCTAssertFalse(kmh72.contains("%"))
        XCTAssertTrue(kmh72.contains("72"))

        let over5 = SpeedStrings.pluralFormatted("ambient_over_limit", formatted: "5", count: 5)
        XCTAssertFalse(over5.contains("%"))
        XCTAssertTrue(over5.contains("5"))

        let del3 = SpeedStrings.pluralCount("history_delete_all_title", count: 3)
        XCTAssertFalse(del3.contains("%"))
        XCTAssertTrue(del3.contains("3"))

        let fmt = SpeedFormatHelper(locale: Locale(identifier: "en_US"))
        let dist = fmt.distance(240.0, unit: .kilometers)
        XCTAssertFalse(dist.contains("%"))
        XCTAssertTrue(dist.contains("0.24"))
        let hdg = fmt.heading(90.0)
        XCTAssertFalse(hdg.contains("%"))
        XCTAssertTrue(hdg.contains("90"))
    }
}
