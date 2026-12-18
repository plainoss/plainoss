import Foundation
import PlainOssSnapshotTesting
import PlainOssUI
import SunTrackerCore
import SwiftUI
import XCTest
@testable import SunTracker

@MainActor
private final class FakePlaceLookup: PlaceLookingUp {
    var canSearchAddresses: Bool = true
    var hasPermission: Bool = false
    var locationResult: LocationResult = .permissionMissing
    var searchResults: [Place] = []
    var shouldFailSearch = false

    func hasLocationPermission() -> Bool { hasPermission }
    func requestLocationPermission() async {}
    func currentPlace() async -> LocationResult { locationResult }
    func search(query: String) async throws -> [Place] {
        if shouldFailSearch { throw URLError(.notConnectedToInternet) }
        return searchResults
    }
    func placeAt(point: GeoPoint) async -> Place {
        Place(name: "Dropped Pin", detail: "Test", point: point, zoneId: "Europe/Berlin")
    }
}

@MainActor
final class SunTrackerTests: XCTestCase {
    private let munich = Place(name: "Munich", detail: "Bavaria, Germany", point: GeoPoint(latitude: 48.1374, longitude: 11.5755), zoneId: "Europe/Berlin")
    private let tromso = Place(name: "Tromsø", detail: "Troms, Norway", point: GeoPoint(latitude: 69.6492, longitude: 18.9553), zoneId: "Europe/Oslo")
    private let sydney = Place(name: "Sydney", detail: "NSW, Australia", point: GeoPoint(latitude: -33.8568, longitude: 151.2153), zoneId: "Australia/Sydney")

    private func makeDefaults() -> UserDefaults {
        let suite = "app.plainoss.suntracker.tests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defaults.removePersistentDomain(forName: suite)
        return defaults
    }

    func testBundledTzMapIsPresentAndValid() throws {
        let url = try XCTUnwrap(Bundle.main.url(forResource: "tzmap", withExtension: "bin"))
        let data = try Data(contentsOf: url)
        let map = try TimeZoneMap(data: data)
        XCTAssertEqual(map.release, "2026f")
        XCTAssertEqual(map.zoneAt(munich.point), "Europe/Berlin")
        XCTAssertEqual(map.zoneAt(sydney.point), "Australia/Sydney")
        XCTAssertEqual(map.zoneAt(GeoPoint(latitude: 0, longitude: -30)), "Etc/GMT+2")
    }

    func testUserDefaultsPlaceStoreRoundTripDeduplicationAndCorruptFallback() {
        let defaults = makeDefaults()
        let store = UserDefaultsPlaceStore(defaults: defaults)

        // Corrupt values fall back safely
        defaults.set("not\ta\tvalid\tplace", forKey: "sun_tracker.last_place")
        defaults.set("bad\tline\n\(PlaceCodec.encode(munich))", forKey: "sun_tracker.recent_places")
        defaults.set("UnknownStyle", forKey: "sun_tracker.map_style")
        let loaded = store.load()
        XCTAssertNil(loaded.lastPlace)
        XCTAssertEqual(loaded.recents, [munich])
        XCTAssertNil(loaded.mapStyle)

        // Remember up to 8 recents MRU
        for i in 0..<10 {
            let p = Place(name: "Place \(i)", detail: "D", point: GeoPoint(latitude: Double(i), longitude: Double(i)), zoneId: "UTC")
            _ = store.rememberPlace(p)
        }
        let after10 = store.load()
        XCTAssertEqual(after10.recents.count, 8)
        XCTAssertEqual(after10.recents.first?.name, "Place 9")

        // Favorites toggle & remove recent
        _ = store.toggleFavorite(munich)
        XCTAssertTrue(store.load().favorites.contains(munich))
        _ = store.toggleFavorite(munich)
        XCTAssertFalse(store.load().favorites.contains(munich))

        store.savePole(meters: 10.0, unit: .feet)
        store.saveMapStyle(.satellite)
        let final = store.load()
        XCTAssertEqual(final.poleHeightMeters ?? 0, 10.0, accuracy: 1e-6)
        XCTAssertEqual(final.unit, .feet)
        XCTAssertEqual(final.mapStyle, .satellite)
    }

    func testSunStoreStateTransitionsAndPersistence() async throws {
        let defaults = makeDefaults()
        let placeStore = UserDefaultsPlaceStore(defaults: defaults)
        let lookup = FakePlaceLookup()
        lookup.locationResult = .found(munich)
        lookup.hasPermission = false

        final class ClockBox: @unchecked Sendable {
            var now: Int64
            init(_ now: Int64) { self.now = now }
        }
        let clockBox = ClockBox(1_782_036_000_000) // 2026-06-21 10:00 UTC
        let store = SunStore(store: placeStore, lookup: lookup, clock: { clockBox.now }, startTicker: false)
        XCTAssertTrue(store.ready)
        XCTAssertTrue(store.isFallbackPlace)
        XCTAssertTrue(store.sun.followNow)

        // Select Munich
        store.selectPlace(munich, source: .search)
        XCTAssertEqual(store.sun.place, munich)
        XCTAssertFalse(store.isFallbackPlace)
        XCTAssertEqual(store.recents.first, munich)

        // Scrub disables followNow; backToNow re-enables it
        store.scrubTo(clockBox.now + 3_600_000)
        XCTAssertFalse(store.sun.followNow)
        clockBox.now += 60_000
        store.onResume()
        XCTAssertEqual(store.sun.epochMillis, 1_782_036_000_000 + 3_600_000)

        store.backToNow()
        XCTAssertTrue(store.sun.followNow)
        XCTAssertEqual(store.sun.epochMillis, clockBox.now)

        // Toggle favorite and map style
        store.toggleFavorite(munich)
        XCTAssertTrue(store.isFavorite)
        store.setMapStyle(.dark)
        XCTAssertEqual(store.mapStyle, .dark)

        // Pole height clamped and debounced-saved
        store.setPoleHeight(999.0)
        XCTAssertEqual(store.sun.poleHeightMeters, SunState.maxPoleHeightM, accuracy: 1e-6)
        store.setUnit(.feet)
        try await Task.sleep(for: .milliseconds(500))
        let persisted = placeStore.load()
        XCTAssertEqual(persisted.poleHeightMeters ?? 0, SunState.maxPoleHeightM, accuracy: 1e-6)
        XCTAssertEqual(persisted.unit, .feet)

        // Day caches reuse results within the same day and refresh on date/place/pole changes
        let skyBefore = store.cachedSkyDay(for: store.sun)
        let pathBefore = store.cachedSunPath(for: store.sun)
        let overlayBefore = store.cachedDayOverlay(for: store.sun)
        let snapsBefore = store.cachedSnapTargets(for: store.sun)
        XCTAssertFalse(snapsBefore.isEmpty)

        store.scrubTo(store.sun.epochMillis + 15 * 60_000)
        XCTAssertEqual(store.cachedSkyDay(for: store.sun), skyBefore)
        XCTAssertEqual(store.cachedSunPath(for: store.sun), pathBefore)
        XCTAssertEqual(store.cachedDayOverlay(for: store.sun), overlayBefore)
        XCTAssertEqual(store.cachedSnapTargets(for: store.sun), snapsBefore)

        store.setPoleHeight(5.0)
        XCTAssertNotEqual(store.cachedDayOverlay(for: store.sun), overlayBefore)

        store.selectPlace(sydney, source: .search)
        XCTAssertNotEqual(store.cachedSkyDay(for: store.sun), skyBefore)
        XCTAssertNotEqual(store.cachedSunPath(for: store.sun), pathBefore)

        // Search failures propagate so LocationSearchSheet can show offline Retry UI
        lookup.shouldFailSearch = true
        do {
            _ = try await store.search(query: "Munich")
            XCTFail("Expected search failure to propagate")
        } catch {
            // Expected URLError
        }
    }

    func testMapGeometryGrabOffsetHandlesPinAndGripHandle() {
        let pin = Point2D(x: 200, y: 300)
        let lift = Double(SunOverlayView.pinHandleOffset)

        // Touching the pin itself lifts the pin above the finger
        let directOffset = MapGeometry.grabOffset(touch: Point2D(x: 202, y: 304), pin: pin, liftPt: lift)
        XCTAssertEqual(directOffset.x, 0, accuracy: 1e-9)
        XCTAssertEqual(directOffset.y, -lift, accuracy: 1e-9)

        // Touching the grip handle below keeps the pin anchored relative to the finger
        let handleTouch = Point2D(x: 204, y: 300 + lift)
        let handleOffset = MapGeometry.grabOffset(touch: handleTouch, pin: pin, liftPt: lift)
        XCTAssertEqual(handleOffset.x, pin.x - handleTouch.x, accuracy: 1e-9)
        XCTAssertEqual(handleOffset.y, pin.y - handleTouch.y, accuracy: 1e-9)
    }

    func testLocalizedStringsAndGeneratedArraysResolveCleanly() {
        XCTAssertEqual(GeneratedStringArrays.formatCompassPoints.count, 16)
        XCTAssertEqual(GeneratedStringArrays.mapWindNames.count, 8)
        XCTAssertEqual(GeneratedStringArrays.skyCompassNames.count, 16)
        XCTAssertEqual(SunStrings.formatLabels.compass16.count, 16)
        XCTAssertFalse(SunStrings.phase(.goldenHour).isEmpty)
        XCTAssertFalse(SunStrings.event(.sunrise).isEmpty)
        XCTAssertTrue(SunStrings.skyDescription(altitude: 24.0, azimuth: 180.0, phase: .daylight).contains("24"))
        XCTAssertTrue(SunStrings.skyDescription(altitude: -12.0, azimuth: 180.0, phase: .nauticalTwilight).contains("12"))
        XCTAssertTrue(SunStrings.formatted("date_year_strip", "2026").contains("2026"))
        XCTAssertTrue(SunStrings.formatted("chart_year_title", "2026").contains("2026"))

        let pose = CameraPose.fromHeadingPitch(heading: 180.0, pitch: 20.0)
        for az in [180.0, 0.0, 220.0, 140.0] {
            for alt in [20.0, 35.0, 5.0] {
                let phrase = SunGuidance.describe(pose: pose, sunAzimuth: az, sunAltitude: alt)
                XCTAssertFalse(SunStrings.guidancePhrase(phrase).isEmpty)
            }
        }
    }

    func testSnapshotMatrixRendersCleanlyOnIPhoneAndIPad() throws {
        let defaults = makeDefaults()
        let placeStore = UserDefaultsPlaceStore(defaults: defaults)
        let lookup = FakePlaceLookup()
        let fixedMs: Int64 = 1_795_865_400_000 // 2026-11-28 11:30 UTC (12:30 Munich)
        let store = SunStore(store: placeStore, lookup: lookup, clock: { fixedMs }, startTicker: false)
        store.selectPlace(munich, source: .saved)
        store.toggleFavorite(sydney)

        let keepDir = ProcessInfo.processInfo.environment["SUNTRACKER_SNAPSHOT_DIR"]
        let outDir = keepDir.map { URL(fileURLWithPath: $0, isDirectory: true) }
            ?? URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
                .appendingPathComponent("suntracker-test-snapshots-\(UUID().uuidString)", isDirectory: true)
        defer {
            if keepDir == nil {
                try? FileManager.default.removeItem(at: outDir)
            }
        }

        for preset in SnapshotPreset.standardMatrix {
            let url = try SnapshotHarness.capture(
                name: "sky-munich",
                device: .iphone69,
                preset: preset,
                outputDirectory: outDir
            ) {
                SkyView(store: store, onOpenSearch: {}, onRequestLocation: {})
            }
            XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
        }

        // iPad 13" layout + Polar night Tromsø + AR Painted Sky + ShadowPanel + LocationSearch
        let ipadSkyUrl = try SnapshotHarness.capture(
            name: "sky-ipad",
            device: .ipad13,
            preset: .dark,
            outputDirectory: outDir
        ) {
            SkyView(store: store, onOpenSearch: {}, onRequestLocation: {})
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: ipadSkyUrl.path))

        // Landscape first-launch fallback card + hero together (width > height, >= 560)
        let fallbackStore = SunStore(store: UserDefaultsPlaceStore(defaults: makeDefaults()), lookup: lookup, clock: { fixedMs }, startTicker: false)
        let ipadFallbackUrl = try SnapshotHarness.capture(
            name: "sky-ipad-fallback-landscape",
            device: .ipad13,
            preset: .dark,
            outputDirectory: outDir
        ) {
            SkyView(store: fallbackStore, onOpenSearch: {}, onRequestLocation: {})
                .frame(width: 1032, height: 740)
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: ipadFallbackUrl.path))

        let polarStore = SunStore(store: UserDefaultsPlaceStore(defaults: makeDefaults()), lookup: lookup, clock: { 1_797_854_400_000 }, startTicker: false)
        polarStore.selectPlace(tromso, source: .saved)
        let polarUrl = try SnapshotHarness.capture(
            name: "sky-tromso-polar-night",
            device: .iphone69,
            preset: .dark,
            outputDirectory: outDir
        ) {
            SkyView(store: polarStore, onOpenSearch: {}, onRequestLocation: {})
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: polarUrl.path))

        let staticPose = StaticPoseSource(pose: CameraPose.fromHeadingPitch(heading: 180.0, pitch: 20.0))
        let arUrl = try SnapshotHarness.capture(
            name: "ar-painted-sky",
            device: .iphone69,
            preset: .dark,
            outputDirectory: outDir
        ) {
            ArView(store: store, injectedPoses: staticPose, injectedInitialAccess: .declined)
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: arUrl.path))

        let shadowUrl = try SnapshotHarness.capture(
            name: "shadow-panel",
            device: .iphone69,
            preset: .light,
            outputDirectory: outDir
        ) {
            ShadowPanelView(sun: store.sun, onPoleHeight: { _ in }, onUnit: { _ in })
                .padding()
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: shadowUrl.path))

        let searchUrl = try SnapshotHarness.capture(
            name: "location-search",
            device: .iphone69,
            preset: .light,
            outputDirectory: outDir
        ) {
            LocationSearchSheetView(store: store, onRequestLocation: {}, onDismiss: {})
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: searchUrl.path))
    }
}
