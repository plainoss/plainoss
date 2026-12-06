import AVFoundation
import BabyMonitorKit
import LiveKitWebRTC

/**
 * The iOS [MediaPlatform]: one WebRTC factory with LiveKit's AVAudioEngine audio device, the nursery microphone
 * tap, the shared camera, and speaker routing. Kotlin calls in on the main thread; anything that can block in
 * Core Audio (session activation, recording start/stop, closing calls) runs on [AudioSessionManager.queue].
 */
final class WebRtcMedia: NSObject, MediaPlatform {
    /** Microphone processing on the nursery: echo cancellation for talk-back (WebRTC's own, not Apple's voice
     *  processing, which couples noise suppression to it), no noise suppression and no gain control so the
     *  detector and the parent hear the room as it is. */
    static let nurseryProcessing = LKRTCAudioProcessingOptions(
        echoCancellationOptions: LKRTCAudioProcessingComponentOptions(enabled: true, mode: .software),
        noiseSuppressionOptions: LKRTCAudioProcessingComponentOptions(enabled: false),
        autoGainControlOptions: LKRTCAudioProcessingComponentOptions(enabled: false),
        highPassFilterOptions: LKRTCAudioProcessingComponentOptions(enabled: true, mode: .software)
    )

    /** Parent talk-back is speech: the full voice chain. */
    static let talkProcessing = LKRTCAudioProcessingOptions.communication()

    let inputTap = InputTap()
    private lazy var admObserver = AudioDeviceObserver(inputTap: inputTap)

    private let factoryLock = NSLock()
    private var factoryInstance: LKRTCPeerConnectionFactory?

    /**
     * Created once, under a lock. Creating it can touch Core Audio, so [init] starts that on the audio queue right
     * away; by the time the main thread needs a peer it is normally ready.
     */
    var factory: LKRTCPeerConnectionFactory {
        factoryLock.lock()
        defer { factoryLock.unlock() }
        if let factoryInstance { return factoryInstance }
        LKRTCInitializeSSL()
        AudioSessionManager.shared.alignWebRtcConfiguration()
        let factory = LKRTCPeerConnectionFactory(
            audioDeviceModuleType: .audioEngine,
            bypassVoiceProcessing: false,
            encoderFactory: LKRTCDefaultVideoEncoderFactory(),
            decoderFactory: LKRTCDefaultVideoDecoderFactory(),
            audioProcessingModule: nil
        )
        factory.audioDeviceModule.observer = admObserver
        // Never Apple's Voice Processing I/O: WebRTC's software processing does echo cancellation (see
        // nurseryProcessing). Left allowed, the ADM re-enables VPIO when it recreates its engine after a route
        // change, which switches the session to voiceChat mode (processed, quieter audio) and flips back and forth.
        let vpResult = factory.audioDeviceModule.setPlatformVoiceProcessingAllowed(false)
        if vpResult != 0 { Log.audio.error("Disallowing platform voice processing failed: \(vpResult)") }
        factoryInstance = factory
        return factory
    }

    private var cameraSource: CameraSource?
    // Main thread: the nursery's camera choice and flashlight, kept for when the camera (re)starts.
    private var cameraFront = false
    private var torchOn = false

    /** Created on first use, so a parent phone never touches the camera. */
    var camera: CameraSource {
        if let cameraSource { return cameraSource }
        let source = CameraSource(factory: factory)
        source.setFacing(front: cameraFront)
        source.torchWanted = { [weak self] in self?.torchOn ?? false }
        cameraSource = source
        return source
    }

    private static var audioQueue: DispatchQueue { AudioSessionManager.queue }

    // Nursery microphone state: only touched on the audio queue.
    private var micSink: ((Data) -> Void)?
    private var fallbackMic: EngineMicCapture?
    // Main thread only.
    private var micWatchdog: Timer?
    private var peers = NSHashTable<RtcPeer>.weakObjects()
    private var observers: [NSObjectProtocol] = []

    override init() {
        super.init()
        Self.audioQueue.async { [weak self] in _ = self?.factory }
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AudioSessionManager.didResume, object: nil, queue: nil) { [weak self] _ in
            Self.audioQueue.async { self?.restartMic(reason: "audio session resumed") }
        })
    }

    // MARK: peers

    func createPeer(config: PeerConfig, listener: PeerListener) -> Peer {
        AudioSessionManager.shared.acquire(.call)
        let peer = RtcPeer(media: self, config: config, listener: listener)
        peers.add(peer)
        return peer
    }

    /** Main thread. The peer connection itself is closed on the audio queue (see [closeOffMain]). */
    func peerClosed(_ peer: RtcPeer) {
        peers.remove(peer)
        let last = peers.allObjects.isEmpty
        Self.audioQueue.async {
            if last { AudioSessionManager.shared.releaseNow(.call) }
            // WebRTC stops its audio device when the last call's streams go away, even though the nursery still
            // listens: take the microphone straight back (and once more in case the stop lands a little later).
            guard self.micSink != nil else { return }
            self.resumeRecordingIfStopped()
            Self.audioQueue.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.resumeRecordingIfStopped() }
        }
    }

    /** Closing a peer connection stops WebRTC's audio, which can block in Core Audio: never on the main thread. */
    func closeOffMain(_ pc: LKRTCPeerConnection) {
        Self.audioQueue.async { pc.close() }
    }

    private func resumeRecordingIfStopped() {
        guard micSink != nil, fallbackMic == nil, !factory.audioDeviceModule.isRecording else { return }
        Log.audio.info("Nursery mic: taking the microphone back after the call")
        startRecording()
    }

    func setLoudspeaker(on: Bool) {
        AudioSessionManager.shared.setLoudspeaker(on)
    }

    // MARK: nursery microphone

    /**
     * Returns at once. Capture starts on the audio queue; if the microphone can't be opened at all, PCM simply
     * doesn't arrive (and the watchdog keeps retrying).
     */
    func startNurseryMic(onPcm: @escaping (KotlinShortArray, KotlinInt) -> Void) -> Bool {
        guard IosPermissions.microphoneGranted else {
            Log.audio.error("Nursery mic: no microphone permission")
            return false
        }
        let sink: (Data) -> Void = { data in IosBridge.shared.deliver(callback: onPcm, data: data) }
        Self.audioQueue.async {
            self.micSink = sink
            _ = AudioSessionManager.shared.acquireNow(.nursery)
            self.startRecording()
        }
        startWatchdog()
        return true
    }

    func stopNurseryMic() {
        micWatchdog?.invalidate()
        micWatchdog = nil
        inputTap.setSink(nil)
        Self.audioQueue.async {
            self.inputTap.setSink(nil)
            guard self.micSink != nil else { return }
            self.micSink = nil
            self.fallbackMic?.stop()
            self.fallbackMic = nil
            _ = self.factory.audioDeviceModule.stopRecording()
            AudioSessionManager.shared.releaseNow(.nursery)
        }
    }

    /** Audio queue. WebRTC's audio device records from now on, call or not; the input tap feeds the detector. */
    private func startRecording() {
        guard let sink = micSink else { return }
        inputTap.setSink(sink)
        let adm = factory.audioDeviceModule
        let result = adm.isRecording ? 0 : adm.initAndStartRecording(audioProcessingOptions: Self.nurseryProcessing)
        if result == 0 {
            fallbackMic?.stop()
            fallbackMic = nil
            Log.audio.info("Nursery mic: WebRTC audio device recording")
            return
        }
        Log.audio.error("Nursery mic: WebRTC recording failed (\(result)); using the fallback recorder")
        inputTap.setSink(nil)
        let fallback = fallbackMic ?? EngineMicCapture()
        fallbackMic = fallback
        if !fallback.start(sink) { fallbackMic = nil }
    }

    /** Capture stops after interruptions and some route changes; restart it whenever frames stop coming. */
    private func startWatchdog() {
        micWatchdog?.invalidate()
        micWatchdog = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            guard let self, Date().timeIntervalSince(self.inputTap.lastFrameAt) > 3 else { return }
            Self.audioQueue.async {
                guard self.fallbackMic == nil else { return }
                self.restartMic(reason: "no audio for 3 s")
            }
        }
    }

    /** Audio queue. */
    private func restartMic(reason: String) {
        guard micSink != nil else { return }
        Log.audio.info("Restarting nursery mic: \(reason, privacy: .public)")
        fallbackMic?.stop()
        fallbackMic = nil
        let adm = factory.audioDeviceModule
        if adm.isRecording { _ = adm.stopRecording() }
        _ = AudioSessionManager.shared.acquireNow(.nursery)
        startRecording()
    }

    // MARK: playout

    /**
     * Makes sure WebRTC's audio device plays (nursery talk-back). Normally WebRTC has already started playout when
     * the receive stream started; if not, start it here. Off the main thread, like all audio device work.
     */
    func ensurePlayout() {
        Self.audioQueue.async {
            let adm = self.factory.audioDeviceModule
            self.logAudioDevice("talk-back starts")
            guard !adm.isPlaying else { return }
            self.playoutRescues += 1
            let initResult = adm.isPlayoutInitialized ? 0 : adm.initPlayout()
            let startResult = initResult == 0 ? adm.startPlayout() : initResult
            Log.audio.error("WebRTC playout was not running for talk-back; started it: init \(initResult), start \(startResult)")
            self.logAudioDevice("after starting playout")
        }
    }

    /** How often [ensurePlayout] had to start playout itself (audio queue; diagnostics and tests). */
    private(set) var playoutRescues = 0

    /** Logs the audio device and route state (talk-back diagnostics). */
    func logAudioDevice(_ reason: String) {
        Self.audioQueue.async {
            let adm = self.factory.audioDeviceModule
            let state = adm.engineState
            let session = AVAudioSession.sharedInstance()
            let outputs = session.currentRoute.outputs.map(\.portType.rawValue).joined(separator: ",")
            Log.audio.info("""
                Audio device (\(reason, privacy: .public)): playing \(adm.isPlaying), recording \(adm.isRecording), \
                engine running \(adm.isEngineRunning), out \(state.outputEnabled)/\(state.outputRunning), \
                in \(state.inputEnabled)/\(state.inputRunning) muted \(state.inputMuted); \
                session \(session.category.rawValue, privacy: .public)/\(session.mode.rawValue, privacy: .public) \
                route \(outputs, privacy: .public) volume \(session.outputVolume)
                """)
        }
    }

    // MARK: camera

    func localPreviewHandle() -> Any? {
        CameraPreviewHandle(camera: camera)
    }

    lazy var cameras: CameraInfo = CameraSource.info()

    func setCameraFacing(front: Bool) {
        cameraFront = front
        cameraSource?.setFacing(front: front)
    }

    func setTorch(on: Bool) {
        torchOn = on
        Torch.set(on)
    }

    /** The app went to the background or came back: iOS doesn't allow the camera in the background. */
    func setInBackground(_ background: Bool) {
        cameraSource?.setSuspended(background)
    }

    // MARK: tracks

    func makeMicTrack(talk: Bool) -> LKRTCAudioTrack {
        let source = factory.audioSource(with: nil)
        let track = factory.audioTrack(with: source, trackId: "mic-\(UUID().uuidString.prefix(8))")
        let result = track.setAudioProcessingOptions(talk ? Self.talkProcessing : Self.nurseryProcessing)
        if !result.isSuccess { Log.rtc.error("Audio processing options: \(result.message, privacy: .public)") }
        return track
    }
}

/**
 * Hooks into LiveKit's audio engine: puts the nursery tap on the microphone when the engine wires its input, and
 * makes sure the audio session is active before it starts.
 */
private final class AudioDeviceObserver: NSObject, LKRTCAudioDeviceModuleDelegate {
    private let inputTap: InputTap

    init(inputTap: InputTap) {
        self.inputTap = inputTap
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, didReceiveSpeechActivityEvent speechActivityEvent: LKRTCSpeechActivityEvent) {}

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, didCreateEngine engine: AVAudioEngine) -> Int {
        Log.audio.debug("WebRTC audio engine created")
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, willEnableEngine engine: AVAudioEngine,
                           isPlayoutEnabled: Bool, isRecordingEnabled: Bool, isVoiceProcessingEnabled: Bool) -> Int {
        Log.audio.info("WebRTC audio engine: playout \(isPlayoutEnabled), recording \(isRecordingEnabled), voice processing \(isVoiceProcessingEnabled)")
        if !Thread.isMainThread { AudioSessionManager.shared.ensureActive() }
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, willStartEngine engine: AVAudioEngine,
                           isPlayoutEnabled: Bool, isRecordingEnabled: Bool) -> Int {
        if !Thread.isMainThread { AudioSessionManager.shared.ensureActive() }
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, didStopEngine engine: AVAudioEngine,
                           isPlayoutEnabled: Bool, isRecordingEnabled: Bool) -> Int {
        Log.audio.info("WebRTC audio engine stopped: playout \(isPlayoutEnabled), recording \(isRecordingEnabled)")
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, didDisableEngine engine: AVAudioEngine,
                           isPlayoutEnabled: Bool, isRecordingEnabled: Bool) -> Int {
        Log.audio.info("WebRTC audio engine disabled: playout \(isPlayoutEnabled), recording \(isRecordingEnabled)")
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, willReleaseEngine engine: AVAudioEngine) -> Int {
        Log.audio.info("WebRTC audio engine released")
        inputTap.remove()
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, engine: AVAudioEngine,
                           configureInputFromSource source: AVAudioNode?, toDestination destination: AVAudioNode,
                           format: AVAudioFormat, context: [AnyHashable: Any]) -> Int {
        // No source in manual rendering mode (not used here).
        guard let source else { return 0 }
        // The default wiring (microphone → WebRTC's input mixer), plus our tap on the microphone.
        engine.connect(source, to: destination, format: format)
        inputTap.install(on: source, format: format)
        return 0
    }

    func audioDeviceModule(_ audioDeviceModule: LKRTCAudioDeviceModule, engine: AVAudioEngine,
                           configureOutputFromSource source: AVAudioNode, toDestination destination: AVAudioNode?,
                           format: AVAudioFormat, context: [AnyHashable: Any]) -> Int { 0 }

    func audioDeviceModuleDidUpdateDevices(_ audioDeviceModule: LKRTCAudioDeviceModule) {}
}
