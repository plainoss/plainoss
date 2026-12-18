import ArRulerShared
import PlainOssSnapshotTesting
import SwiftUI
import UIKit
import XCTest
@testable import ArRuler

final class SnapshotTests: XCTestCase {
    private let width: Int32 = 1080
    private let height: Int32 = 2400

    private func sampleRecords() -> [MeasurementRecord] {
        [
            MeasurementRecord(
                id: "rec-1",
                timestamp: 1_760_000_000_000,
                mode: .distance,
                value: 1.42,
                unit: .meters,
                angleUnit: .degrees,
                points: [Point3D.companion.ZERO, Point3D(x: 1.42, y: 0.0, z: 0.0)],
                label: "Kitchen counter",
                hasPhoto: false
            ),
            MeasurementRecord(
                id: "rec-2",
                timestamp: 1_760_000_060_000,
                mode: .area,
                value: 12.0,
                unit: .meters,
                angleUnit: .degrees,
                points: [
                    Point3D.companion.ZERO,
                    Point3D(x: 4.0, y: 0.0, z: 0.0),
                    Point3D(x: 4.0, y: 0.0, z: 3.0),
                    Point3D(x: 0.0, y: 0.0, z: 3.0),
                ],
                label: "Living room rug",
                hasPhoto: false
            ),
            MeasurementRecord(
                id: "rec-3",
                timestamp: 1_760_000_120_000,
                mode: .angle,
                value: 90.0,
                unit: .meters,
                angleUnit: .degrees,
                points: [
                    Point3D(x: 1.0, y: 0.0, z: 0.0),
                    Point3D.companion.ZERO,
                    Point3D(x: 0.0, y: 0.0, z: 1.0),
                ],
                label: "Wall corner",
                hasPhoto: false
            ),
        ]
    }

    private func makeState(
        mode: MeasurementMode = .distance,
        frame: ArFrame,
        detailsExpanded: Bool = false,
        history: [MeasurementRecord] = []
    ) -> RulerUiState {
        RulerUiState(
            mode: mode,
            unit: .meters,
            angleUnit: .degrees,
            history: history,
            historyLimit: 20,
            needsHistoryLimitChoice: false,
            pendingLimit: nil,
            saving: false,
            sharingPhoto: false,
            photoShareError: false,
            cameraGranted: true,
            permissionAsked: true,
            cameraError: nil,
            cameraUnauthorized: false,
            frame: frame,
            developerTools: false,
            practiceEnabled: false,
            practiceSnapshot: MeasurementSnapshot(mode: mode, points: [], areaClosed: false),
            practiceSelectedPoint: nil,
            practiceBounds: [],
            practiceTarget: Point3D.companion.ZERO,
            snapToGrid: true,
            activeSheet: nil,
            detailsExpanded: detailsExpanded,
            showClearHistoryConfirm: false,
            pendingDelete: nil
        )
    }

    private func distanceFrame() -> ArFrame {
        ArFrame(
            points: [Point3D.companion.ZERO, Point3D(x: 1.42, y: 0.0, z: 0.0)],
            projectedPoints: [
                ScreenPoint(x: 280, y: 1080, visible: true),
                ScreenPoint(x: 800, y: 1080, visible: true),
            ],
            target: Point3D(x: 0.71, y: 0.0, z: 0.0),
            targetScreen: ScreenPoint(x: 540, y: 1200, visible: true),
            tracking: true,
            status: ArTextArStatusSurfaceFound(),
            width: width,
            height: height,
            anchorsTracking: true,
            selectedPointIndex: nil,
            mode: .distance,
            clipPoints: [
                ClipPoint(x: -0.48, y: 0.1, z: 0.0, w: 1.0),
                ClipPoint(x: 0.48, y: 0.1, z: 0.0, w: 1.0),
            ],
            targetClipPoint: ClipPoint(x: 0.0, y: 0.0, z: 0.0, w: 1.0),
            areaClosed: false
        )
    }

    @MainActor
    func testStandardSnapshotMatrixAndAccessibility() throws {
        let state = makeState(mode: .distance, frame: distanceFrame(), detailsExpanded: false)
        let arLocale = Locale(identifier: "ar")

        for device in SnapshotDevice.allCases {
            var captured: [String: Data] = [:]
            for preset in SnapshotPreset.standardMatrix {
                let locale = (preset.name == "rtl") ? arLocale : Locale(identifier: "en")
                let url = try SnapshotHarness.capture(
                    name: "ruler",
                    device: device,
                    preset: preset,
                    testCase: self
                ) {
                    RulerRootView(
                        state: state,
                        cameraView: nil,
                        toastMessage: nil,
                        loadPhotoData: { _ in nil },
                        onAction: { _ in }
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

    @MainActor
    func testAppStoreScreenshots() throws {
        let distanceState = makeState(mode: .distance, frame: distanceFrame())

        let pathFrame = ArFrame(
            points: [
                Point3D.companion.ZERO,
                Point3D(x: 1.5, y: 0.0, z: 0.0),
                Point3D(x: 1.5, y: 0.0, z: 2.0),
            ],
            projectedPoints: [
                ScreenPoint(x: 220, y: 760, visible: true),
                ScreenPoint(x: 540, y: 580, visible: true),
                ScreenPoint(x: 860, y: 740, visible: true),
            ],
            target: Point3D(x: 0.5, y: 0.0, z: 2.0),
            targetScreen: ScreenPoint(x: 540, y: 1200, visible: true),
            tracking: true,
            status: ArTextArStatusSurfaceFound(),
            width: width,
            height: height,
            anchorsTracking: true,
            selectedPointIndex: nil,
            mode: .path,
            clipPoints: [
                ClipPoint(x: -0.58, y: 0.36, z: 0.0, w: 1.0),
                ClipPoint(x: 0.0, y: 0.50, z: 0.0, w: 1.0),
                ClipPoint(x: 0.58, y: 0.38, z: 0.0, w: 1.0),
            ],
            targetClipPoint: ClipPoint(x: 0.0, y: 0.0, z: 0.0, w: 1.0),
            areaClosed: false
        )
        let pathState = makeState(mode: .path, frame: pathFrame, detailsExpanded: true)

        let areaFrame = ArFrame(
            points: [
                Point3D.companion.ZERO,
                Point3D(x: 4.0, y: 0.0, z: 0.0),
                Point3D(x: 4.0, y: 0.0, z: 3.0),
                Point3D(x: 0.0, y: 0.0, z: 3.0),
            ],
            projectedPoints: [
                ScreenPoint(x: 280, y: 880, visible: true),
                ScreenPoint(x: 800, y: 880, visible: true),
                ScreenPoint(x: 840, y: 1280, visible: true),
                ScreenPoint(x: 240, y: 1280, visible: true),
            ],
            target: Point3D(x: 2.0, y: 0.0, z: 1.5),
            targetScreen: ScreenPoint(x: 540, y: 1200, visible: true),
            tracking: true,
            status: ArTextArStatusSurfaceFound(),
            width: width,
            height: height,
            anchorsTracking: true,
            selectedPointIndex: nil,
            mode: .area,
            clipPoints: [
                ClipPoint(x: -0.48, y: 0.26, z: 0.0, w: 1.0),
                ClipPoint(x: 0.48, y: 0.26, z: 0.0, w: 1.0),
                ClipPoint(x: 0.56, y: -0.06, z: 0.0, w: 1.0),
                ClipPoint(x: -0.56, y: -0.06, z: 0.0, w: 1.0),
            ],
            targetClipPoint: ClipPoint(x: 0.0, y: 0.0, z: 0.0, w: 1.0),
            areaClosed: true
        )
        let areaState = makeState(mode: .area, frame: areaFrame)

        let angleFrame = ArFrame(
            points: [
                Point3D(x: 1.0, y: 0.0, z: 0.0),
                Point3D.companion.ZERO,
                Point3D(x: 0.0, y: 0.0, z: 1.0),
            ],
            projectedPoints: [
                ScreenPoint(x: 280, y: 1180, visible: true),
                ScreenPoint(x: 540, y: 920, visible: true),
                ScreenPoint(x: 800, y: 1180, visible: true),
            ],
            target: Point3D.companion.ZERO,
            targetScreen: ScreenPoint(x: 540, y: 1200, visible: true),
            tracking: true,
            status: ArTextArStatusSurfaceFound(),
            width: width,
            height: height,
            anchorsTracking: true,
            selectedPointIndex: nil,
            mode: .angle,
            clipPoints: [
                ClipPoint(x: -0.48, y: 0.02, z: 0.0, w: 1.0),
                ClipPoint(x: 0.0, y: 0.24, z: 0.0, w: 1.0),
                ClipPoint(x: 0.48, y: 0.02, z: 0.0, w: 1.0),
            ],
            targetClipPoint: ClipPoint(x: 0.0, y: 0.0, z: 0.0, w: 1.0),
            areaClosed: false
        )
        let angleState = makeState(mode: .angle, frame: angleFrame)

        let shots: [(String, RulerUiState)] = [
            ("01-distance", distanceState),
            ("02-path", pathState),
            ("03-area", areaState),
            ("04-angle", angleState),
        ]

        let records = sampleRecords()
        let settingsState = makeState(mode: .distance, frame: distanceFrame(), history: records)

        for device in SnapshotDevice.allCases {
            for (name, st) in shots {
                try SnapshotHarness.capture(name: name, device: device, preset: .dark, testCase: self) {
                    RulerRootView(
                        state: st,
                        cameraView: nil,
                        toastMessage: nil,
                        loadPhotoData: { _ in nil },
                        onAction: { _ in }
                    )
                }
            }
            try SnapshotHarness.capture(name: "05-history", device: device, preset: .dark, testCase: self) {
                HistorySheetView(
                    records: records,
                    limit: 20,
                    onRename: { _, _ in },
                    onCopy: { _ in },
                    onShareText: { _ in },
                    onSharePhoto: { _ in },
                    onDelete: { _ in },
                    onClear: {},
                    loadPhotoData: { _ in nil },
                    onDismiss: {}
                )
            }
            try SnapshotHarness.capture(name: "06-settings", device: device, preset: .dark, testCase: self) {
                SettingsSheetView(
                    state: settingsState,
                    onAction: { _ in },
                    onDismiss: {}
                )
            }
        }
    }

    func testLocalizedStringsAndPlatformSplitsResolveCleanly() {
        let oneDist = RulerStrings.pluralStringArg("measure_distance_count", count: 1)
        let twoDist = RulerStrings.pluralStringArg("measure_distance_count", count: 2)
        XCTAssertFalse(oneDist.contains("%"))
        XCTAssertFalse(twoDist.contains("%"))
        XCTAssertTrue(oneDist.contains("1"))
        XCTAssertTrue(twoDist.contains("2"))

        let summary1 = RulerStrings.historyRecordSummary(mode: .distance, pointCount: 1)
        let summary4 = RulerStrings.historyRecordSummary(mode: .area, pointCount: 4)
        XCTAssertFalse(summary1.contains("%"))
        XCTAssertFalse(summary4.contains("%"))
        XCTAssertTrue(summary1.contains("1"))
        XCTAssertTrue(summary4.contains("4"))

        let guidance = RulerStrings.localized("settings_guidance_body")
        XCTAssertFalse(guidance.contains("Android"))
        XCTAssertTrue(guidance.contains("iOS"))
        XCTAssertFalse(guidance.lowercased().contains("phone"))

        let camDisabled = RulerStrings.localized("ar_error_camera_disabled")
        XCTAssertFalse(camDisabled.contains("Android"))
    }

    func testMeasurementPhotoRendererProducesValidJpegAndThumbnail() {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let sourceImage = UIGraphicsImageRenderer(size: CGSize(width: 400, height: 800), format: format).image { ctx in
            UIColor(red: 0.25, green: 0.35, blue: 0.45, alpha: 1.0).setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: 400, height: 800))
        }
        let points = [Point3D.companion.ZERO, Point3D(x: 1.5, y: 0.0, z: 0.0)]
        let frame = ArFrame(
            points: points,
            projectedPoints: [
                ScreenPoint(x: 100, y: 400, visible: true),
                ScreenPoint(x: 300, y: 400, visible: true),
            ],
            target: nil,
            targetScreen: nil,
            tracking: true,
            status: ArTextArStatusSurfaceFound(),
            width: 400,
            height: 800,
            anchorsTracking: true,
            selectedPointIndex: nil,
            mode: .distance,
            clipPoints: [
                ClipPoint(x: -0.5, y: 0.0, z: 0.0, w: 1.0),
                ClipPoint(x: 0.5, y: 0.0, z: 0.0, w: 1.0),
            ],
            targetClipPoint: nil,
            areaClosed: false
        )
        let record = MeasurementRecord(
            id: "test-photo",
            timestamp: 1_760_000_000_000,
            mode: .distance,
            value: 1.5,
            unit: .meters,
            angleUnit: .degrees,
            points: points,
            label: "Test",
            hasPhoto: true
        )
        let jpeg = MeasurementPhotoRenderer.renderJpeg(
            image: sourceImage,
            frame: frame,
            record: record,
            displayScale: 2.0
        )
        XCTAssertNotNil(jpeg)
        XCTAssertGreaterThan(jpeg?.count ?? 0, 1000)
        if let jpeg {
            let thumb = PhotoThumbnailLoader.loadThumbnail(data: jpeg, maxSize: 120)
            XCTAssertNotNil(thumb)
            XCTAssertLessThanOrEqual(max(thumb?.size.width ?? 0, thumb?.size.height ?? 0), 240)
        }
    }
}
