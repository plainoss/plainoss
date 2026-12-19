import AVFoundation
import LiveKitWebRTC

/// Owns the shared `LKRTCPeerConnectionFactory`, LiveKit audio device observer, mic input tap, and camera source.
@MainActor
final class WebRtcMedia {
    let factory: LKRTCPeerConnectionFactory
    let inputTap = InputTap()
    private let audioObserver: AudioDeviceObserver
    private(set) lazy var camera: CameraSource = {
        let src = CameraSource(factory: factory)
        src.torchWanted = { [weak self] in self?.torchOn ?? false }
        return src
    }()
    private var torchOn = false
    private var cameraFront = false

    private static let nurseryProcessing = LKRTCAudioProcessingOptions(
        echoCancellation: false,
        noiseSuppression: false,
        autoGainControl: false,
        highPassFilter: false
    )
    private static let talkProcessing = LKRTCAudioProcessingOptions(
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
        highPassFilter: true
    )

    init() {
        AudioSessionManager.shared.alignWebRtcConfiguration()
        let observer = AudioDeviceObserver(inputTap: inputTap)
        self.audioObserver = observer
        let encoderFactory = LKRTCDefaultVideoEncoderFactory()
        let decoderFactory = LKRTCDefaultVideoDecoderFactory()
        self.factory = LKRTCPeerConnectionFactory(
            audioDeviceModuleType: .audioEngine,
            bypassVoiceProcessing: true,
            encoderFactory: encoderFactory,
            decoderFactory: decoderFactory,
            audioProcessingModule: nil
        )
        self.factory.audioDeviceModule.observer = observer
        // Never Apple's Voice Processing I/O: WebRTC's software processing does echo cancellation (see
        // nurseryProcessing). Left allowed, the ADM re-enables VPIO when it recreates its engine after a route
        // change, which switches the session to voiceChat mode (processed, quieter audio) and flips back and forth.
        let vpResult = self.factory.audioDeviceModule.setPlatformVoiceProcessingAllowed(false)
        if vpResult != 0 {
            AppLog.audio.error("Disallowing platform voice processing failed: \(vpResult)")
        }
    }

    func createPeer(config: PeerConfig, listener: any PeerListener) -> RtcPeer {
        RtcPeer(media: self, config: config, listener: listener)
    }

    func localPreviewHandle() -> CameraPreviewHandle {
        CameraPreviewHandle(camera: camera)
    }

    lazy var cameras: CameraCapabilities = CameraSource.info()

    func setCameraFacing(front: Bool) {
        cameraFront = front
        camera.setFacing(front: front)
    }

    func setTorch(on: Bool) {
        torchOn = on
        Torch.set(on)
    }

    func setInBackground(_ background: Bool) {
        camera.setSuspended(background)
    }

    func makeMicTrack(talk: Bool) -> LKRTCAudioTrack {
        let source = factory.audioSource(with: nil)
        let track = factory.audioTrack(with: source, trackId: "mic-\(UUID().uuidString.prefix(8))")
        let result = track.setAudioProcessingOptions(talk ? Self.talkProcessing : Self.nurseryProcessing)
        if !result.isSuccess {
            AppLog.audio.error("Audio processing options: \(result.message, privacy: .public)")
        }
        return track
    }
}

private final class AudioDeviceObserver: NSObject, LKRTCAudioDeviceModuleDelegate, @unchecked Sendable {
    private let inputTap: InputTap

    init(inputTap: InputTap) {
        self.inputTap = inputTap
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        didReceiveSpeechActivityEvent speechActivityEvent: LKRTCSpeechActivityEvent
    ) {}

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, didCreateEngine engine: AVAudioEngine) -> Int {
        AppLog.audio.debug("WebRTC audio engine created")
        return 0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        willEnableEngine engine: AVAudioEngine,
        isPlayoutEnabled: Bool,
        isRecordingEnabled: Bool,
        isVoiceProcessingEnabled: Bool
    ) -> Int {
        if !Thread.isMainThread { AudioSessionManager.shared.ensureActive() }
        return 0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        willStartEngine engine: AVAudioEngine,
        isPlayoutEnabled: Bool,
        isRecordingEnabled: Bool
    ) -> Int {
        if !Thread.isMainThread { AudioSessionManager.shared.ensureActive() }
        return 0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        didStopEngine engine: AVAudioEngine,
        isPlayoutEnabled: Bool,
        isRecordingEnabled: Bool
    ) -> Int {
        0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        didDisableEngine engine: AVAudioEngine,
        isPlayoutEnabled: Bool,
        isRecordingEnabled: Bool
    ) -> Int {
        0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, willReleaseEngine engine: AVAudioEngine) -> Int {
        inputTap.remove()
        return 0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        engine: AVAudioEngine,
        configureInputFromSource source: AVAudioNode?,
        toDestination destination: AVAudioNode,
        format: AVAudioFormat,
        context: [AnyHashable: Any]
    ) -> Int {
        guard let source else { return 0 }
        engine.connect(source, to: destination, format: format)
        inputTap.install(on: source, format: format)
        return 0
    }

    func audioDeviceModule(
        _ audioDeviceModule: LKRTCAudioDeviceModule,
        engine: AVAudioEngine,
        configureOutputFromSource source: AVAudioNode,
        toDestination destination: AVAudioNode?,
        format: AVAudioFormat,
        context: [AnyHashable: Any]
    ) -> Int {
        0
    }

    func audioDeviceModuleDidUpdateDevices(_ audioDeviceModule: LKRTCAudioDeviceModule) {}
}
