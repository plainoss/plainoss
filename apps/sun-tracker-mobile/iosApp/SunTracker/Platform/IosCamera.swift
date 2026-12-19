@preconcurrency import AVFoundation
import CoreMedia
import SunTrackerCore
import SwiftUI
import UIKit

public enum CameraAccess: String, Sendable, Equatable {
    case needsExplanation
    case granted
    case declined
    case blocked
    case noCamera
    case failed

    public var showsCamera: Bool { self == .granted }
}

enum IosCamera {
    private static let sessionQueue = DispatchQueue(label: "app.plainoss.suntracker.camera", qos: .userInitiated)
    private static let nominalFocalMm = 4.0
    private static let defaultStreamAspect = 4.0 / 3.0

    static func backCamera() -> AVCaptureDevice? {
        AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
    }

    static func initialAccess() -> CameraAccess {
        if backCamera() == nil { return .noCamera }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return .granted
        case .notDetermined: return .needsExplanation
        default: return .blocked
        }
    }

    static func hasPermission() -> Bool {
        AVCaptureDevice.authorizationStatus(for: .video) == .authorized
    }

    static func requestPermission() async -> CameraAccess {
        let granted = await AVCaptureDevice.requestAccess(for: .video)
        return granted ? .granted : .blocked
    }

    @MainActor
    static func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    static func frameFor(device: AVCaptureDevice) -> CameraFrame {
        let format = device.activeFormat
        let dims = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
        let w = Double(dims.width)
        let h = Double(dims.height)
        let fov = Double(format.videoFieldOfView)
        if w <= 0 || h <= 0 {
            return CameraFrame(optics: nil, streamAspect: defaultStreamAspect)
        }
        let aspect = max(w, h) / min(w, h)
        if fov <= 0.0 || fov >= 180.0 {
            return CameraFrame(optics: nil, streamAspect: aspect)
        }
        let sensorWidth = 2.0 * nominalFocalMm * tan(fov / 2.0 * sunRad)
        let optics = CameraOptics(
            focalLengthMm: nominalFocalMm,
            sensorWidthMm: sensorWidth,
            sensorHeightMm: sensorWidth / aspect,
            sensorOrientation: 90
        )
        return CameraFrame(optics: optics, streamAspect: aspect)
    }

    static func startSession(on queue: DispatchQueue = sessionQueue, session: AVCaptureSession) {
        queue.async { session.startRunning() }
    }

    static func stopSession(on queue: DispatchQueue = sessionQueue, session: AVCaptureSession) {
        queue.async { session.stopRunning() }
    }
}

final class CameraPreviewUIView: UIView {
    let previewLayer: AVCaptureVideoPreviewLayer = {
        let layer = AVCaptureVideoPreviewLayer()
        layer.videoGravity = .resizeAspectFill
        return layer
    }()

    var rotationCoordinator: AVCaptureDevice.RotationCoordinator? {
        didSet { updateOrientation() }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        layer.addSublayer(previewLayer)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        CATransaction.commit()
        updateOrientation()
    }

    func updateOrientation() {
        guard let connection = previewLayer.connection else { return }
        let angle: CGFloat
        if let coordinator = rotationCoordinator {
            angle = coordinator.videoRotationAngleForHorizonLevelPreview
        } else {
            let orientation = window?.windowScene?.interfaceOrientation
            switch orientation {
            case .landscapeLeft: angle = 180
            case .landscapeRight: angle = 0
            case .portraitUpsideDown: angle = 270
            default: angle = 90
            }
        }
        if connection.isVideoRotationAngleSupported(angle) {
            connection.videoRotationAngle = angle
        }
    }
}

struct CameraPreviewRepresentable: UIViewRepresentable {
    let onFrame: (CameraFrame) -> Void
    let onUnavailable: () -> Void
    var onInterrupted: (Bool) -> Void = { _ in }

    func makeCoordinator() -> Coordinator {
        Coordinator(onFrame: onFrame, onUnavailable: onUnavailable, onInterrupted: onInterrupted)
    }

    func makeUIView(context: Context) -> CameraPreviewUIView {
        let view = CameraPreviewUIView(frame: .zero)
        context.coordinator.start(in: view)
        return view
    }

    func updateUIView(_ uiView: CameraPreviewUIView, context: Context) {
        context.coordinator.onFrame = onFrame
        context.coordinator.onUnavailable = onUnavailable
        context.coordinator.onInterrupted = onInterrupted
        uiView.updateOrientation()
    }

    static func dismantleUIView(_ uiView: CameraPreviewUIView, coordinator: Coordinator) {
        coordinator.stop(in: uiView)
    }

    @MainActor
    final class Coordinator {
        var onFrame: (CameraFrame) -> Void
        var onUnavailable: () -> Void
        var onInterrupted: (Bool) -> Void
        private var session: AVCaptureSession?
        private var observers: [NSObjectProtocol] = []
        private var rotationObservation: NSKeyValueObservation?

        init(
            onFrame: @escaping (CameraFrame) -> Void,
            onUnavailable: @escaping () -> Void,
            onInterrupted: @escaping (Bool) -> Void
        ) {
            self.onFrame = onFrame
            self.onUnavailable = onUnavailable
            self.onInterrupted = onInterrupted
        }

        func start(in view: CameraPreviewUIView) {
            guard let device = IosCamera.backCamera(),
                  let input = try? AVCaptureDeviceInput(device: device) else {
                onUnavailable()
                return
            }
            let session = AVCaptureSession()
            session.beginConfiguration()
            if session.canSetSessionPreset(.photo) {
                session.sessionPreset = .photo
            }
            guard session.canAddInput(input) else {
                session.commitConfiguration()
                onUnavailable()
                return
            }
            session.addInput(input)
            session.commitConfiguration()

            view.previewLayer.session = session
            let rotationCoordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: view.previewLayer)
            view.rotationCoordinator = rotationCoordinator
            rotationObservation = rotationCoordinator.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) { [weak view] _, _ in
                Task { @MainActor in
                    view?.updateOrientation()
                }
            }
            self.session = session
            onFrame(IosCamera.frameFor(device: device))
            IosCamera.startSession(session: session)

            let center = NotificationCenter.default
            let runtimeObserver = center.addObserver(forName: .AVCaptureSessionRuntimeError, object: session, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.onUnavailable() }
            }
            let interruptedObserver = center.addObserver(forName: .AVCaptureSessionWasInterrupted, object: session, queue: .main) { [weak self] note in
                let rawReason = note.userInfo?[AVCaptureSessionInterruptionReasonKey] as? Int
                let reason = rawReason.flatMap(AVCaptureSession.InterruptionReason.init(rawValue:))
                let showFallback = reason == .videoDeviceInUseByAnotherClient
                    || reason == .videoDeviceNotAvailableWithMultipleForegroundApps
                    || reason == .videoDeviceNotAvailableDueToSystemPressure
                Task { @MainActor in
                    if showFallback {
                        self?.onInterrupted(true)
                    }
                }
            }
            let endedObserver = center.addObserver(forName: .AVCaptureSessionInterruptionEnded, object: session, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.onInterrupted(false) }
            }
            observers = [runtimeObserver, interruptedObserver, endedObserver]
        }

        func stop(in view: CameraPreviewUIView) {
            rotationObservation?.invalidate()
            rotationObservation = nil
            view.rotationCoordinator = nil
            observers.forEach { NotificationCenter.default.removeObserver($0) }
            observers.removeAll()
            view.previewLayer.session = nil
            if let session {
                IosCamera.stopSession(session: session)
                self.session = nil
            }
        }
    }
}
