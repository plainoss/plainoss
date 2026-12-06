import AVFoundation
import BabyMonitorKit
import LiveKitWebRTC

/**
 * One WebRTC call (unified plan).
 *
 * Parent (offers): an audio transceiver that receives, and sends only while talking (talking switches the
 * direction, which needs a new offer: [PeerListener.onNegotiationNeeded]); a receive-only video transceiver.
 * Nursery (answers): sends its microphone and receives talk-back; sends the camera on the pre-negotiated video
 * transceiver only while someone watches, by swapping the sender's track (no renegotiation).
 *
 * The Kotlin engines call in on the main thread; WebRTC calls back on its own threads, so every callback hops to
 * the main thread and is dropped once the peer is closed.
 */
final class RtcPeer: NSObject, Peer, LKRTCPeerConnectionDelegate {
    private let role: PeerRole
    private let listener: PeerListener
    private weak var media: WebRtcMedia?
    private var pc: LKRTCPeerConnection?
    private var audioTransceiver: LKRTCRtpTransceiver?
    private var videoTransceiver: LKRTCRtpTransceiver?
    private var micTrack: LKRTCAudioTrack?
    private var cameraTrack: LKRTCVideoTrack?
    private var remoteAudio: LKRTCAudioTrack?
    private var remoteVideo: LKRTCVideoTrack?
    private let level = AudioLevelMeter()
    private let received = ReceivedAudioTap()
    private let videoActivity = VideoActivityMonitor()
    private var playbackMuted = false
    private var playbackGain: Float = 1
    private var talking = false
    private(set) var sendsVideo = false
    private var closed = false

    private static let constraints = LKRTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)

    init(media: WebRtcMedia, config: PeerConfig, listener: PeerListener) {
        self.role = config.role
        self.listener = listener
        self.media = media
        super.init()

        let rtcConfig = LKRTCConfiguration()
        rtcConfig.sdpSemantics = .unifiedPlan
        rtcConfig.iceServers = config.iceServers.map { server in
            LKRTCIceServer(urlStrings: server.urls, username: server.username, credential: server.credential)
        }
        rtcConfig.bundlePolicy = .maxBundle
        rtcConfig.rtcpMuxPolicy = .require
        // Keep gathering so a Wi-Fi ↔ cellular switch finds new paths without a new call.
        rtcConfig.continualGatheringPolicy = .gatherContinually
        rtcConfig.tcpCandidatePolicy = .enabled
        pc = media.factory.peerConnection(with: rtcConfig, constraints: Self.constraints, delegate: self)

        videoActivity.onChange = { [weak self] active in
            guard let self, !self.closed else { return }
            self.listener.onRemoteVideo(active: active)
        }

        if role == .parent, let pc {
            let audioInit = LKRTCRtpTransceiverInit()
            audioInit.direction = .recvOnly
            audioTransceiver = pc.addTransceiver(of: .audio, init: audioInit)
            let videoInit = LKRTCRtpTransceiverInit()
            videoInit.direction = .recvOnly
            videoTransceiver = pc.addTransceiver(of: .video, init: videoInit)
            attachRemoteTracks()
        }
    }

    // MARK: Peer

    func createOffer(callback: SdpCallback) {
        guard let pc, !closed else { return callback.onError(message: "closed") }
        pc.offer(for: Self.constraints) { [weak self] sdp, error in
            guard let self, let sdp else {
                return Self.fail(callback, "createOffer: \(error?.localizedDescription ?? "no sdp")")
            }
            pc.setLocalDescription(sdp) { error in
                if let error { return Self.fail(callback, "setLocalDescription(offer): \(error.localizedDescription)") }
                DispatchQueue.main.async {
                    guard !self.closed else { return callback.onError(message: "closed") }
                    callback.onSuccess(sdp: sdp.sdp)
                }
            }
        }
    }

    func answer(remoteOfferSdp: String, callback: SdpCallback) {
        guard let pc, !closed else { return callback.onError(message: "closed") }
        pc.setRemoteDescription(LKRTCSessionDescription(type: .offer, sdp: remoteOfferSdp)) { [weak self] error in
            if let error { return Self.fail(callback, "setRemoteDescription(offer): \(error.localizedDescription)") }
            DispatchQueue.main.async {
                guard let self, !self.closed else { return callback.onError(message: "closed") }
                self.configureNurseryTransceivers()
                pc.answer(for: Self.constraints) { sdp, error in
                    guard let sdp else { return Self.fail(callback, "createAnswer: \(error?.localizedDescription ?? "no sdp")") }
                    pc.setLocalDescription(sdp) { error in
                        if let error { return Self.fail(callback, "setLocalDescription(answer): \(error.localizedDescription)") }
                        DispatchQueue.main.async {
                            guard !self.closed else { return callback.onError(message: "closed") }
                            self.tuneVideoSender()
                            self.checkTalkBackPlayout()
                            callback.onSuccess(sdp: sdp.sdp)
                        }
                    }
                }
            }
        }
    }

    func acceptAnswer(sdp: String, callback: SdpCallback) {
        guard let pc, !closed else { return callback.onError(message: "closed") }
        pc.setRemoteDescription(LKRTCSessionDescription(type: .answer, sdp: sdp)) { [weak self] error in
            if let error { return Self.fail(callback, "setRemoteDescription(answer): \(error.localizedDescription)") }
            DispatchQueue.main.async {
                guard let self, !self.closed else { return callback.onError(message: "closed") }
                callback.onSuccess(sdp: "")
            }
        }
    }

    func addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int32) {
        guard let pc, !closed else { return }
        pc.add(LKRTCIceCandidate(sdp: candidate, sdpMLineIndex: sdpMLineIndex, sdpMid: sdpMid)) { error in
            if let error { Log.rtc.error("addIceCandidate: \(error.localizedDescription)") }
        }
    }

    func setVideoSending(on: Bool) {
        guard role == .nursery, !closed, on != sendsVideo, let media else { return }
        sendsVideo = on
        if on {
            media.camera.acquire()
            if cameraTrack == nil { cameraTrack = media.camera.makeTrack() }
            videoTransceiver?.sender.track = cameraTrack
        } else {
            videoTransceiver?.sender.track = nil
            media.camera.release()
        }
        Log.rtc.info("Video sending \(on)")
    }

    func setTalking(on: Bool) {
        guard role == .parent, !closed, on != talking, let media, let transceiver = audioTransceiver else { return }
        talking = on
        var error: NSError?
        if on {
            let track = media.makeMicTrack(talk: true)
            micTrack = track
            transceiver.sender.track = track
            transceiver.setDirection(.sendRecv, error: &error)
        } else {
            // Stop sending at once; the renegotiation to receive-only then releases the microphone.
            micTrack?.isEnabled = false
            transceiver.sender.track = nil
            micTrack = nil
            transceiver.setDirection(.recvOnly, error: &error)
        }
        if let error { Log.rtc.error("setDirection: \(error.localizedDescription)") }
        // WebRTC also reports negotiation-needed; the engine ignores it until the first answer is in.
    }

    /** A gain on the received audio before it plays (1 = as received), e.g. the parent's listening volume. */
    func setPlaybackGain(gain: Float) {
        guard !closed else { return }
        playbackGain = gain
        remoteAudio?.source.volume = Double(gain)
    }

    /** Hands the received audio (16 kHz mono, before the volume) to the parent's howl detector, or stops. */
    func setReceivedAudioSink(sink: ((KotlinShortArray, KotlinInt) -> Void)?) {
        guard !closed else { return }
        received.setSink(sink.map { callback in { data in IosBridge.shared.deliver(callback: callback, data: data) } })
    }

    func setPlaybackMuted(muted: Bool) {
        guard !closed else { return }
        playbackMuted = muted
        // A disabled remote track plays silence; the call (and the level meter, which taps before the volume)
        // keeps running.
        remoteAudio?.isEnabled = !muted
    }

    func stats(callback: @escaping (PeerStats) -> Void) {
        guard let pc, !closed else { return callback(PeerStats(roundTripMs: nil, inboundAudioLevel: nil, relayed: false, videoWidth: 0, videoHeight: 0)) }
        let audioLevel = level.currentLevel()
        let videoSize = videoActivity.size
        pc.statistics { report in
            let stats = Self.summarize(report)
            let width = videoSize.width > 0 ? Int32(videoSize.width) : stats.width
            let height = videoSize.height > 0 ? Int32(videoSize.height) : stats.height
            let result = PeerStats(
                roundTripMs: stats.rttMs.map { KotlinInt(int: Int32($0)) },
                inboundAudioLevel: audioLevel.map { KotlinFloat(float: $0) },
                relayed: stats.relayed, videoWidth: width, videoHeight: height
            )
            DispatchQueue.main.async { callback(result) }
        }
    }

    var videoHandle: Any? { remoteVideo }

    func close() {
        guard !closed else { return }
        closed = true
        videoActivity.stop()
        if let remoteVideo { remoteVideo.remove(videoActivity) }
        remoteAudio?.remove(level)
        remoteAudio?.remove(received)
        received.setSink(nil)
        micTrack?.isEnabled = false
        if sendsVideo {
            sendsVideo = false
            videoTransceiver?.sender.track = nil
            media?.camera.release()
        }
        if let pc {
            pc.delegate = nil
            // Stopping WebRTC's audio can block in Core Audio: close on the audio queue, not the main thread.
            if let media { media.closeOffMain(pc) } else { AudioSessionManager.queue.async { pc.close() } }
        }
        pc = nil
        media?.peerClosed(self)
    }

    deinit {
        if !closed, let pc { AudioSessionManager.queue.async { pc.close() } }
    }

    // MARK: setup

    private func configureNurseryTransceivers() {
        guard role == .nursery, let pc, let media else { return }
        for transceiver in pc.transceivers {
            var error: NSError?
            switch transceiver.mediaType {
            case .audio:
                audioTransceiver = transceiver
                if micTrack == nil { micTrack = media.makeMicTrack(talk: false) }
                if transceiver.sender.track == nil { transceiver.sender.track = micTrack }
                if transceiver.direction != .sendRecv { transceiver.setDirection(.sendRecv, error: &error) }
            case .video:
                videoTransceiver = transceiver
                if transceiver.direction != .sendOnly { transceiver.setDirection(.sendOnly, error: &error) }
                if sendsVideo {
                    if cameraTrack == nil { cameraTrack = media.camera.makeTrack() }
                    transceiver.sender.track = cameraTrack
                }
            default:
                break
            }
            if let error { Log.rtc.error("setDirection: \(error.localizedDescription)") }
        }
        attachRemoteTracks()
    }

    /** Receivers exist as soon as their transceiver does; their tracks carry media once negotiated. */
    private func attachRemoteTracks() {
        if remoteAudio == nil, let track = audioTransceiver?.receiver.track as? LKRTCAudioTrack {
            remoteAudio = track
            track.add(level)
            if role == .parent { track.add(received) }
            track.isEnabled = !playbackMuted
            track.source.volume = Double(playbackGain)
        }
        if role == .parent, remoteVideo == nil, let track = videoTransceiver?.receiver.track as? LKRTCVideoTrack {
            remoteVideo = track
            track.add(videoActivity)
            videoActivity.start()
        }
    }

    /**
     * Nursery, after each answer: when the parent now sends (talk-back), make sure WebRTC's audio device plays it.
     * WebRTC starts playout itself when the receive stream starts; this is a safety net for the nursery's engine,
     * which has been recording on its own since long before the call, and it logs what the device does.
     */
    private func checkTalkBackPlayout() {
        guard role == .nursery, let transceiver = audioTransceiver, let media else { return }
        var direction = LKRTCRtpTransceiverDirection.inactive
        guard transceiver.currentDirection(&direction) else { return }
        let receives = direction == .sendRecv || direction == .recvOnly
        Log.audio.info("Nursery audio direction \(direction.rawValue): talk-back \(receives ? "on" : "off", privacy: .public)")
        guard receives else { return }
        media.ensurePlayout()
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { [weak self, weak media] in
            guard let self, !self.closed, let media else { return }
            let level = self.level.currentLevel()
            media.logAudioDevice("talk-back +2 s, remote level \(level.map { String(format: "%.3f", $0) } ?? "none (not rendered)")")
        }
    }

    /** Sleeping babies don't need much: 640×480 at 15 fps, about 600 kbps; drop resolution before frame rate. */
    private func tuneVideoSender() {
        guard let sender = videoTransceiver?.sender else { return }
        let parameters = sender.parameters
        guard !parameters.encodings.isEmpty else { return }
        for encoding in parameters.encodings {
            encoding.maxBitrateBps = 600_000
            encoding.maxFramerate = 15
        }
        parameters.degradationPreference = NSNumber(value: LKRTCDegradationPreference.maintainFramerate.rawValue)
        sender.parameters = parameters
    }

    private static func fail(_ callback: SdpCallback, _ message: String) {
        Log.rtc.error("\(message, privacy: .public)")
        DispatchQueue.main.async { callback.onError(message: message) }
    }

    // MARK: stats

    private struct Summary {
        var rttMs: Int?
        var relayed = false
        var width: Int32 = 0
        var height: Int32 = 0
    }

    private static func summarize(_ report: LKRTCStatisticsReport) -> Summary {
        var summary = Summary()
        let all = report.statistics
        var pairId: String?
        for stat in all.values where stat.type == "transport" {
            pairId = stat.values["selectedCandidatePairId"] as? String
        }
        let pair = pairId.flatMap { all[$0] } ?? all.values.first { stat in
            stat.type == "candidate-pair" && (stat.values["nominated"] as? NSNumber)?.boolValue == true
                && stat.values["state"] as? String == "succeeded"
        }
        if let pair {
            if let rtt = pair.values["currentRoundTripTime"] as? NSNumber { summary.rttMs = Int(rtt.doubleValue * 1000) }
            let local = (pair.values["localCandidateId"] as? String).flatMap { all[$0] }
            let remote = (pair.values["remoteCandidateId"] as? String).flatMap { all[$0] }
            summary.relayed = [local, remote].contains { ($0?.values["candidateType"] as? String) == "relay" }
        }
        for stat in all.values where stat.type == "inbound-rtp" && stat.values["kind"] as? String == "video" {
            summary.width = (stat.values["frameWidth"] as? NSNumber)?.int32Value ?? 0
            summary.height = (stat.values["frameHeight"] as? NSNumber)?.int32Value ?? 0
        }
        return summary
    }

    // MARK: LKRTCPeerConnectionDelegate (WebRTC's signaling thread)

    func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange stateChanged: LKRTCSignalingState) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didAdd stream: LKRTCMediaStream) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didRemove stream: LKRTCMediaStream) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCIceConnectionState) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCIceGatheringState) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didRemove candidates: [LKRTCIceCandidate]) {}
    func peerConnection(_ peerConnection: LKRTCPeerConnection, didOpen dataChannel: LKRTCDataChannel) {}

    func peerConnectionShouldNegotiate(_ peerConnection: LKRTCPeerConnection) {
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.closed, self.role == .parent else { return }
            self.listener.onNegotiationNeeded()
        }
    }

    func peerConnection(_ peerConnection: LKRTCPeerConnection, didGenerate candidate: LKRTCIceCandidate) {
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.closed else { return }
            self.listener.onIceCandidate(candidate: candidate.sdp, sdpMid: candidate.sdpMid, sdpMLineIndex: candidate.sdpMLineIndex)
        }
    }

    func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCPeerConnectionState) {
        let state: PeerState
        switch newState {
        case .new: state = .theNew
        case .connecting: state = .connecting
        case .connected: state = .connected
        case .disconnected: state = .disconnected
        case .failed: state = .failed
        case .closed: state = .closed
        @unknown default: return
        }
        Log.rtc.info("Peer (\(self.role.name, privacy: .public)) \(state.name, privacy: .public)")
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.closed else { return }
            self.listener.onState(state: state)
        }
    }

    func peerConnection(_ peerConnection: LKRTCPeerConnection, didStartReceivingOn transceiver: LKRTCRtpTransceiver) {
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.closed else { return }
            self.attachRemoteTracks()
        }
    }
}

/** Level (0–1) of the received audio, measured before the playback volume so it works while muted. */
final class AudioLevelMeter: NSObject, LKRTCAudioRenderer {
    private let lock = NSLock()
    private var level: Float = 0
    private var lastAt = Date.distantPast

    func render(pcmBuffer: AVAudioPCMBuffer) {
        let n = Int(pcmBuffer.frameLength)
        guard n > 0 else { return }
        var peak: Float = 0
        if let data = pcmBuffer.floatChannelData {
            for c in 0..<Int(pcmBuffer.format.channelCount) {
                for i in 0..<n { peak = max(peak, abs(data[c][i])) }
            }
        } else if let data = pcmBuffer.int16ChannelData {
            var p: Int32 = 0
            for c in 0..<Int(pcmBuffer.format.channelCount) {
                for i in 0..<n { p = max(p, abs(Int32(data[c][i]))) }
            }
            peak = Float(p) / 32768
        }
        lock.lock()
        // Fast attack, slow release, like a VU meter.
        level = peak > level ? peak : level * 0.9 + peak * 0.1
        lastAt = Date()
        lock.unlock()
    }

    /** Nil when no audio arrived recently. */
    func currentLevel() -> Float? {
        lock.lock()
        defer { lock.unlock() }
        guard Date().timeIntervalSince(lastAt) < 2 else { return nil }
        return min(1, level)
    }
}

/** The received audio, before the playback volume, as 16 kHz mono PCM for the shared howl detector. */
final class ReceivedAudioTap: NSObject, LKRTCAudioRenderer {
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.received", qos: .userInitiated)
    private let lock = NSLock()
    private var sink: ((Data) -> Void)?
    private let resampler = PcmResampler()

    func setSink(_ sink: ((Data) -> Void)?) {
        lock.lock()
        self.sink = sink
        lock.unlock()
    }

    func render(pcmBuffer: AVAudioPCMBuffer) {
        lock.lock()
        let sink = self.sink
        lock.unlock()
        // Resample on WebRTC's render thread (the buffer is only valid now), deliver off it.
        guard let sink, let float = Self.floatBuffer(pcmBuffer), let pcm = resampler.convert(float) else { return }
        queue.async { sink(pcm) }
    }

    /** The resampler takes deinterleaved Float32; WebRTC may render Int16. */
    private static func floatBuffer(_ buffer: AVAudioPCMBuffer) -> AVAudioPCMBuffer? {
        if buffer.floatChannelData != nil, !buffer.format.isInterleaved { return buffer }
        let n = Int(buffer.frameLength)
        let channels = Int(buffer.format.channelCount)
        guard n > 0, channels > 0, let src = buffer.int16ChannelData,
              let format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: buffer.format.sampleRate, channels: 1, interleaved: false),
              let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: buffer.frameLength) else { return nil }
        out.frameLength = buffer.frameLength
        let dst = out.floatChannelData![0]
        let interleaved = buffer.format.isInterleaved
        let scale = 1 / (32768 * Float(channels))
        for i in 0..<n {
            var sum: Float = 0
            for c in 0..<channels { sum += Float(interleaved ? src[0][i * channels + c] : src[c][i]) }
            dst[i] = sum * scale
        }
        return out
    }
}

/** Tells whether remote video frames are arriving (the nursery swaps its camera in and out without SDP). */
final class VideoActivityMonitor: NSObject, LKRTCVideoRenderer {
    var onChange: ((Bool) -> Void)?
    private let lock = NSLock()
    private var lastFrameAt = Date.distantPast
    private var frameSize = CGSize.zero
    private var active = false
    private var timer: Timer?

    var size: CGSize {
        lock.lock()
        defer { lock.unlock() }
        return active ? frameSize : .zero
    }

    func start() {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.check() }
    }

    func stop() {
        timer?.invalidate()
        timer = nil
    }

    func setSize(_ size: CGSize) {
        lock.lock()
        frameSize = size
        lock.unlock()
    }

    func renderFrame(_ frame: LKRTCVideoFrame?) {
        guard let frame else { return }
        lock.lock()
        lastFrameAt = Date()
        let rotated = frame.rotation == ._90 || frame.rotation == ._270
        frameSize = rotated ? CGSize(width: Int(frame.height), height: Int(frame.width)) : CGSize(width: Int(frame.width), height: Int(frame.height))
        let wasActive = active
        active = true
        lock.unlock()
        if !wasActive { DispatchQueue.main.async { self.onChange?(true) } }
    }

    private func check() {
        lock.lock()
        let stale = active && Date().timeIntervalSince(lastFrameAt) > 2
        if stale { active = false }
        lock.unlock()
        if stale { onChange?(false) }
    }
}
