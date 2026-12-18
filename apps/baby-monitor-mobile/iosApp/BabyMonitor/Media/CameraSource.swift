import AVFoundation
import BabyMonitorShared
import CoreGraphics
import CoreVideo
import LiveKitWebRTC
import UIKit

/**
 * The nursery camera as one WebRTC video source shared by every call (and the local preview). It runs only while
 * someone uses it, and never in the background (iOS doesn't allow it): it stops when the app leaves and starts
 * again when it returns, if still wanted. The simulator has no camera, so it gets a moving test pattern instead.
 *
 * It films with the back or the front wide camera ([setFacing]; switching restarts capture on the other camera at
 * once, same video source, so calls and the preview carry on). The flashlight ([Torch]) is independent of capture,
 * but starting or stopping a capture session can reset it, so it is re-applied after each start and stop.
 *
 * Main thread only.
 */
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
    /** A start or stop is under way; [update] runs again when it finishes. */
    private var busy = false
    /** What capture is actually doing (as opposed to what's wanted). */
    private var capturing = false
    private var capturingFront = false
    /** Whether the flashlight should be on; re-applied whenever capture starts or stops. */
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

    /** Films with the front (true) or back camera from now on; switches at once if capturing. */
    func setFacing(front: Bool) {
        guard front != self.front else { return }
        self.front = front
        Log.camera.info("Camera facing \(front ? "front" : "back", privacy: .public)")
        update()
    }

    func setSuspended(_ suspended: Bool) {
        guard suspended != self.suspended else { return }
        self.suspended = suspended
        update()
    }

    /**
     * Brings the camera to what's wanted now, one step at a time. Starting and stopping capture finish later, on
     * AVFoundation's queue; while one is under way ([busy]) nothing else is started, and when it finishes this runs
     * again. Quick on/off/on taps or a flip during a start therefore always settle on the latest wish, and capture is
     * never started on a session that's still stopping (which left the camera stuck and the parent's video blank).
     */
    private func update() {
        guard !busy else { return }
        let want = users > 0 && !suspended
        if want && capturing && capturingFront != front {
            stop() // flip: stop first, the next update starts the other camera
            if !busy { update() } // the test pattern stops at once: start the other side now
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
            Log.camera.error("Camera not authorised")
            return
        }
        guard let device = Self.pickDevice(front: front), let format = Self.pickFormat(device) else {
            Log.camera.error("No usable camera")
            return
        }
        let fps = Self.frameRate(for: format)
        // Scale to about 640 px on the long side keeping the camera's own shape: a fixed 640×480 would make WebRTC
        // crop 16:9 formats to 4:3 (the sides of the cot went missing on iPads and front cameras).
        let dims = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
        let long = max(Int32(1), max(dims.width, dims.height))
        let scale = min(1, Double(Self.width) / Double(long))
        videoSource.adaptOutputFormat(
            toWidth: Int32((Double(dims.width) * scale).rounded()), height: Int32((Double(dims.height) * scale).rounded()),
            fps: Int32(fps)
        )
        busy = true
        capturing = true
        capturingFront = front
        camera.startCapture(with: device, format: format, fps: fps) { [weak self] error in
            if let error { Log.camera.error("Camera start failed: \(error.localizedDescription)") }
            else { Self.tuneForLowLight(device) }
            // After a failure (camera busy in another app, say) wait a little before trying again.
            DispatchQueue.main.asyncAfter(deadline: .now() + (error == nil ? 0 : 2)) {
                guard let self else { return }
                if error != nil { self.capturing = false }
                self.reapplyTorch()
                self.finished()
            }
        }
        Log.camera.info("Camera on (\(device.position == .front ? "front" : "back", privacy: .public))")
    }

    private func stop() {
        if let pattern = capturer as? TestPatternCapturer {
            pattern.stop()
            capturing = false
        } else if let camera = capturer as? LKRTCCameraVideoCapturer {
            busy = true
            camera.stopCapture { [weak self] in
                DispatchQueue.main.async {
                    guard let self else { return }
                    self.capturing = false
                    self.reapplyTorch()
                    self.finished()
                }
            }
            Log.camera.info("Camera off")
        }
    }

    private func reapplyTorch() {
        Torch.set(torchWanted())
    }

    /** The wide camera on the wanted side (by default the back: the phone usually leans facing the cot). */
    private static func pickDevice(front: Bool) -> AVCaptureDevice? {
        let position: AVCaptureDevice.Position = front ? .front : .back
        let devices = LKRTCCameraVideoCapturer.captureDevices()
        return devices.first { $0.position == position && $0.deviceType == .builtInWideAngleCamera }
            ?? devices.first { $0.position == position } ?? devices.first
    }

    /** What this device can film with. The simulator pretends to have both cameras (the test pattern) but no torch. */
    static func info() -> CameraInfo {
        #if targetEnvironment(simulator)
        return CameraInfo(hasBack: true, hasFront: true, hasTorch: false)
        #else
        let devices = AVCaptureDevice.DiscoverySession(
            deviceTypes: [.builtInWideAngleCamera], mediaType: .video, position: .unspecified
        ).devices
        let back = devices.first { $0.position == .back }
        return CameraInfo(hasBack: back != nil, hasFront: devices.contains { $0.position == .front },
                          hasTorch: back?.hasTorch ?? false)
        #endif
    }

    /**
     * The format closest to 640×480 that can run at our frame rate. Some cameras (the iPad's front camera) have
     * small formats that only run at fixed higher rates; asking those for 15 fps makes AVFoundation throw.
     */
    private static func pickFormat(_ device: AVCaptureDevice) -> AVCaptureDevice.Format? {
        let target = Int(width) * Int(height)
        let formats = LKRTCCameraVideoCapturer.supportedFormats(for: device)
        let usable = formats.filter { f in f.videoSupportedFrameRateRanges.contains { $0.minFrameRate <= Double(fps) && Double(fps) <= $0.maxFrameRate } }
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

    /** Our frame rate, moved into a range the format supports (never a rate AVFoundation would reject). */
    static func frameRate(for format: AVCaptureDevice.Format) -> Int {
        let ranges = format.videoSupportedFrameRateRanges
        if ranges.contains(where: { $0.minFrameRate <= Double(fps) && Double(fps) <= $0.maxFrameRate }) { return fps }
        // No range holds 15 fps: the nearest supported whole rate.
        let candidates = ranges.flatMap { [Int($0.minFrameRate.rounded(.up)), Int($0.maxFrameRate.rounded(.down))] }
            .filter { r in ranges.contains { Double(r) >= $0.minFrameRate && Double(r) <= $0.maxFrameRate } }
        return candidates.min { abs($0 - fps) < abs($1 - fps) } ?? fps
    }

    /** Dark nurseries: let auto exposure use long exposures and boost low light where the camera can. */
    private static func tuneForLowLight(_ device: AVCaptureDevice) {
        do {
            try device.lockForConfiguration()
            if device.isLowLightBoostSupported { device.automaticallyEnablesLowLightBoostWhenAvailable = true }
            if device.isExposureModeSupported(.continuousAutoExposure) { device.exposureMode = .continuousAutoExposure }
            device.unlockForConfiguration()
        } catch {
            Log.camera.error("Camera configuration failed: \(error.localizedDescription)")
        }
    }
}

/**
 * The flashlight: the back camera's torch, at half brightness (enough to see the cot, less heat and battery over a
 * night than full power). Works whether or not the camera runs.
 */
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
            Log.camera.info("Torch \(on)")
        } catch {
            Log.camera.error("Torch failed: \(error.localizedDescription)")
        }
        #endif
    }
}

/** What [WebRtcMedia.localPreviewHandle] returns: the camera, running while a video view shows it. */
final class CameraPreviewHandle: NSObject {
    let camera: CameraSource
    private(set) lazy var track: LKRTCVideoTrack = camera.makeTrack()

    init(camera: CameraSource) {
        self.camera = camera
    }
}

/**
 * Simulator stand-in for the camera: a moving test pattern (colour bars, a sweeping moon and a clock), so the
 * whole video path, from capture to the parent's screen, can be tested without hardware.
 */
final class TestPatternCapturer: LKRTCVideoCapturer {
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
              let ctx = CGContext(data: base, width: width, height: height, bitsPerComponent: 8,
                                  bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
        else { return }
        let w = CGFloat(width), h = CGFloat(height)
        let bars: [UInt32] = [0x14152E, 0x2B2D58, 0xF4B968, 0x8FD9B4, 0xFF8F7A, 0xA6A3C2, 0xF2EDE4]
        let barWidth = w / CGFloat(bars.count)
        for (i, hex) in bars.enumerated() {
            ctx.setFillColor(Self.color(hex))
            ctx.fill(CGRect(x: CGFloat(i) * barWidth, y: 0, width: barWidth + 1, height: h * 0.25))
        }
        ctx.setFillColor(Self.color(0x14152E))
        ctx.fill(CGRect(x: 0, y: h * 0.25, width: w, height: h * 0.75))
        // A moon sweeping across, so motion (and freezes) are obvious.
        let t = CGFloat(frameIndex % 150) / 150
        let r = h * 0.12
        let cx = r + (w - 2 * r) * t
        ctx.setFillColor(Self.color(0xF4B968))
        ctx.fillEllipse(in: CGRect(x: cx - r, y: h * 0.55 - r, width: 2 * r, height: 2 * r))
        ctx.setFillColor(Self.color(0x14152E))
        ctx.fillEllipse(in: CGRect(x: cx - r * 0.45, y: h * 0.55 - r * 0.7, width: 1.6 * r, height: 1.6 * r))
        // Frame counter as a row of bits (no text rendering needed).
        for bit in 0..<16 {
            ctx.setFillColor(Self.color(frameIndex & (1 << bit) != 0 ? 0xF2EDE4 : 0x2B2D58))
            ctx.fill(CGRect(x: 16 + CGFloat(bit) * 18, y: h - 32, width: 14, height: 14))
        }
    }

    private static func color(_ hex: UInt32) -> CGColor {
        CGColor(red: CGFloat((hex >> 16) & 0xff) / 255, green: CGFloat((hex >> 8) & 0xff) / 255, blue: CGFloat(hex & 0xff) / 255, alpha: 1)
    }
}
