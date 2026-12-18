import ArRulerShared
import PlainOssUI
import SwiftUI
import UIKit

@main
struct ArRulerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.displayScale) private var displayScale

    @State private var observer: StoreObserver<RulerUiState>
    @State private var toastMessage: String?
    @State private var toastTask: Task<Void, Never>?
    @State private var reduceMotionMonitor = ReduceMotionMonitor()

    private let store: RulerStore
    private let storage: IosMeasurementStore
    private let bridge: ARKitCameraBridge
    private let session: ArKitSession

    init() {
        let storage = IosRuler.shared.storage
        let store = IosRuler.shared.store
        let bridge = ARKitCameraBridge()
        let session = IosRuler.shared.createSession(bridge: bridge)

        self.storage = storage
        self.store = store
        self.bridge = bridge
        self.session = session

        _observer = State(
            initialValue: StoreObserver(
                initialState: store.state.value,
                states: store.state
            )
        )
    }

    private static let isRunningTests =
        ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil

    var body: some Scene {
        let state = observer.state

        WindowGroup {
            if Self.isRunningTests {
                RulerColors.ink.ignoresSafeArea()
            } else {
                RulerRootView(
                    state: state,
                    cameraView: bridge.cameraView(),
                    toastMessage: toastMessage,
                    loadPhotoData: { id in storage.loadPhotoData(id: id) },
                    onAction: { store.dispatch(action: $0) }
                )
                .keepScreenOn(scenePhase != .background)
                .preferredColorScheme(.dark)
                .observeReduceMotion()
                .adaptiveWindowWidthClass()
                .task {
                    // Rebind effect observer with live self access for SwiftUI/UIKit coordination.
                    for await effect in store.effects {
                        handleEffect(effect)
                    }
                }
                .onAppear {
                    refreshCameraAndSync(state: state)
                }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .background {
                        session.pause()
                    } else if phase == .active {
                        refreshCameraAndSync(state: observer.state)
                    }
                }
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                    refreshCameraAndSync(state: observer.state)
                }
                .onChange(of: state.mode) { _, newMode in
                    session.mode = newMode
                }
            }
        }
    }

    @MainActor
    private func handleEffect(_ effect: RulerUiEffect) {
        switch onEnum(of: effect) {
        case .showMessage(let msg):
            showToast(RulerStrings.resolve(msg.message))
        case .copyToClipboard(let clip):
            UIPasteboard.general.string = clip.text
        case .shareText(let share):
            presentShareSheet(items: [share.text], cleanupDirectory: nil)
        case .sharePhoto(let share):
            shareMeasurementPhoto(record: share.record)
        case .haptic(let h):
            switch h.kind {
            case .pointPlaced:
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            case .selectionChanged:
                UISelectionFeedbackGenerator().selectionChanged()
            case .saved:
                UINotificationFeedbackGenerator().notificationOccurred(.success)
            }
        case .captureAndSave:
            captureAndSaveMeasurement()
        case .arModeChanged(let m):
            session.mode = m.mode
        case .arAddPointCenter:
            session.requestAddPoint()
        case .arAddPointAt(let pt):
            session.requestAddPoint(x: pt.x, y: pt.y)
        case .arCloseArea:
            session.closeArea()
        case .arUndo:
            session.undo()
        case .arClear:
            session.clear()
        case .arSelectPoint(let sel):
            session.requestSelectPoint(index: sel.index)
        case .arCancelSelection:
            session.requestCancelSelection()
        case .requestCameraPermission:
            requestPermission()
        case .retryCamera:
            session.resume()
        case .openAppSettings:
            if let url = URL(string: UIApplication.openSettingsURLString) {
                UIApplication.shared.open(url)
            }
        }
    }

    @MainActor
    private func refreshCameraAndSync(state: RulerUiState) {
        let access = IosRuler.shared.cameraAccess()
        switch access {
        case .granted:
            if !state.cameraGranted {
                store.dispatch(action: RulerUiActionOnPermissionResult(granted: true, asked: false))
            }
            if scenePhase != .background {
                session.resume()
            }
        case .deniedOrRestricted:
            session.pause()
            store.dispatch(action: RulerUiActionOnPermissionResult(granted: false, asked: false))
            store.dispatch(action: RulerUiActionOnCameraError(error: ArTextArErrorCameraDisabled(), unauthorized: true))
        case .notDetermined:
            if state.cameraGranted {
                store.dispatch(action: RulerUiActionOnPermissionResult(granted: false, asked: false))
            }
        }
    }

    @MainActor
    private func requestPermission() {
        let access = IosRuler.shared.cameraAccess()
        if access == .deniedOrRestricted {
            store.dispatch(action: RulerUiActionOnCameraError(error: ArTextArErrorCameraDisabled(), unauthorized: true))
            if let url = URL(string: UIApplication.openSettingsURLString) {
                UIApplication.shared.open(url)
            }
            return
        }
        IosRuler.shared.requestCameraPermission { granted in
            let isGranted = granted.boolValue
            store.dispatch(action: RulerUiActionOnPermissionResult(granted: isGranted, asked: true))
            if isGranted {
                session.resume()
            } else if IosRuler.shared.cameraAccess() == .deniedOrRestricted {
                store.dispatch(action: RulerUiActionOnCameraError(error: ArTextArErrorCameraDisabled(), unauthorized: true))
            }
        }
    }

    @MainActor
    private func captureAndSaveMeasurement() {
        let current = observer.state
        let label = RulerStrings.localized("measure_default_name")
        let recordId = UUID().uuidString

        session.requestSwiftCapture(
            onSuccess: { capture in
                let frame = capture.frame
                let capturedSnapshot = MeasurementSnapshot(
                    mode: current.snapshot.mode,
                    points: frame.points,
                    areaClosed: frame.areaClosed
                )
                guard frame.mode == current.snapshot.mode, capturedSnapshot.canSave else {
                    store.dispatch(action: RulerUiActionSaveFailed())
                    return
                }
                let record = MeasurementRecord(
                    id: recordId,
                    timestamp: Int64(Date().timeIntervalSince1970 * 1000.0),
                    mode: capturedSnapshot.mode,
                    value: capturedSnapshot.value,
                    unit: current.unit,
                    angleUnit: current.angleUnit,
                    points: capturedSnapshot.points,
                    label: label,
                    hasPhoto: true
                )
                let scale = displayScale
                let storeRef = storage
                Task.detached(priority: .userInitiated) {
                    let jpeg = MeasurementPhotoRenderer.renderJpeg(
                        image: capture.image,
                        frame: frame,
                        record: record,
                        displayScale: scale
                    )
                    guard let jpeg else {
                        await MainActor.run { store.dispatch(action: RulerUiActionSaveFailed()) }
                        return
                    }
                    do {
                        let retained = try storeRef.saveMeasurementData(
                            record: record,
                            jpegData: jpeg,
                            history: current.history,
                            limit: current.historyLimit
                        )
                        await MainActor.run {
                            store.dispatch(action: RulerUiActionSaveSucceeded(history: retained, formatted: record.formatted))
                        }
                    } catch {
                        await MainActor.run { store.dispatch(action: RulerUiActionSaveFailed()) }
                    }
                }
            },
            onFailure: { _ in
                store.dispatch(action: RulerUiActionSaveFailed())
            }
        )
    }

    @MainActor
    private func shareMeasurementPhoto(record: MeasurementRecord) {
        guard record.hasPhoto else {
            store.dispatch(action: RulerUiActionSharePhotoFailed())
            return
        }
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ar-ruler-share-\(UUID().uuidString)", isDirectory: true)
        let dest = tempDir.appendingPathComponent("measurement-\(record.id).jpg")
        do {
            try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
            try storage.writePhotoCopy(id: record.id, destination: dest.path)
            let caption = RulerStrings.formatted(
                "share_photo_text",
                record.label,
                RulerStrings.modeLabel(record.mode),
                record.formatted
            )
            presentShareSheet(items: [dest, caption], cleanupDirectory: tempDir)
            store.dispatch(action: RulerUiActionSetSharingPhoto(sharing: false))
        } catch {
            try? FileManager.default.removeItem(at: tempDir)
            store.dispatch(action: RulerUiActionSharePhotoFailed())
        }
    }

    @MainActor
    private func presentShareSheet(items: [Any], cleanupDirectory: URL?) {
        guard let root = topViewController() else {
            if let cleanupDirectory { try? FileManager.default.removeItem(at: cleanupDirectory) }
            return
        }
        let vc = UIActivityViewController(activityItems: items, applicationActivities: nil)
        vc.completionWithItemsHandler = { _, _, _, _ in
            if let cleanupDirectory {
                try? FileManager.default.removeItem(at: cleanupDirectory)
            }
        }
        if let popover = vc.popoverPresentationController {
            popover.sourceView = root.view
            popover.sourceRect = CGRect(x: root.view.bounds.midX, y: root.view.bounds.midY, width: 1, height: 1)
            popover.permittedArrowDirections = []
        }
        root.present(vc, animated: true)
    }

    @MainActor
    private func topViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes.first(where: { $0.activationState == .foregroundActive })?.keyWindow
            ?? scenes.first?.windows.first(where: \.isKeyWindow)
        var top = window?.rootViewController
        while let presented = top?.presentedViewController {
            top = presented
        }
        return top
    }

    @MainActor
    private func showToast(_ message: String) {
        toastTask?.cancel()
        if reduceMotionMonitor.isReduceMotionEnabled {
            toastMessage = message
        } else {
            withAnimation { toastMessage = message }
        }
        toastTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.5))
            if !Task.isCancelled {
                if reduceMotionMonitor.isReduceMotionEnabled {
                    toastMessage = nil
                } else {
                    withAnimation { toastMessage = nil }
                }
            }
        }
    }
}
