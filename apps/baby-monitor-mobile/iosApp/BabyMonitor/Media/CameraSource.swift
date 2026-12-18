import AVFoundation
import CoreGraphics
import CoreVideo
import LiveKitWebRTC

struct CameraCapabilities: Equatable, Sendable {
    let hasBack: Bool
    let hasFront: Bool
    let hasTorch: Bool
}

/// Shared nursery camera video source (`LKRTCCameraVideoCapturer` on device, `TestPatternCapturer` on simulator).
@MainActor
final class CameraSource {
    static let width: Int32 = 640
    static let height: Int32 = 480
    static let fps = 15

    let videoSource: LKRTCVideoSource
    private let factory: LKRTCPeerConnectionFactory
    private let capturer: LKRTCVideoCapturer
    private(set) var users = 0
    private var suspended = false
    private(set) var front = false
    private var busy = false
    private var capturing = false
    private var capturingFront = false
    var torchWanted: () -> Bool = { false }

    init(factory: LKRTCPeerConnectionFactory) {
        self.factory = factory
        videoSource = factory.videoSource()
        #if targetEnvironment(simulator)
        capturer = TestPatternCapturer(delegate: videoSource)
        #else
        capturer = LKRTCCameraVideoCapturer(delegate: videoSource)
        #endif
    }

    func makeTrack() -> LKRTCVideoTrack {
        factory.videoTrack(with: videoSource, trackId: "camera-\(UUID().uuidString.prefix(8))")
    }

    func acquire() {
        users += 1
        update()
    }

    func release() {
        users = max(0, users - 1)
        update()
    }

    func setFacing(front: Bool) {
        guard front != self.front else { return }
        self.front = front
        AppLog.app.info("Camera facing \(front ? "front" : "back", privacy: .public)")
        update()
    }

    func setSuspended(_ suspended: Bool) {
        guard suspended != self.suspended else { return }
        self.suspended = suspended
        update()
    }

    private func update() {
        guard !busy else { return }
        let want = users > 0 && !suspended
        if want && capturing && capturingFront != front {
            stop()
            if !busy { update() }
        } else if want && !capturing {
            start()
        } else if !want && capturing {
            stop()
        }
    }

    private func finished() {
        busy = false
        update()
    }

    private func start() {
        if let pattern = capturer as? TestPatternCapturer {
            pattern.start(width: Int(Self.width), height: Int(Self.height), fps: Self.fps)
            capturing = true
            capturingFront = front
            return
        }
        guard let camera = capturer as? LKRTCCameraVideoCapturer else { return }
        guard AVCaptureDevice.authorizationStatus(for: .video) == .authorized else {
            AppLog.app.error("Camera not authorised")
            return
        }
        guard let device = Self.pickDevice(front: front), let format = Self.pickFormat(device) else {
            AppLog.app.error("No usable camera")
            return
        }
        let fps = Self.frameRate(for: format)
        let dims = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
        let long = max(Int32(1), max(dims.width, dims.height))
        let scale = min(1, Double(Self.width) / Double(long))
        videoSource.adaptOutputFormat(
            toWidth: Int32((Double(dims.width) * scale).rounded()),
            height: Int32((Double(dims.height) * scale).rounded()),
            fps: Int32(fps)
        )
        busy = true
        capturing = true
        capturingFront = front
        let deviceID = device.uniqueID
        camera.startCapture(with: device, format: format, fps: fps) { [weak self] error in
            if let error {
                AppLog.app.error("Camera start failed: \(error.localizedDescription, privacy: .public)")
            }
            Task { @MainActor in
                if error == nil, let captured = AVCaptureDevice(uniqueID: deviceID) {
                    Self.tuneForLowLight(captured)
                }
                if error != nil {
                    try? await Task.sleep(for: .seconds(2))
                }
                guard let self else { return }
                if error != nil { self.capturing = false }
                self.reapplyTorch()
                self.finished()
            }
        }
    }

    private func stop() {
        if let pattern = capturer as? TestPatternCapturer {
            pattern.stop()
            capturing = false
        } else if let camera = capturer as? LKRTCCameraVideoCapturer {
            busy = true
            camera.stopCapture { [weak self] in
                Task { @MainActor in
                    guard let self else { return }
                    self.capturing = false
                    self.reapplyTorch()
                    self.finished()
                }
            }
        }
    }

    private func reapplyTorch() {
        Torch.set(torchWanted())
    }

    private static func pickDevice(front: Bool) -> AVCaptureDevice? {
        let position: AVCaptureDevice.Position = front ? .front : .back
        let devices = LKRTCCameraVideoCapturer.captureDevices()
        return devices.first { $0.position == position && $0.deviceType == .builtInWideAngleCamera }
            ?? devices.first { $0.position == position } ?? devices.first
    }

    static func info() -> CameraCapabilities {
        #if targetEnvironment(simulator)
        return CameraCapabilities(hasBack: true, hasFront: true, hasTorch: false)
        #else
        let devices = AVCaptureDevice.DiscoverySession(
            deviceTypes: [.builtInWideAngleCamera],
            mediaType: .video,
            position: .unspecified
        ).devices
        let back = devices.first { $0.position == .back }
        return CameraCapabilities(
            hasBack: back != nil,
            hasFront: devices.contains { $0.position == .front },
            hasTorch: back?.hasTorch ?? false
        )
        #endif
    }

    private static func pickFormat(_ device: AVCaptureDevice) -> AVCaptureDevice.Format? {
        let target = Int(width) * Int(height)
        let formats = LKRTCCameraVideoCapturer.supportedFormats(for: device)
        let usable = formats.filter { f in
            f.videoSupportedFrameRateRanges.contains { $0.minFrameRate <= Double(fps) && Double(fps) <= $0.maxFrameRate }
        }
        let candidates = usable.isEmpty ? formats : usable
        let fourThree = candidates.filter { f in
            let d = CMVideoFormatDescriptionGetDimensions(f.formatDescription)
            return d.width * 3 == d.height * 4
        }
        return (fourThree.isEmpty ? candidates : fourThree).min { a, b in
            let da = CMVideoFormatDescriptionGetDimensions(a.formatDescription)
            let db = CMVideoFormatDescriptionGetDimensions(b.formatDescription)
            return abs(Int(da.width) * Int(da.height) - target) < abs(Int(db.width) * Int(db.height) - target)
        }
    }

    static func frameRate(for format: AVCaptureDevice.Format) -> Int {
        let ranges = format.videoSupportedFrameRateRanges
        if ranges.contains(where: { $0.minFrameRate <= Double(fps) && Double(fps) <= $0.maxFrameRate }) { return fps }
        let candidates = ranges.flatMap { [Int($0.minFrameRate.rounded(.up)), Int($0.maxFrameRate.rounded(.down))] }
            .filter { r in ranges.contains { Double(r) >= $0.minFrameRate && Double(r) <= $0.maxFrameRate } }
        return candidates.min { abs($0 - fps) < abs($1 - fps) } ?? fps
    }

    private static func tuneForLowLight(_ device: AVCaptureDevice) {
        do {
            try device.lockForConfiguration()
            if device.isLowLightBoostSupported { device.automaticallyEnablesLowLightBoostWhenAvailable = true }
            if device.isExposureModeSupported(.continuousAutoExposure) { device.exposureMode = .continuousAutoExposure }
            device.unlockForConfiguration()
        } catch {
            AppLog.app.error("Camera configuration failed: \(error.localizedDescription, privacy: .public)")
        }
    }
}

enum Torch {
    static let level: Float = 0.5

    static func set(_ on: Bool) {
        #if !targetEnvironment(simulator)
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
              device.hasTorch else { return }
        let isOn = device.torchMode == .on
        guard on != isOn else { return }
        do {
            try device.lockForConfiguration()
            defer { device.unlockForConfiguration() }
            if on {
                try device.setTorchModeOn(level: min(level, AVCaptureDevice.maxAvailableTorchLevel))
            } else {
                device.torchMode = .off
            }
        } catch {
            AppLog.app.error("Torch failed: \(error.localizedDescription, privacy: .public)")
        }
        #endif
    }
}

@MainActor
final class CameraPreviewHandle: NSObject {
    let camera: CameraSource
    private(set) lazy var track: LKRTCVideoTrack = camera.makeTrack()

    init(camera: CameraSource) {
        self.camera = camera
    }
}

/// Simulator stand-in emitting a sweeping moon test pattern so the video path works without camera hardware.
final class TestPatternCapturer: LKRTCVideoCapturer, @unchecked Sendable {
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.testpattern")
    private var timer: DispatchSourceTimer?
    private var pool: CVPixelBufferPool?
    private var frameIndex = 0
    private var width = 640
    private var height = 480

    func start(width: Int, height: Int, fps: Int) {
        queue.async {
            self.width = width
            self.height = height
            let attrs: [String: Any] = [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                kCVPixelBufferWidthKey as String: width,
                kCVPixelBufferHeightKey as String: height,
                kCVPixelBufferIOSurfacePropertiesKey as String: [:] as [String: Any],
            ]
            CVPixelBufferPoolCreate(nil, nil, attrs as CFDictionary, &self.pool)
            let timer = DispatchSource.makeTimerSource(queue: self.queue)
            timer.schedule(deadline: .now(), repeating: 1.0 / Double(fps))
            timer.setEventHandler { [weak self] in self?.emitFrame() }
            timer.resume()
            self.timer = timer
        }
    }

    func stop() {
        queue.async {
            self.timer?.cancel()
            self.timer = nil
        }
    }

    private func emitFrame() {
        guard let pool else { return }
        var buffer: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer)
        guard let buffer else { return }
        draw(into: buffer)
        let rtcBuffer = LKRTCCVPixelBuffer(pixelBuffer: buffer)
        let timestamp = Int64(DispatchTime.now().uptimeNanoseconds)
        let frame = LKRTCVideoFrame(buffer: rtcBuffer, rotation: ._0, timeStampNs: timestamp)
        delegate?.capturer(self, didCapture: frame)
        frameIndex += 1
    }

    private func draw(into buffer: CVPixelBuffer) {
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let base = CVPixelBufferGetBaseAddress(buffer),
              let ctx = CGContext(
                  data: base,
                  width: width,
                  height: height,
                  bitsPerComponent: 8,
                  bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                  space: CGColorSpaceCreateDeviceRGB(),
                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
              ) else { return }
        let w = CGFloat(width), h = CGFloat(height)
        let bars: [UInt32] = [0x14152E, 0x2B2D58, 0xF4B968, 0x8FD9B4, 0xFF8F7A, 0xA6A3C2, 0xF2EDE4]
        let barWidth = w / CGFloat(bars.count)
        for (i, hex) in bars.enumerated() {
            ctx.setFillColor(Self.color(hex))
            ctx.fill(CGRect(x: CGFloat(i) * barWidth, y: 0, width: barWidth + 1, height: h * 0.25))
        }
        ctx.setFillColor(Self.color(0x14152E))
        ctx.fill(CGRect(x: 0, y: h * 0.25, width: w, height: h * 0.75))
        let t = CGFloat(frameIndex % 150) / 150
        let r = h * 0.12
        let cx = r + (w - 2 * r) * t
        ctx.setFillColor(Self.color(0xF4B968))
        ctx.fillEllipse(in: CGRect(x: cx - r, y: h * 0.55 - r, width: 2 * r, height: 2 * r))
        ctx.setFillColor(Self.color(0x14152E))
        ctx.fillEllipse(in: CGRect(x: cx - r * 0.45, y: h * 0.55 - r * 0.7, width: 1.6 * r, height: 1.6 * r))
    }

    private static func color(_ hex: UInt32) -> CGColor {
        CGColor(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}
