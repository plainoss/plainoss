import AVFoundation
import os
import SwiftUI
import UIKit

/// Live camera QR code scanner. Shows a clear fallback explanation on the simulator or when camera access is denied.
final class QrScannerView: UIView, AVCaptureMetadataOutputObjectsDelegate {
    private let onCode: (String) -> Void
    private let session = AVCaptureSession()
    private let sessionQueue = DispatchQueue(label: "app.plainoss.babymonitor.scanner")
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
    private var rotationObservation: NSKeyValueObservation?
    private var lastCode: String?
    private var lastCodeAt = Date.distantPast
    private var disposed = false
    private let disposedLock = OSAllocatedUnfairLock(initialState: false)
    private var observers: [NSObjectProtocol] = []

    init(onCode: @escaping (String) -> Void) {
        self.onCode = onCode
        super.init(frame: .zero)
        backgroundColor = .black
        clipsToBounds = true
        setUp()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    private func setUp() {
        #if targetEnvironment(simulator)
        showMessage(L10n.tr("scan_need_camera"))
        #else
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            configure()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
                Task { @MainActor in
                    guard let self, !self.disposed else { return }
                    if granted { self.configure() } else { self.showDenied() }
                }
            }
        default:
            showDenied()
        }
        #endif
    }

    private func showDenied() {
        showMessage(L10n.tr("scan_need_camera"))
    }

    private func configure() {
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        self.layer.insertSublayer(layer, at: 0)
        previewLayer = layer
        setNeedsLayout()

        nonisolated(unsafe) let captureSession = session
        let disposedLock = self.disposedLock
        sessionQueue.async { [weak self] in
            if disposedLock.withLock({ $0 }) { return }
            guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
                ?? AVCaptureDevice.default(for: .video),
                  let input = try? AVCaptureDeviceInput(device: device) else {
                Task { @MainActor [weak self] in
                    guard let self, !self.disposed else { return }
                    self.previewLayer?.removeFromSuperlayer()
                    self.previewLayer = nil
                    self.showMessage(L10n.tr("scan_need_camera"))
                }
                return
            }
            let output = AVCaptureMetadataOutput()
            captureSession.beginConfiguration()
            captureSession.sessionPreset = .high
            guard captureSession.canAddInput(input), captureSession.canAddOutput(output) else {
                captureSession.commitConfiguration()
                Task { @MainActor [weak self] in
                    guard let self, !self.disposed else { return }
                    self.previewLayer?.removeFromSuperlayer()
                    self.previewLayer = nil
                    self.showMessage(L10n.tr("scan_need_camera"))
                }
                return
            }
            captureSession.addInput(input)
            captureSession.addOutput(output)
            if let self {
                output.setMetadataObjectsDelegate(self, queue: .main)
            }
            output.metadataObjectTypes = output.availableMetadataObjectTypes.contains(.qr) ? [.qr] : []
            captureSession.commitConfiguration()
            if disposedLock.withLock({ $0 }) { return }
            nonisolated(unsafe) let configuredDevice = device
            Task { @MainActor [weak self] in
                guard let self, !self.disposed, let layer = self.previewLayer else { return }
                let coordinator = AVCaptureDevice.RotationCoordinator(device: configuredDevice, previewLayer: layer)
                self.rotationCoordinator = coordinator
                self.applyRotation(coordinator.videoRotationAngleForHorizonLevelPreview)
                self.rotationObservation = coordinator.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.new]) { [weak self] _, change in
                    guard let angle = change.newValue else { return }
                    Task { @MainActor [weak self] in
                        guard let self, !self.disposed else { return }
                        self.applyRotation(angle)
                    }
                }
                let center = NotificationCenter.default
                self.observers.append(center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
                    self?.sessionQueue.async { captureSession.stopRunning() }
                })
                self.observers.append(center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
                    guard let self, !disposedLock.withLock({ $0 }) else { return }
                    self.sessionQueue.async { captureSession.startRunning() }
                })
            }
            if disposedLock.withLock({ $0 }) { return }
            captureSession.startRunning()
        }
    }

    private func showMessage(_ text: String) {
        let label = UILabel()
        label.text = text
        label.textColor = UIColor(white: 1, alpha: 0.85)
        label.font = .preferredFont(forTextStyle: .subheadline)
        label.adjustsFontForContentSizeCategory = true
        label.numberOfLines = 0
        label.textAlignment = .center
        label.translatesAutoresizingMaskIntoConstraints = false
        backgroundColor = UIColor(red: 0x1F / 255, green: 0x21 / 255, blue: 0x42 / 255, alpha: 1)
        addSubview(label)
        NSLayoutConstraint.activate([
            label.centerXAnchor.constraint(equalTo: centerXAnchor),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
            label.leadingAnchor.constraint(greaterThanOrEqualTo: leadingAnchor, constant: 20),
            label.trailingAnchor.constraint(lessThanOrEqualTo: trailingAnchor, constant: -20),
        ])
    }

    private func applyRotation(_ angle: CGFloat) {
        guard let conn = previewLayer?.connection, conn.isVideoRotationAngleSupported(angle) else { return }
        conn.videoRotationAngle = angle
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        previewLayer?.frame = bounds
    }

    nonisolated func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard let code = metadataObjects.lazy
            .compactMap({ $0 as? AVMetadataMachineReadableCodeObject })
            .first(where: { $0.type == .qr })?.stringValue else {
            return
        }
        Task { @MainActor [weak self] in
            guard let self, !self.disposed else { return }
            let now = Date()
            if code == self.lastCode && now.timeIntervalSince(self.lastCodeAt) < 1.5 { return }
            self.lastCode = code
            self.lastCodeAt = now
            self.onCode(code)
        }
    }

    func dispose() {
        disposed = true
        disposedLock.withLock { $0 = true }
        rotationObservation?.invalidate()
        rotationObservation = nil
        rotationCoordinator = nil
        observers.forEach { NotificationCenter.default.removeObserver($0) }
        observers.removeAll()
        nonisolated(unsafe) let captureSession = session
        sessionQueue.async {
            if captureSession.isRunning { captureSession.stopRunning() }
        }
    }
}

struct QrScannerRepresentable: UIViewRepresentable {
    let onCode: (String) -> Void

    func makeUIView(context: Context) -> QrScannerView {
        QrScannerView(onCode: onCode)
    }

    func updateUIView(_ uiView: QrScannerView, context: Context) {}

    static func dismantleUIView(_ uiView: QrScannerView, coordinator: ()) {
        uiView.dispose()
    }
}
