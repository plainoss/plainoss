import AVFoundation
import SwiftUI
import UIKit

/**
 * SwiftUI QR scanner backed by `AVCaptureSession` + `AVCaptureDevice.RotationCoordinator`
 * (fixes rotated QR previews on iPad & landscape orientations).
 */
struct QrScannerView: UIViewRepresentable {
    let onResult: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onResult: onResult)
    }

    func makeUIView(context: Context) -> QrPreviewUIView {
        let view = QrPreviewUIView()
        context.coordinator.start(in: view)
        return view
    }

    func updateUIView(_ uiView: QrPreviewUIView, context: Context) {
        context.coordinator.onResult = onResult
    }

    static func dismantleUIView(_ uiView: QrPreviewUIView, coordinator: Coordinator) {
        coordinator.stop()
    }

    final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate {
        var onResult: (String) -> Void
        private let queue = DispatchQueue(label: "app.plainoss.babymonitor.qr")
        private var session: AVCaptureSession?
        private var previewLayer: AVCaptureVideoPreviewLayer?
        private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
        private var rotationObserver: NSKeyValueObservation?
        private var active = true

        init(onResult: @escaping (String) -> Void) {
            self.onResult = onResult
        }

        func start(in view: QrPreviewUIView) {
            let layer = view.previewLayer
            previewLayer = layer
            queue.async { [weak self] in
                guard let self else { return }
                let session = AVCaptureSession()
                guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
                      let input = try? AVCaptureDeviceInput(device: device),
                      session.canAddInput(input)
                else { return }
                session.addInput(input)

                let output = AVCaptureMetadataOutput()
                guard session.canAddOutput(output) else { return }
                session.addOutput(output)
                output.setMetadataObjectsDelegate(self, queue: .main)
                if output.availableMetadataObjectTypes.contains(.qr) {
                    output.metadataObjectTypes = [.qr]
                }
                self.session = session

                DispatchQueue.main.async {
                    guard self.active else { return }
                    layer.session = session
                    layer.videoGravity = .resizeAspectFill
                    let coordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: layer)
                    self.rotationCoordinator = coordinator
                    self.applyRotation(coordinator.videoRotationAngleForHorizonLevelPreview)
                    self.rotationObserver = coordinator.observe(
                        \.videoRotationAngleForHorizonLevelPreview,
                        options: [.new]
                    ) { [weak self] coord, _ in
                        DispatchQueue.main.async {
                            self?.applyRotation(coord.videoRotationAngleForHorizonLevelPreview)
                        }
                    }
                    self.queue.async { session.startRunning() }
                }
            }
        }

        private func applyRotation(_ angle: CGFloat) {
            guard let conn = previewLayer?.connection, conn.isVideoRotationAngleSupported(angle) else { return }
            conn.videoRotationAngle = angle
        }

        func stop() {
            active = false
            rotationObserver?.invalidate()
            rotationObserver = nil
            rotationCoordinator = nil
            let s = session
            session = nil
            queue.async { s?.stopRunning() }
        }

        func metadataOutput(
            _ output: AVCaptureMetadataOutput,
            didOutput metadataObjects: [AVMetadataObject],
            from connection: AVCaptureConnection
        ) {
            guard active,
                  let qr = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
                  let value = qr.stringValue,
                  !value.isEmpty
            else { return }
            onResult(value)
        }
    }
}

final class QrPreviewUIView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = UIColor(red: 0x10 / 255.0, green: 0x11 / 255.0, blue: 0x24 / 255.0, alpha: 1)
    }

    required init?(coder: NSCoder) { fatalError() }
}
