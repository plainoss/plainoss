import ArRulerCore
import PlainOssSnapshotTesting
import SwiftUI
import XCTest
@testable import ArRuler

@MainActor
final class ArRulerTests: XCTestCase {
    private func makeIsolatedViewModel(developerTools: Bool = true) -> (RulerViewModel, URL, String) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("arruler-test-\(UUID().uuidString)")
        let suite = "arruler.test.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        let store = MeasurementStore(defaults: defaults, photoDirectory: dir)
        let vm = RulerViewModel(store: store, developerTools: developerTools, isPreviewOrTest: true)
        return (vm, dir, suite)
    }

    private func cleanup(_ dir: URL, _ suite: String) {
        UserDefaults(suiteName: suite)?.removePersistentDomain(forName: suite)
        try? FileManager.default.removeItem(at: dir)
    }

    func testStorePreferencesAndHistoryPersistence() throws {
        let (vm, dir, suite) = makeIsolatedViewModel()
        defer { cleanup(dir, suite) }

        XCTAssertEqual(vm.unit, .meters)
        XCTAssertEqual(vm.angleUnit, .degrees)
        vm.unit = .feet
        vm.angleUnit = .radians
        XCTAssertEqual(vm.store.unit, .feet)
        XCTAssertEqual(vm.store.angleUnit, .radians)

        let record = MeasurementRecord(
            id: "rec-1",
            timestamp: 1_764_590_400_000,
            mode: .area,
            value: 12.0,
            unit: .meters,
            angleUnit: .degrees,
            points: MeasurementPresets.room.points,
            label: "Living room",
            hasPhoto: false
        )
        let saved = try vm.store.saveMeasurement(record: record, jpegData: nil, history: [], limit: 20)
        XCTAssertEqual(saved.count, 1)
        let reloaded = vm.store.loadHistory()
        XCTAssertEqual(reloaded.count, 1)
        XCTAssertEqual(reloaded[0].label, "Living room")
        XCTAssertEqual(reloaded[0].formatted, "12 m²")

        // Invalid ID is rejected
        let bad = MeasurementRecord(
            id: "../evil",
            timestamp: 1_764_590_400_000,
            mode: .distance,
            value: 1.0,
            unit: .meters,
            angleUnit: .degrees,
            points: [.zero, Point3D(x: 1, y: 0, z: 0)],
            label: "Bad",
            hasPhoto: true
        )
        XCTAssertThrowsError(try vm.store.saveMeasurement(record: bad, jpegData: Data([0xFF, 0xD8]), history: saved, limit: 20))
    }

    func testViewModelPracticeFlowAndPresets() {
        let (vm, dir, suite) = makeIsolatedViewModel()
        defer { cleanup(dir, suite) }

        vm.loadPreset(MeasurementPresets.room)
        XCTAssertTrue(vm.isPractice)
        XCTAssertEqual(vm.mode, .area)
        XCTAssertTrue(vm.snapshot.areaClosed)
        XCTAssertTrue(vm.snapshot.canSave)
        XCTAssertEqual(vm.snapshot.value, 12.0, accuracy: 1e-6)

        vm.saveCurrent()
        XCTAssertEqual(vm.history.count, 1)

        // Rename & delete
        let id = vm.history[0].id
        vm.renameRecord(id: id, name: "Studio")
        XCTAssertEqual(vm.history[0].label, "Studio")
        vm.deleteRecord(id: id)
        XCTAssertTrue(vm.history.isEmpty)

        // Undo reopens closed area before dropping a point
        vm.undo()
        XCTAssertFalse(vm.snapshot.areaClosed)
        XCTAssertEqual(vm.snapshot.points.count, 4)
        vm.undo()
        XCTAssertEqual(vm.snapshot.points.count, 3)
        vm.clear()
        XCTAssertTrue(vm.snapshot.points.isEmpty)
    }

    func testViewingAreaUsesFramePixelSpace() {
        let area = RulerView.viewingArea(frameWidth: 1290, frameHeight: 2796)
        XCTAssertEqual(area.left, 0, accuracy: 0.01)
        XCTAssertEqual(area.right, 1290, accuracy: 0.01)
        XCTAssertEqual(area.top, 2796 * 0.16, accuracy: 0.01)
        XCTAssertEqual(area.bottom, 2796 * 0.72, accuracy: 0.01)
        XCTAssertTrue(area.isValid)
        // Center of a 3x Retina screen must be inside the unobscured viewing area.
        XCTAssertTrue(area.contains(ViewportPoint(x: 645, y: 1398)))
    }

    func testInstructionTextOnlyOverridesStatusWhenNotTracking() {
        let (vm, dir, suite) = makeIsolatedViewModel()
        defer { cleanup(dir, suite) }

        // While tracking, frame.statusKey does not override guidance (matches Android RulerApp.kt:868-888).
        vm.frame = ArFrameSnapshot(
            tracking: true,
            statusKey: "ar_place_no_surface",
            anchorsTracking: true,
            mode: .distance
        )
        XCTAssertEqual(
            vm.instructionText(),
            L10n.string("measure_guide_find_surface", default: "Move slowly over a textured surface")
        )

        // When tracking is lost, frame.statusKey (including formatted args) is returned.
        vm.frame = ArFrameSnapshot(
            tracking: false,
            statusKey: "ar_place_max_points",
            statusArgs: ["128"],
            anchorsTracking: true,
            mode: .path
        )
        let maxPoints = vm.instructionText()
        XCTAssertTrue(maxPoints.contains("128"), "Expected formatted point limit in: \(maxPoints)")
        XCTAssertFalse(maxPoints.contains("%"), "Unformatted placeholder leaked in: \(maxPoints)")
    }

    func testSnapshots() throws {
        let (vm, dir, suite) = makeIsolatedViewModel()
        defer { cleanup(dir, suite) }

        // 1. Camera permission card (iPhone 6.9")
        try SnapshotHarness.capture(
            name: "camera-permission",
            device: .iphone69,
            preset: .dark,
            testCase: self
        ) {
            RulerView(viewModel: vm)
        }

        // 2. Practice canvas with Room preset (iPhone 6.9")
        vm.loadPreset(MeasurementPresets.room)
        vm.detailsExpanded = true
        try SnapshotHarness.capture(
            name: "practice-room",
            device: .iphone69,
            preset: .dark,
            testCase: self
        ) {
            RulerView(viewModel: vm)
        }

        // 3. Practice canvas on iPad Pro 13"
        try SnapshotHarness.capture(
            name: "practice-room",
            device: .ipad13,
            preset: .dark,
            testCase: self
        ) {
            RulerView(viewModel: vm)
        }

        // 4. RTL layout (iPhone 6.9")
        vm.detailsExpanded = false
        try SnapshotHarness.capture(
            name: "practice-room-rtl",
            device: .iphone69,
            preset: SnapshotPreset(name: "dark-rtl", colorScheme: .dark, layoutDirection: .rightToLeft),
            testCase: self
        ) {
            RulerView(viewModel: vm)
        }

        // 5. History sheet with sample records
        vm.saveCurrent()
        vm.loadPreset(MeasurementPresets.sloped)
        vm.saveCurrent()
        try SnapshotHarness.capture(
            name: "history-sheet",
            device: .iphone69,
            preset: .dark,
            testCase: self
        ) {
            HistorySheetView(viewModel: vm)
        }

        // 6. Settings sheet at XXL Dynamic Type
        try SnapshotHarness.capture(
            name: "settings-sheet-xxl",
            device: .iphone69,
            preset: SnapshotPreset(name: "dark-xxl", colorScheme: .dark, dynamicTypeSize: .xxLarge),
            testCase: self
        ) {
            SettingsSheetView(viewModel: vm)
        }
    }

    @MainActor
    func testLaunchArgumentsAreDebugOnly() {
        let vm = RulerViewModel.fromLaunchArguments(["ArRuler", "--uitest", "--uitest-practice"])
        #if DEBUG
        XCTAssertTrue(vm.developerTools)
        XCTAssertTrue(vm.isPractice)
        #else
        XCTAssertFalse(vm.developerTools)
        XCTAssertFalse(vm.isPractice)
        #endif
    }
}
