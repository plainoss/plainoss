import AVFoundation
import Foundation
import Observation
import SwiftUI
import UIKit
import ArRulerCore

public enum RulerSheet: String, Identifiable {
    case history
    case units
    case settings

    public var id: String { rawValue }
}

@Observable
@MainActor
public final class RulerViewModel {
    public let ar = ARKitSessionController()
    public let store: MeasurementStore
    public let developerTools: Bool

    public var frame = ArFrameSnapshot()
    public var cameraGranted: Bool = false
    public var cameraErrorKey: String?
    public var practiceEnabled: Bool = false

    public var mode: MeasurementMode = .distance {
        didSet {
            guard mode != oldValue else { return }
            detailsExpanded = false
            ar.mode = mode
            ar.clear()
            practiceSnapshot = practiceSnapshot.withMode(mode)
            practiceBounds = []
            practiceSelectedPoint = nil
            triggerSelectionHaptic()
        }
    }

    public var unit: DistanceUnit {
        didSet {
            store.unit = unit
            ar.unit = unit
        }
    }

    public var angleUnit: AngleUnit {
        didSet { store.angleUnit = angleUnit }
    }

    public var history: [MeasurementRecord] = []
    public var historyLimit: Int
    public var choosingInitialLimit: Bool
    public var pendingLimit: Int?

    public var saving: Bool = false
    public var sharingPhoto: Bool = false
    public var photoShareError: Bool = false
    public var showClearHistoryConfirm: Bool = false
    public var permissionAttempted: Bool

    public var practiceSnapshot = MeasurementSnapshot(mode: .distance)
    public var practiceSelectedPoint: Int?
    public var practiceBounds: [Point3D] = []
    public var practiceTarget = Point3D.zero
    public var snapToGridEnabled: Bool = true

    public var activeSheet: RulerSheet?
    public var detailsExpanded: Bool = false
    public var toastMessage: String?
    public var toastActionLabel: String?
    public var toastAction: (() -> Void)?

    public static let captureTimeoutSeconds: TimeInterval = 3.0
    public static let maxAnchors = 128
    private static var isRunningUnitTests: Bool {
        #if DEBUG
        return NSClassFromString("XCTestCase") != nil && !ProcessInfo.processInfo.arguments.contains("--uitest")
        #else
        return false
        #endif
    }

    private var toastTask: Task<Void, Never>?
    private var captureTimeoutTask: Task<Void, Never>?
    private var isActive = false
    private let isPreviewOrTest: Bool
    private let isUITest: Bool
    private let selectionHaptic = UISelectionFeedbackGenerator()
    private let impactHaptic = UIImpactFeedbackGenerator(style: .medium)

    public var isPractice: Bool {
        developerTools && practiceEnabled
    }

    public var snapshot: MeasurementSnapshot {
        if isPractice { return practiceSnapshot }
        return MeasurementSnapshot(
            mode: mode,
            points: frame.mode == mode ? frame.points : [],
            areaClosed: frame.mode == mode && frame.areaClosed
        )
    }

    public var canMeasure: Bool {
        if isPractice { return true }
        return cameraGranted && cameraErrorKey == nil && frame.mode == mode && frame.tracking && frame.anchorsTracking
    }

    public var target: Point3D? {
        isPractice ? practiceTarget : frame.target
    }

    public var selectedPoint: Int? {
        isPractice ? practiceSelectedPoint : frame.selectedPointIndex
    }

    public var preview: MeasurementSnapshot {
        if !isPractice, let sel = selectedPoint, let tgt = target, canMeasure {
            return snapshot.movePoint(at: sel, to: tgt)
        }
        if !isPractice, !snapshot.isComplete, !snapshot.points.isEmpty, let tgt = target, canMeasure {
            return snapshot.addPoint(tgt)
        }
        return snapshot
    }

    public var hasPreview: Bool {
        preview != snapshot
    }

    public init(
        store: MeasurementStore? = nil,
        developerTools: Bool? = nil,
        isPreviewOrTest: Bool = false,
        isUITest: Bool = false
    ) {
        let resolvedStore = store ?? MeasurementStore()
        self.store = resolvedStore
        self.isPreviewOrTest = isPreviewOrTest
        #if DEBUG
        self.isUITest = isUITest
        self.developerTools = developerTools ?? true
        #else
        self.isUITest = false
        self.developerTools = false
        #endif
        self.unit = resolvedStore.unit
        self.ar.unit = resolvedStore.unit
        self.angleUnit = resolvedStore.angleUnit
        self.history = resolvedStore.loadHistory()
        self.historyLimit = resolvedStore.historyLimit
        self.choosingInitialLimit = resolvedStore.needsHistoryLimitChoice
        self.permissionAttempted = resolvedStore.permissionAsked

        if !isPreviewOrTest && !isUITest && !Self.isRunningUnitTests {
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            self.cameraGranted = (status == .authorized)
            if status == .denied || status == .restricted {
                self.permissionAttempted = true
            }
            ar.onFrame = { [weak self] newFrame in
                self?.frame = newFrame
            }
            ar.onError = { [weak self] key in
                self?.cameraErrorKey = key
            }
            ar.onPointAdded = { [weak self] in
                self?.triggerImpactHaptic()
            }
        }
    }

    // MARK: - Lifecycle & Permissions

    public func onAppear() {
        isActive = true
        guard !isPreviewOrTest && !isUITest && !Self.isRunningUnitTests else { return }
        UIApplication.shared.isIdleTimerDisabled = true
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        cameraGranted = (status == .authorized)
        if status == .denied || status == .restricted {
            permissionAttempted = true
        }
        if !cameraGranted && !store.permissionAsked && status == .notDetermined {
            requestCameraPermission()
        } else if cameraGranted {
            startCamera(retry: false)
        }
    }

    public func onDisappear() {
        isActive = false
        guard !isPreviewOrTest && !isUITest && !Self.isRunningUnitTests else { return }
        UIApplication.shared.isIdleTimerDisabled = false
        ar.pause()
    }

    public func onScenePhaseChange(_ phase: ScenePhase) {
        guard !isPreviewOrTest && !isUITest && !Self.isRunningUnitTests else { return }
        switch phase {
        case .active:
            isActive = true
            UIApplication.shared.isIdleTimerDisabled = true
            let prev = cameraGranted
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            cameraGranted = (status == .authorized)
            if status == .denied || status == .restricted {
                permissionAttempted = true
            }
            startCamera(retry: cameraGranted && !prev)
        case .inactive, .background:
            isActive = false
            UIApplication.shared.isIdleTimerDisabled = false
            ar.pause()
        @unknown default:
            break
        }
    }

    public func requestCameraPermission() {
        store.permissionAsked = true
        permissionAttempted = true
        if isUITest {
            cameraGranted = false
            return
        }
        AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.cameraGranted = granted
                if granted {
                    self.startCamera(retry: true)
                }
            }
        }
    }

    public func startCamera(retry: Bool = false) {
        if isUITest {
            if cameraGranted && !isPractice {
                cameraErrorKey = "ar_error_unsupported_arkit"
            }
            return
        }
        if cameraGranted && !isPractice && isActive && (cameraErrorKey == nil || retry) {
            cameraErrorKey = nil
            ar.resume()
        }
    }

    public func setPractice(_ enabled: Bool) {
        let next = developerTools && enabled
        guard next != practiceEnabled else { return }
        ar.clear()
        frame = ArFrameSnapshot()
        practiceEnabled = next
        practiceSelectedPoint = nil
        if next {
            ar.pause()
        } else {
            startCamera(retry: true)
        }
    }

    public func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    // MARK: - Measurement Actions

    public func addPoint() {
        if isPractice {
            if let sel = selectedPoint {
                practiceSnapshot = practiceSnapshot.movePoint(at: sel, to: practiceTarget, snap: snapToGridEnabled)
            } else {
                let startsFresh = (practiceSnapshot.mode == .area && practiceSnapshot.areaClosed)
                    || (practiceSnapshot.mode.maximumPoints.map { practiceSnapshot.points.count >= $0 } ?? false)
                if !startsFresh && practiceSnapshot.points.count >= Self.maxAnchors {
                    showToast(L10n.format("ar_place_max_points", default: "This measurement has %@ points. Save it, then start a new one.", "\(Self.maxAnchors)"))
                    return
                }
                practiceSnapshot = practiceSnapshot.addPoint(practiceTarget, snap: snapToGridEnabled)
            }
            practiceSelectedPoint = nil
            triggerImpactHaptic()
        } else {
            ar.requestAddPoint()
        }
    }

    public func placeAt(pixelX: Float, pixelY: Float) {
        if canMeasure && !isPractice {
            ar.requestAddPoint(pixelX: pixelX, pixelY: pixelY)
        }
    }

    public func tapPracticePoint(_ point: Point3D) {
        practiceTarget = snapToGridEnabled ? ArRulerCore.snapToGrid(point) : point
        if let sel = selectedPoint {
            practiceSnapshot = practiceSnapshot.movePoint(at: sel, to: practiceTarget, snap: snapToGridEnabled)
        } else {
            let startsFresh = (practiceSnapshot.mode == .area && practiceSnapshot.areaClosed)
                || (practiceSnapshot.mode.maximumPoints.map { practiceSnapshot.points.count >= $0 } ?? false)
            if !startsFresh && practiceSnapshot.points.count >= Self.maxAnchors {
                showToast(L10n.format("ar_place_max_points", default: "This measurement has %@ points. Save it, then start a new one.", "\(Self.maxAnchors)"))
                return
            }
            practiceSnapshot = practiceSnapshot.addPoint(practiceTarget, snap: snapToGridEnabled)
        }
        practiceSelectedPoint = nil
        triggerImpactHaptic()
    }

    public func undo() {
        if isPractice {
            practiceSnapshot = practiceSnapshot.undo()
            practiceSelectedPoint = nil
        } else {
            ar.undo()
        }
    }

    public func clear() {
        guard !snapshot.points.isEmpty else { return }
        if isPractice {
            let previous = practiceSnapshot
            practiceSnapshot = practiceSnapshot.clear()
            practiceSelectedPoint = nil
            showToast(
                L10n.string("measure_cleared", default: "Cleared"),
                actionLabel: L10n.string("measure_undo", default: "Undo")
            ) { [weak self] in
                guard let self else { return }
                self.practiceSnapshot = previous
                self.practiceSelectedPoint = nil
            }
        } else {
            ar.clear()
            showToast(
                L10n.string("measure_cleared", default: "Cleared"),
                actionLabel: L10n.string("measure_undo", default: "Undo")
            ) { [weak self] in
                self?.ar.restoreCleared()
            }
        }
    }

    public func closeArea() {
        guard snapshot.canCloseArea && canMeasure && selectedPoint == nil else { return }
        if isPractice {
            practiceSnapshot = practiceSnapshot.closeArea()
        } else {
            ar.closeArea()
        }
        triggerImpactHaptic()
    }

    public func selectPoint(_ index: Int) {
        detailsExpanded = false
        if selectedPoint == index {
            cancelMove()
            return
        }
        if isPractice {
            guard practiceSnapshot.points.indices.contains(index) else { return }
            practiceSelectedPoint = index
            practiceTarget = practiceSnapshot.points[index]
        } else {
            ar.requestSelectPoint(index)
        }
        triggerSelectionHaptic()
    }

    public func cancelMove() {
        if isPractice {
            practiceSelectedPoint = nil
        } else {
            ar.requestCancelSelection()
        }
    }

    public func loadPreset(_ preset: MeasurementPreset) {
        setPractice(true)
        mode = preset.mode
        practiceSnapshot = preset.snapshot()
        practiceSelectedPoint = nil
        practiceBounds = preset.points
        activeSheet = nil
    }

    // MARK: - Save & History

    public func saveCurrent() {
        if choosingInitialLimit {
            activeSheet = .settings
            showToast(L10n.string("history_choose_limit_first", default: "Choose a history limit first."))
            return
        }
        guard !saving, snapshot.canSave, canMeasure, selectedPoint == nil else { return }
        saving = true
        let defaultName = isPractice
            ? L10n.string("dev_practice_name", default: "Practice measurement")
            : L10n.string("measure_default_name", default: "Measurement")
        let captureUnit = unit
        let captureAngleUnit = angleUnit
        let currentHistory = history
        let currentLimit = historyLimit

        if isPractice {
            let record = MeasurementRecord(
                id: UUID().uuidString,
                timestamp: Int64(Date().timeIntervalSince1970 * 1000),
                mode: snapshot.mode,
                value: snapshot.value,
                unit: captureUnit,
                angleUnit: captureAngleUnit,
                points: snapshot.points,
                label: defaultName,
                hasPhoto: false
            )
            do {
                history = try store.saveMeasurement(record: record, jpegData: nil, history: currentHistory, limit: currentLimit)
                triggerImpactHaptic()
                showToast(L10n.format("measure_saved", default: "Saved %@", record.formatted))
            } catch {
                showToast(L10n.string("measure_save_failed", default: "Could not save measurement."))
            }
            saving = false
            return
        }

        let capturedMode = snapshot.mode
        captureTimeoutTask?.cancel()
        captureTimeoutTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(Self.captureTimeoutSeconds))
            guard !Task.isCancelled, let self, self.saving else { return }
            self.ar.cancelCapture()
        }
        ar.requestCapture { [weak self] result in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.captureTimeoutTask?.cancel()
                self.captureTimeoutTask = nil
                defer { self.saving = false }
                switch result {
                case .success(let payload):
                    let snap = MeasurementSnapshot(mode: capturedMode, points: payload.frame.points, areaClosed: payload.frame.areaClosed)
                    guard snap.canSave else {
                        self.showToast(L10n.string("measure_save_failed", default: "Could not save measurement."))
                        return
                    }
                    let record = MeasurementRecord(
                        id: UUID().uuidString,
                        timestamp: Int64(Date().timeIntervalSince1970 * 1000),
                        mode: snap.mode,
                        value: snap.value,
                        unit: captureUnit,
                        angleUnit: captureAngleUnit,
                        points: snap.points,
                        label: defaultName,
                        hasPhoto: true
                    )
                    var segLabels: [Int: String] = [:]
                    for seg in measuredSegments(mode: record.mode, points: record.points) {
                        segLabels[seg.startIndex] = L10n.format(
                            "measure_segment_label",
                            default: "%@–%@ · %@",
                            "\(seg.startIndex + 1)",
                            "\(seg.endIndex + 1)",
                            formatDistance(seg.length, unit: record.unit)
                        )
                    }
                    let modeLabel = Self.modeLocalizedName(record.mode)
                    let summary: String
                    if record.mode == .distance && record.points.count > 2 {
                        let c = record.points.count / 2
                        summary = L10n.plural("measure_distance_count", count: c, default: "\(c) distances", "\(c)")
                    } else if record.mode == .path {
                        summary = L10n.format("measure_photo_path_total", default: "Path · %@", record.formatted)
                    } else {
                        summary = L10n.format("measure_photo_summary", default: "%@ · %@", modeLabel, record.formatted)
                    }
                    let store = self.store
                    let jpegData = payload.jpegData
                    let payloadFrame = payload.frame
                    let capturedSegLabels = segLabels
                    let saveResult: Result<[MeasurementRecord], Error> = await Task.detached(priority: .userInitiated) {
                        let annotated = MeasurementPhotoRenderer.render(
                            cameraJpeg: jpegData,
                            frame: payloadFrame,
                            record: record,
                            summary: summary,
                            segmentLabels: capturedSegLabels
                        ) ?? jpegData
                        return Result {
                            try store.saveMeasurement(
                                record: record,
                                jpegData: annotated,
                                history: currentHistory,
                                limit: currentLimit
                            )
                        }
                    }.value
                    switch saveResult {
                    case .success(let updatedHistory):
                        self.history = updatedHistory
                        self.triggerImpactHaptic()
                        self.showToast(L10n.format("measure_saved", default: "Saved %@", record.formatted))
                    case .failure:
                        self.showToast(L10n.string("measure_save_failed", default: "Could not save measurement."))
                    }
                case .failure:
                    self.showToast(L10n.string("measure_save_failed", default: "Could not save measurement."))
                }
            }
        }
    }

    public func updateHistory(_ records: [MeasurementRecord], limit: Int? = nil) {
        guard !saving else { return }
        do {
            history = try store.saveHistory(records, limit: limit)
            historyLimit = store.historyLimit
            choosingInitialLimit = store.needsHistoryLimitChoice
            pendingLimit = nil
        } catch {
            showToast(L10n.string("history_update_failed", default: "Could not update history."))
        }
    }

    public func renameRecord(id: String, name: String) {
        let trimmed = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        guard !trimmed.isEmpty else { return }
        let updated = history.map { record in
            var copy = record
            if copy.id == id { copy.label = trimmed }
            return copy
        }
        updateHistory(updated)
    }

    public func deleteRecord(id: String) {
        updateHistory(history.filter { $0.id != id })
    }

    public func clearHistory() {
        updateHistory([])
    }

    public func copyText(_ text: String) {
        MeasurementSharing.copyText(text)
        showToast(L10n.string("share_copied", default: "Copied"))
    }

    public func sharePhoto(_ record: MeasurementRecord) {
        guard !sharingPhoto else { return }
        sharingPhoto = true
        let store = self.store
        let recordId = record.id
        let caption = L10n.format(
            "share_photo_text",
            default: "%@ — %@: %@",
            record.label,
            Self.modeLocalizedName(record.mode),
            record.formatted
        )
        Task { @MainActor [weak self] in
            let image = await Task.detached(priority: .userInitiated) {
                store.loadPhotoImage(id: recordId, maxSize: 1600)
            }.value
            guard let self else { return }
            self.sharingPhoto = false
            guard let image else {
                self.photoShareError = true
                return
            }
            MeasurementSharing.sharePhoto(image: image, caption: caption)
        }
    }

    public func showToast(_ message: String, actionLabel: String? = nil, action: (() -> Void)? = nil) {
        toastTask?.cancel()
        withAnimation(.easeOut(duration: 0.2)) {
            toastMessage = message
            toastActionLabel = actionLabel
            toastAction = action
        }
        if !isPreviewOrTest {
            UIAccessibility.post(notification: .announcement, argument: message)
        }
        let duration: TimeInterval = action != nil ? 4.0 : 2.4
        toastTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(duration))
            guard !Task.isCancelled else { return }
            withAnimation(.easeIn(duration: 0.2)) {
                self?.toastMessage = nil
                self?.toastActionLabel = nil
                self?.toastAction = nil
            }
        }
    }

    public func performToastAction() {
        let action = toastAction
        toastTask?.cancel()
        withAnimation(.easeIn(duration: 0.15)) {
            toastMessage = nil
            toastActionLabel = nil
            toastAction = nil
        }
        action?()
    }

    public static func modeLocalizedName(_ mode: MeasurementMode) -> String {
        switch mode {
        case .distance: L10n.string("mode_distance", default: "Distance")
        case .path: L10n.string("mode_path", default: "Path")
        case .area: L10n.string("mode_area", default: "Area")
        case .angle: L10n.string("mode_angle", default: "Angle")
        }
    }

    public static func unitLocalizedName(_ unit: DistanceUnit) -> String {
        switch unit {
        case .meters: L10n.string("unit_meters", default: "Meters")
        case .centimeters: L10n.string("unit_centimeters", default: "Centimeters")
        case .millimeters: L10n.string("unit_millimeters", default: "Millimeters")
        case .inches: L10n.string("unit_inches", default: "Inches")
        case .feet: L10n.string("unit_feet", default: "Feet")
        case .yards: L10n.string("unit_yards", default: "Yards")
        }
    }

    public func instructionText() -> String {
        if !frame.tracking || !frame.anchorsTracking {
            return localizedFrameStatus()
        }
        if let selected = selectedPoint {
            return L10n.format("measure_guide_move_point", default: "Move point %@: aim, then tap Move", "\(selected + 1)")
        }
        if mode == .area && snapshot.areaClosed {
            return L10n.string("measure_guide_area_closed", default: "Area closed · Save it or tap + to start another")
        }
        if snapshot.canCloseArea {
            return L10n.string("measure_hint_close_area", default: "Tap point 1 or Close area to preview total")
        }
        if target == nil {
            return L10n.string("measure_guide_find_surface", default: "Move slowly over a textured surface")
        }
        if mode == .distance && snapshot.isComplete {
            return L10n.string("measure_guide_distances_done", default: "Save all distances, or tap + to start another")
        }
        if mode == .distance && snapshot.points.count % 2 == 1 {
            return L10n.format("measure_guide_distance_end", default: "Place the end of distance %@", "\(snapshot.points.count / 2 + 1)")
        }
        if snapshot.isComplete {
            return L10n.string("measure_guide_ready", default: "Measurement ready. Save it or start a new one.")
        }
        if snapshot.points.isEmpty {
            return L10n.string("measure_guide_start", default: "Tap a surface or + to place your starting point")
        }
        if mode == .angle && snapshot.points.count == 1 {
            return L10n.string("measure_guide_angle_vertex", default: "Place the vertex of your angle")
        }
        if mode == .angle {
            return L10n.string("measure_guide_angle_arm", default: "Place the end of the second arm")
        }
        if mode == .area {
            return L10n.string("measure_guide_area_corner", default: "Place the next point on the same flat surface")
        }
        return L10n.string("measure_guide_next", default: "Tap a surface or + to place the next point")
    }

    public func localizedFrameStatus() -> String {
        let fallback = "Move your phone slowly to find a surface."
        let template = L10n.string(frame.statusKey, default: fallback)
        if frame.statusArgs.isEmpty {
            return template
        }
        return String(format: template, locale: Locale.current, arguments: frame.statusArgs)
    }

    // MARK: - UI Testing Support

    public static func fromLaunchArguments(_ args: [String] = CommandLine.arguments) -> RulerViewModel {
        #if DEBUG
        guard args.contains("--uitest") else {
            return RulerViewModel(isPreviewOrTest: isRunningUnitTests)
        }
        let suiteName = "app.plainoss.arruler.uitest"
        let defaults = UserDefaults(suiteName: suiteName) ?? .standard
        defaults.removePersistentDomain(forName: suiteName)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("arruler-uitest", isDirectory: true)
        try? FileManager.default.removeItem(at: dir)
        let store = MeasurementStore(defaults: defaults, photoDirectory: dir)
        let vm = RulerViewModel(store: store, developerTools: true, isPreviewOrTest: false, isUITest: true)

        if args.contains("--uitest-camera-denied") {
            vm.cameraGranted = false
            vm.permissionAttempted = true
            store.permissionAsked = true
        } else if args.contains("--uitest-camera-unavailable") {
            vm.cameraGranted = true
            vm.cameraErrorKey = "ar_error_unsupported_arkit"
        } else if args.contains("--uitest-camera-can-ask") {
            vm.cameraGranted = false
            vm.permissionAttempted = false
        }

        if args.contains("--uitest-practice") {
            vm.practiceEnabled = true
        }

        if let modeArg = args.first(where: { $0.hasPrefix("--uitest-mode=") }) {
            let raw = String(modeArg.dropFirst("--uitest-mode=".count)).uppercased()
            if let parsed = MeasurementMode(rawValue: raw) {
                vm.mode = parsed
            }
        }

        if let presetArg = args.first(where: { $0.hasPrefix("--uitest-preset=") }) {
            let id = String(presetArg.dropFirst("--uitest-preset=".count))
            if let preset = MeasurementPresets.all.first(where: { $0.id == id }) {
                vm.loadPreset(preset)
            }
        }

        if args.contains("--uitest-details") {
            vm.detailsExpanded = true
        }

        if args.contains("--uitest-seeded") {
            seedUITestHistory(vm: vm, store: store, args: args)
        }

        if let sheetArg = args.first(where: { $0.hasPrefix("--uitest-sheet=") }) {
            let raw = String(sheetArg.dropFirst("--uitest-sheet=".count))
            vm.activeSheet = RulerSheet(rawValue: raw)
        }

        return vm
        #else
        return RulerViewModel()
        #endif
    }

    #if DEBUG
    private static func seedUITestHistory(vm: RulerViewModel, store: MeasurementStore, args: [String]) {
        let baseTs: Int64 = 1_764_590_400_000
        var records: [MeasurementRecord] = []
        let targetCount: Int = {
            if let countArg = args.first(where: { $0.hasPrefix("--uitest-seed-count=") }),
               let n = Int(countArg.dropFirst("--uitest-seed-count=".count)) {
                return n
            }
            return 0
        }()
        let seedLimit = targetCount > 20 ? 50 : MeasurementStore.defaultRecords

        // Room area record (without photo, older)
        let roomRecord = MeasurementRecord(
            id: "uitest-room-2",
            timestamp: baseTs - 3_600_000,
            mode: .area,
            value: 12.0,
            unit: .meters,
            angleUnit: .degrees,
            points: MeasurementPresets.room.points,
            label: "Living room floor",
            hasPhoto: false
        )
        if let saved = try? store.saveMeasurement(record: roomRecord, jpegData: nil, history: records, limit: seedLimit) {
            records = saved
        }

        // Distance record with a rendered photo (newest, shown first)
        let photoId = "uitest-photo-1"
        let distPoints: [Point3D] = [.zero, Point3D(x: 1.42, y: 0, z: 0)]
        let distRecord = MeasurementRecord(
            id: photoId,
            timestamp: baseTs,
            mode: .distance,
            value: 1.42,
            unit: .meters,
            angleUnit: .degrees,
            points: distPoints,
            label: "Kitchen counter",
            hasPhoto: true
        )
        let jpeg = renderSamplePhoto(record: distRecord, summary: "Distance: 1.42 m")
        if let jpeg, let saved = try? store.saveMeasurement(record: distRecord, jpegData: jpeg, history: records, limit: seedLimit) {
            records = saved
        }

        // Optional corrupt photo record for testing error fallback
        if args.contains("--uitest-missing-photo") {
            let corruptRecord = MeasurementRecord(
                id: "uitest-corrupt-3",
                timestamp: baseTs - 7_200_000,
                mode: .angle,
                value: 45.0,
                unit: .meters,
                angleUnit: .degrees,
                points: MeasurementPresets.sloped.points,
                label: "Roof pitch",
                hasPhoto: true
            )
            let corruptData = Data("invalid-jpeg".utf8)
            if let saved = try? store.saveMeasurement(record: corruptRecord, jpegData: corruptData, history: records, limit: seedLimit) {
                records = saved
            }
        }

        // Optional extra records to test history_limit shrink confirmation
        if targetCount > records.count {
            let needed = targetCount - records.count
            for i in 0..<needed {
                let extra = MeasurementRecord(
                    id: "uitest-extra-\(i)",
                    timestamp: baseTs - Int64((i + 3) * 60_000),
                    mode: .distance,
                    value: 1.0 + Double(i) * 0.1,
                    unit: .meters,
                    angleUnit: .degrees,
                    points: [.zero, Point3D(x: 1.0 + Double(i) * 0.1, y: 0, z: 0)],
                    label: "Sample \(i + 1)",
                    hasPhoto: false
                )
                records.append(extra)
            }
            records = (try? store.saveHistory(records, limit: seedLimit)) ?? records
        }

        vm.history = records
        vm.historyLimit = store.historyLimit
        vm.choosingInitialLimit = store.needsHistoryLimitChoice
    }

    private static func renderSamplePhoto(record: MeasurementRecord, summary: String) -> Data? {
        let width = 900
        let height = 600
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        let bg = UIGraphicsImageRenderer(size: CGSize(width: width, height: height), format: format).image { ctx in
            let cg = ctx.cgContext
            let colors = [
                UIColor(red: 0x16 / 255.0, green: 0x20 / 255.0, blue: 0x1A / 255.0, alpha: 1).cgColor,
                UIColor(red: 0x2A / 255.0, green: 0x37 / 255.0, blue: 0x2E / 255.0, alpha: 1).cgColor,
            ] as CFArray
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                cg.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: width, y: height), options: [])
            }
            cg.setStrokeColor(UIColor(white: 1, alpha: 0.08).cgColor)
            cg.setLineWidth(1)
            for x in stride(from: 60, to: width, by: 60) {
                cg.move(to: CGPoint(x: x, y: 0))
                cg.addLine(to: CGPoint(x: x, y: height))
            }
            for y in stride(from: 60, to: height, by: 60) {
                cg.move(to: CGPoint(x: 0, y: y))
                cg.addLine(to: CGPoint(x: width, y: y))
            }
            cg.strokePath()
        }
        guard let baseJpeg = bg.jpegData(compressionQuality: 0.9) else { return nil }
        let frame = ArFrameSnapshot(
            points: record.points,
            projectedPoints: [ScreenPoint(x: 200, y: 270), ScreenPoint(x: 700, y: 270)],
            tracking: true,
            width: width,
            height: height,
            anchorsTracking: true,
            mode: record.mode,
            clipPoints: [ClipPoint(x: -0.55, y: 0.1, z: 0, w: 1), ClipPoint(x: 0.55, y: 0.1, z: 0, w: 1)],
            areaClosed: false
        )
        return MeasurementPhotoRenderer.render(
            cameraJpeg: baseJpeg,
            frame: frame,
            record: record,
            summary: summary,
            segmentLabels: [0: "1–2: 1.42 m"]
        )
    }
    #endif

    // MARK: - Haptics

    private func triggerSelectionHaptic() {
        selectionHaptic.selectionChanged()
    }

    private func triggerImpactHaptic() {
        impactHaptic.impactOccurred()
    }
}
