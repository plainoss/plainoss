import AVFoundation
import BabyMonitorCore
import LiveKitWebRTC

enum PeerRole: Sendable {
    case nursery
    case parent
}

struct PeerConfig: Sendable {
    let role: PeerRole
    let iceServers: [IceServer]
}

@MainActor
protocol PeerListener: AnyObject {
    func onIceCandidate(sdpMid: String?, sdpMLineIndex: Int32, candidate: String)
    func onConnectionState(_ state: LKRTCPeerConnectionState)
    func onNegotiationNeeded()
    func onRemoteVideo(active: Bool)
}

/// One unified-plan WebRTC call.
/// Parent offers (recvOnly audio, toggled to sendRecv while talking; recvOnly video).
/// Nursery answers (sends mic, receives talkback; swaps camera track onto video transceiver when watched).
@MainActor
final class RtcPeer: NSObject {
    private let role: PeerRole
    private weak var listener: (any PeerListener)?
    private weak var media: WebRtcMedia?
    private var pc: LKRTCPeerConnection?
    private var audioTransceiver: LKRTCRtpTransceiver?
    private var videoTransceiver: LKRTCRtpTransceiver?
    private var micTrack: LKRTCAudioTrack?
    private var cameraTrack: LKRTCVideoTrack?
    private var remoteAudio: LKRTCAudioTrack?
    private(set) var remoteVideo: LKRTCVideoTrack?
    private var playbackMuted = false
    private var playbackGain: Float = 1
    private var talking = false
    private(set) var sendsVideo = false
    private var closed = false

    private static let constraints = LKRTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)

    init(media: WebRtcMedia, config: PeerConfig, listener: any PeerListener) {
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
        rtcConfig.continualGatheringPolicy = .gatherContinually
        rtcConfig.tcpCandidatePolicy = .enabled
        pc = media.factory.peerConnection(with: rtcConfig, constraints: Self.constraints, delegate: self)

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

    func createOffer() async throws -> String {
        guard let pc, !closed else { throw SignalApiError.invalidURL }
        let sdpText: String = try await withCheckedThrowingContinuation { continuation in
            pc.offer(for: Self.constraints) { sdp, error in
                if let error {
                    continuation.resume(throwing: error)
                } else if let sdp {
                    continuation.resume(returning: sdp.sdp)
                } else {
                    continuation.resume(throwing: SignalApiError.decodingFailed)
                }
            }
        }
        guard !closed else { throw SignalApiError.invalidURL }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            pc.setLocalDescription(LKRTCSessionDescription(type: .offer, sdp: sdpText)) { error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
        guard !closed else { throw SignalApiError.invalidURL }
        return sdpText
    }

    func answer(remoteOfferSdp: String) async throws -> String {
        guard let pc, !closed else { throw SignalApiError.invalidURL }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            pc.setRemoteDescription(LKRTCSessionDescription(type: .offer, sdp: remoteOfferSdp)) { error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
        guard !closed else { throw SignalApiError.invalidURL }
        configureNurseryTransceivers()
        let sdpText: String = try await withCheckedThrowingContinuation { continuation in
            pc.answer(for: Self.constraints) { sdp, error in
                if let error {
                    continuation.resume(throwing: error)
                } else if let sdp {
                    continuation.resume(returning: sdp.sdp)
                } else {
                    continuation.resume(throwing: SignalApiError.decodingFailed)
                }
            }
        }
        guard !closed else { throw SignalApiError.invalidURL }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            pc.setLocalDescription(LKRTCSessionDescription(type: .answer, sdp: sdpText)) { error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
        guard !closed else { throw SignalApiError.invalidURL }
        return sdpText
    }

    func setRemoteAnswer(sdp: String) async throws {
        guard let pc, !closed else { return }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            pc.setRemoteDescription(LKRTCSessionDescription(type: .answer, sdp: sdp)) { error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
        guard !closed else { return }
        attachRemoteTracks()
    }

    func addIceCandidate(sdpMid: String?, sdpMLineIndex: Int32, candidate: String) {
        guard let pc, !closed else { return }
        pc.add(LKRTCIceCandidate(sdp: candidate, sdpMLineIndex: sdpMLineIndex, sdpMid: sdpMid)) { error in
            if let error {
                AppLog.audio.debug("ICE candidate error: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    func setTalking(_ enabled: Bool) {
        guard role == .parent, talking != enabled, let transceiver = audioTransceiver else { return }
        talking = enabled
        if enabled {
            if micTrack == nil { micTrack = media?.makeMicTrack(talk: true) }
            transceiver.sender.track = micTrack
            transceiver.setDirection(.sendRecv, error: nil)
        } else {
            transceiver.sender.track = nil
            transceiver.setDirection(.recvOnly, error: nil)
        }
        listener?.onNegotiationNeeded()
    }

    func setSendVideo(_ enabled: Bool) {
        guard role == .nursery, sendsVideo != enabled, let transceiver = videoTransceiver else { return }
        sendsVideo = enabled
        if enabled {
            if cameraTrack == nil { cameraTrack = media?.camera.makeTrack() }
            media?.camera.acquire()
            transceiver.sender.track = cameraTrack
        } else {
            transceiver.sender.track = nil
            media?.camera.release()
        }
    }

    func setPlaybackMuted(_ muted: Bool) {
        playbackMuted = muted
        remoteAudio?.source.volume = muted ? 0 : Double(playbackGain)
    }

    func setPlaybackGain(_ gain: Float) {
        playbackGain = max(0, min(gain, 1))
        if !playbackMuted {
            remoteAudio?.source.volume = Double(playbackGain)
        }
    }

    func close() {
        guard !closed else { return }
        closed = true
        if sendsVideo {
            sendsVideo = false
            media?.camera.release()
        }
        audioTransceiver?.sender.track = nil
        videoTransceiver?.sender.track = nil
        remoteAudio = nil
        remoteVideo = nil
        micTrack = nil
        cameraTrack = nil
        pc?.close()
        pc = nil
    }

    private func configureNurseryTransceivers() {
        guard let pc else { return }
        for transceiver in pc.transceivers {
            if transceiver.mediaType == .audio, audioTransceiver == nil {
                audioTransceiver = transceiver
                if micTrack == nil { micTrack = media?.makeMicTrack(talk: false) }
                transceiver.sender.track = micTrack
                transceiver.setDirection(.sendRecv, error: nil)
            } else if transceiver.mediaType == .video, videoTransceiver == nil {
                videoTransceiver = transceiver
                transceiver.setDirection(.sendOnly, error: nil)
            }
        }
        attachRemoteTracks()
    }

    private func attachRemoteTracks() {
        guard let pc else { return }
        for transceiver in pc.transceivers {
            let track = transceiver.receiver.track
            if let audio = track as? LKRTCAudioTrack, remoteAudio !== audio {
                remoteAudio = audio
                audio.source.volume = playbackMuted ? 0 : Double(playbackGain)
            }
            if let video = track as? LKRTCVideoTrack, remoteVideo !== video {
                remoteVideo = video
                listener?.onRemoteVideo(active: true)
            }
        }
    }
}

extension RtcPeer: LKRTCPeerConnectionDelegate {
    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange stateChanged: LKRTCSignalingState) {}

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didAdd stream: LKRTCMediaStream) {}

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didRemove stream: LKRTCMediaStream) {}

    nonisolated func peerConnectionShouldNegotiate(_ peerConnection: LKRTCPeerConnection) {
        Task { @MainActor [weak self] in
            guard let self, !self.closed else { return }
            self.listener?.onNegotiationNeeded()
        }
    }

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCIceConnectionState) {}

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCPeerConnectionState) {
        Task { @MainActor [weak self] in
            guard let self, !self.closed else { return }
            self.listener?.onConnectionState(newState)
        }
    }

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didChange newState: LKRTCIceGatheringState) {}

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didGenerate candidate: LKRTCIceCandidate) {
        let mid = candidate.sdpMid
        let index = candidate.sdpMLineIndex
        let sdp = candidate.sdp
        Task { @MainActor [weak self] in
            guard let self, !self.closed else { return }
            self.listener?.onIceCandidate(sdpMid: mid, sdpMLineIndex: index, candidate: sdp)
        }
    }

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didRemove candidates: [LKRTCIceCandidate]) {}

    nonisolated func peerConnection(_ peerConnection: LKRTCPeerConnection, didOpen dataChannel: LKRTCDataChannel) {}
}
