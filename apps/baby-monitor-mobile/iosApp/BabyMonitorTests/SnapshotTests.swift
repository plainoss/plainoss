import BabyMonitorCore
import PlainOssSnapshotTesting
import SwiftUI
import XCTest
@testable import BabyMonitor

@MainActor
final class SnapshotTests: XCTestCase {
    private static let outputDir = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent()
        .appendingPathComponent("__Snapshots__", isDirectory: true)

    private func captureBothDevices<V: View>(
        name: String,
        @ViewBuilder content: () -> V
    ) throws {
        for device in [SnapshotDevice.iphone69, SnapshotDevice.ipad13] {
            let url = try SnapshotHarness.capture(
                name: name,
                device: device,
                preset: .dark,
                outputDirectory: Self.outputDir,
                testCase: self,
                content: content
            )
            XCTAssertTrue(FileManager.default.fileExists(atPath: url.path), "Missing snapshot at \(url.path)")
        }
    }

    func testRoleChoiceSnapshots() throws {
        let model = AppModel(preview: true)
        try captureBothDevices(name: "role_choice") {
            RoleChoiceView(model: model)
        }
    }

    func testNurserySnapshots() throws {
        let model = AppModel(preview: true)
        model.role = .baby
        model.isListening = true
        model.pendingPairingName = "Parent iPhone"
        model.pendingPairingCheck = "4829"
        try captureBothDevices(name: "nursery_listening") {
            NurseryView(model: model)
        }
    }

    func testParentSnapshots() throws {
        let model = AppModel(preview: true)
        model.role = .parent
        model.sessionState = .quiet
        model.heard = .quiet
        try captureBothDevices(name: "parent_quiet") {
            ParentView(model: model)
        }

        model.isMonitoring = true
        model.sessionState = .alert
        model.heard = .crying
        model.alertStartedAtMs = Int64(Date().timeIntervalSince1970 * 1_000) - 42_000
        try captureBothDevices(name: "parent_alert") {
            ParentView(model: model)
        }
    }
}
