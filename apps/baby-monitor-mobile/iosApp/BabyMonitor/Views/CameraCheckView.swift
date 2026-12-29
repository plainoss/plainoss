import AVFoundation
import SwiftUI
import UIKit

/// Full-screen local camera preview so the user can aim the nursery phone at the cot.
/// Auto-closes after 2 minutes so a forgotten preview doesn't stay on all night.
struct CameraCheckView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    @State private var cameraAllowed = IosPermissions.shared.has(.camera)
    @State private var askedCamera = false
    @State private var canRetry = IosPermissions.shared.canAskAgain(.camera)
    @State private var useFrontCamera = false
    @State private var torchOn = false
    @State private var noCameraHardware = false
    @State private var previousIdleTimerDisabled = false

    private static let autoCloseSeconds = 120

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if cameraAllowed {
                if noCameraHardware {
                    fallbackCard(
                        icon: "video.slash.fill",
                        message: L10n.tr("video_no_camera")
                    )
                } else {
                    CameraCheckPreviewRepresentable(
                        useFrontCamera: useFrontCamera,
                        torchOn: torchOn,
                        onNoCamera: { noCameraHardware = true }
                    )
                    .ignoresSafeArea()
                }
            } else {
                VStack(spacing: 16) {
                    Image(systemName: "video.fill")
                        .font(.system(size: 38))
                        .foregroundStyle(BabyPalette.muted)
                    Text(L10n.tr("camera_check_no_permission"))
                        .font(.subheadline)
                        .foregroundStyle(.white)
                        .multilineTextAlignment(.center)
                    if askedCamera {
                        Button(canRetry ? L10n.tr("pair_retry") : L10n.tr("perm_open_settings")) {
                            if canRetry {
                                requestCameraPermission()
                            } else {
                                IosPermissions.shared.openAppSettings()
                            }
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(BabyPalette.accent)
                    }
                }
                .padding(32)
            }

            VStack {
                Text(L10n.tr("camera_check_hint"))
                    .font(.body)
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(Color.black.opacity(0.6), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .frame(maxWidth: 520)

                Spacer()

                HStack(spacing: 12) {
                    if cameraAllowed && !noCameraHardware {
                        Button {
                            useFrontCamera.toggle()
                            if useFrontCamera { torchOn = false }
                        } label: {
                            Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                                .font(.headline)
                                .foregroundStyle(.white)
                                .frame(width: 48, height: 48)
                                .background(Color.black.opacity(0.6), in: Circle())
                        }
                        .accessibilityLabel(L10n.tr("video_flip"))

                        if !useFrontCamera {
                            Button {
                                torchOn.toggle()
                            } label: {
                                Image(systemName: torchOn ? "flashlight.on.fill" : "flashlight.off.fill")
                                    .font(.headline)
                                    .foregroundStyle(torchOn ? BabyPalette.accent : .white)
                                    .frame(width: 48, height: 48)
                                    .background(Color.black.opacity(0.6), in: Circle())
                            }
                            .accessibilityLabel(L10n.tr("light_torch"))
                        }
                    }

                    Button {
                        dismiss()
                    } label: {
                        Text(L10n.tr("done"))
                            .font(.headline)
                            .foregroundStyle(.black)
                            .frame(maxWidth: .infinity, minHeight: 50)
                            .background(BabyPalette.accent, in: Capsule())
                    }
                }
                .frame(maxWidth: 520)

                if useFrontCamera && cameraAllowed && !noCameraHardware {
                    Text(L10n.tr("camera_check_front"))
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.85))
                        .padding(.top, 6)
                }
            }
            .padding(20)
        }
        .onAppear {
            previousIdleTimerDisabled = UIApplication.shared.isIdleTimerDisabled
            UIApplication.shared.isIdleTimerDisabled = true
            if !cameraAllowed {
                requestCameraPermission()
            }
        }
        .onDisappear {
            torchOn = false
            UIApplication.shared.isIdleTimerDisabled = previousIdleTimerDisabled
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase == .active, IosPermissions.shared.has(.camera) {
                cameraAllowed = true
            }
        }
        .task {
            try? await Task.sleep(for: .seconds(Self.autoCloseSeconds))
            if !Task.isCancelled {
                dismiss()
            }
        }
    }

    private func requestCameraPermission() {
        Task {
            let granted = await IosPermissions.shared.request(.camera)
            cameraAllowed = granted
            askedCamera = true
            if !granted {
                canRetry = IosPermissions.shared.canAskAgain(.camera)
            }
        }
    }

    private func fallbackCard(icon: String, message: String) -> some View {
        VStack(spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 40))
                .foregroundStyle(BabyPalette.muted)
            Text(message)
                .font(.subheadline)
                .foregroundStyle(.white.opacity(0.85))
                .multilineTextAlignment(.center)
        }
        .padding(32)
    }
}

private struct CameraCheckPreviewRepresentable: UIViewRepresentable {
    let useFrontCamera: Bool
    let torchOn: Bool
    let onNoCamera: @MainActor @Sendable () -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> CameraPreviewHostView {
        let view = CameraPreviewHostView()
        context.coordinator.configure(view: view, front: useFrontCamera, torch: torchOn, onNoCamera: onNoCamera)
        return view
    }

    func updateUIView(_ uiView: CameraPreviewHostView, context: Context) {
        context.coordinator.update(front: useFrontCamera, torch: torchOn, onNoCamera: onNoCamera)
    }

    static func dismantleUIView(_ uiView: CameraPreviewHostView, coordinator: Coordinator) {
        coordinator.stop()
    }

    @MainActor
    final class Coordinator {
        private let session = AVCaptureSession()
        private let sessionQueue = DispatchQueue(label: "app.plainoss.babymonitor.cameracheck")
        private var currentPosition: AVCaptureDevice.Position?
        nonisolated(unsafe) private var activeDevice: AVCaptureDevice?
        private weak var previewLayer: AVCaptureVideoPreviewLayer?

        func configure(
            view: CameraPreviewHostView,
            front: Bool,
            torch: Bool,
            onNoCamera: @escaping @MainActor @Sendable () -> Void
        ) {
            let layer = AVCaptureVideoPreviewLayer(session: session)
            layer.videoGravity = .resizeAspectFill
            view.previewLayer = layer
            self.previewLayer = layer
            update(front: front, torch: torch, onNoCamera: onNoCamera)
        }

        func update(front: Bool, torch: Bool, onNoCamera: @escaping @MainActor @Sendable () -> Void) {
            #if targetEnvironment(simulator)
            DispatchQueue.main.async { onNoCamera() }
            #else
            let desired: AVCaptureDevice.Position = front ? .front : .back
            if currentPosition != desired {
                currentPosition = desired
                nonisolated(unsafe) let captureSession = session
                let shouldTorch = torch && !front
                sessionQueue.async { [weak self] in
                    captureSession.beginConfiguration()
                    captureSession.sessionPreset = .high
                    for input in captureSession.inputs {
                        captureSession.removeInput(input)
                    }
                    let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: desired)
                        ?? AVCaptureDevice.default(for: .video)
                    guard let device,
                          let input = try? AVCaptureDeviceInput(device: device),
                          captureSession.canAddInput(input) else {
                        captureSession.commitConfiguration()
                        DispatchQueue.main.async { onNoCamera() }
                        return
                    }
                    captureSession.addInput(input)
                    captureSession.commitConfiguration()
                    self?.activeDevice = device
                    Self.applyTorch(device: device, on: shouldTorch)
                    if !captureSession.isRunning {
                        captureSession.startRunning()
                    }
                }
            } else {
                let shouldTorch = torch && !front
                sessionQueue.async { [weak self] in
                    guard let device = self?.activeDevice else { return }
                    Self.applyTorch(device: device, on: shouldTorch)
                }
            }
            #endif
        }

        func stop() {
            nonisolated(unsafe) let captureSession = self.session
            sessionQueue.async { [weak self] in
                if let device = self?.activeDevice, device.hasTorch {
                    try? device.lockForConfiguration()
                    device.torchMode = .off
                    device.unlockForConfiguration()
                }
                self?.activeDevice = nil
                if captureSession.isRunning {
                    captureSession.stopRunning()
                }
            }
        }

        nonisolated private static func applyTorch(device: AVCaptureDevice, on: Bool) {
            guard device.hasTorch else { return }
            do {
                try device.lockForConfiguration()
                device.torchMode = on ? .on : .off
                device.unlockForConfiguration()
            } catch {
                // Non-fatal on devices that disallow torch during preview transition.
            }
        }
    }
}

private final class CameraPreviewHostView: UIView {
    var previewLayer: AVCaptureVideoPreviewLayer? {
        didSet {
            oldValue?.removeFromSuperlayer()
            if let previewLayer {
                previewLayer.frame = bounds
                layer.addSublayer(previewLayer)
            }
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        previewLayer?.frame = bounds
    }
}
