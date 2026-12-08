import AVFoundation
import UIKit

/**
 * Live camera that reports QR codes. Without a camera (the simulator) or without permission it shows a short
 * explanation instead, so the pairing screen can still offer the 6-digit code.
 */
final class QrScannerView: UIView, AVCaptureMetadataOutputObjectsDelegate {
    private let onCode: (String) -> Void
    private let session = AVCaptureSession()
    private let sessionQueue = DispatchQueue(label: "app.plainoss.babymonitor.scanner")
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var lastCode: String?
    private var lastCodeAt = Date.distantPast
    private var disposed = false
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
        showMessage(NSLocalizedString(
            "qr.simulator",
            value: "The camera isn't available in the simulator.\nUse the 6-digit code instead.",
            comment: ""
        ))
        #else
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            configure()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                DispatchQueue.main.async {
                    guard !self.disposed else { return }
                    if granted { self.configure() } else { self.showDenied() }
                }
            }
        default:
            showDenied()
        }
        #endif
    }

    private func showDenied() {
        showMessage(NSLocalizedString(
            "qr.denied",
            value: "Camera access is off.\nAllow it in Settings, or use the 6-digit code.",
            comment: ""
        ))
    }

    private func configure() {
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
            ?? AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: device) else {
            showMessage(NSLocalizedString(
                "qr.no_camera",
                value: "No camera found.\nUse the 6-digit code instead.",
                comment: ""
            ))
            return
        }
        let output = AVCaptureMetadataOutput()
        session.beginConfiguration()
        session.sessionPreset = .high
        guard session.canAddInput(input), session.canAddOutput(output) else {
            session.commitConfiguration()
            showMessage(NSLocalizedString(
                "qr.busy",
                value: "The camera is busy.\nUse the 6-digit code instead.",
                comment: ""
            ))
            return
        }
        session.addInput(input)
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = output.availableMetadataObjectTypes.contains(.qr) ? [.qr] : []
        session.commitConfiguration()

        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        self.layer.insertSublayer(layer, at: 0)
        previewLayer = layer
        setNeedsLayout()

        // Pause while the app is in the background (iOS stops the camera anyway) and resume on return.
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.sessionQueue.async { self?.session.stopRunning() }
        })
        observers.append(center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self, !self.disposed else { return }
            self.sessionQueue.async { self.session.startRunning() }
        })
        sessionQueue.async { [session] in session.startRunning() }
    }

    private func showMessage(_ text: String) {
        let label = UILabel()
        label.text = text
        label.textColor = UIColor(white: 1, alpha: 0.85)
        label.font = .preferredFont(forTextStyle: .body)
        label.adjustsFontForContentSizeCategory = true
        label.numberOfLines = 0
        label.textAlignment = .center
        label.translatesAutoresizingMaskIntoConstraints = false
        backgroundColor = UIColor(red: 0x1F / 255, green: 0x21 / 255, blue: 0x42 / 255, alpha: 1)
        addSubview(label)
        NSLayoutConstraint.activate([
            label.centerXAnchor.constraint(equalTo: centerXAnchor),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
            label.leadingAnchor.constraint(greaterThanOrEqualTo: leadingAnchor, constant: 24),
            label.trailingAnchor.constraint(lessThanOrEqualTo: trailingAnchor, constant: -24),
        ])
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        previewLayer?.frame = bounds
    }

    func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject], from connection: AVCaptureConnection) {
        guard !disposed else { return }
        for case let code as AVMetadataMachineReadableCodeObject in metadataObjects {
            guard let text = code.stringValue else { continue }
            // The same code is seen many times a second: report it once (again after a pause).
            if text == lastCode && Date().timeIntervalSince(lastCodeAt) < 2 { continue }
            lastCode = text
            lastCodeAt = Date()
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            onCode(text)
        }
    }

    func dispose() {
        guard !disposed else { return }
        disposed = true
        observers.forEach { NotificationCenter.default.removeObserver($0) }
        observers.removeAll()
        sessionQueue.async { [session] in
            if session.isRunning { session.stopRunning() }
        }
    }

    deinit { dispose() }
}
