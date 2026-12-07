package app.plainoss.babymonitor.media

import android.os.SystemClock
import android.util.Log
import app.plainoss.babymonitor.noise.HowlDetector
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.platform.PeerState
import app.plainoss.babymonitor.platform.PeerStats
import app.plainoss.babymonitor.platform.SdpCallback
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.RtpTransceiver.RtpTransceiverDirection
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * One call. The parent offers an audio transceiver (receive; send only while talking, so its microphone stays
 * closed otherwise) and a receive-only video transceiver. The nursery answers, always sends its microphone and
 * puts the camera track on the pre-negotiated video sender only while the parent watches (no renegotiation).
 *
 * Public methods may be called from any thread; the work runs on [AndroidMedia.rtc].
 */
internal class RtcPeer(
    private val media: AndroidMedia,
    private val engine: AndroidMedia.Engine,
    config: PeerConfig,
    private val listener: PeerListener,
) : Peer {
    val role: PeerRole = config.role
    private val rtc = media.rtc
    @Volatile private var closed = false

    private var audioTx: RtpTransceiver? = null
    private var videoTx: RtpTransceiver? = null
    private var remoteAudio: AudioTrack? = null
    private var remoteVideo: VideoTrack? = null
    private var remoteVideoHandle: RemoteVideoHandle? = null
    private var playbackMuted = false
    private var playbackGain = 1.0
    private var receivedAudio: ReceivedAudio? = null

    private var usesMicTrack = false
    private var sendingVideo = false
    private var cameraOn = false
    private var talkSource: AudioSource? = null
    private var talkTrack: AudioTrack? = null

    @Volatile private var lastFrameAt = 0L
    @Volatile private var frameWidth = 0
    @Volatile private var frameHeight = 0
    private var videoActive = false
    private var watchdog: ScheduledFuture<*>? = null
    private val frameSink = VideoSink { frame ->
        lastFrameAt = SystemClock.elapsedRealtime()
        frameWidth = frame.rotatedWidth
        frameHeight = frame.rotatedHeight
    }

    private val pc: PeerConnection

    init {
        val rtcConfig = PeerConnection.RTCConfiguration(
            config.iceServers.map { s ->
                PeerConnection.IceServer.builder(s.urls)
                    .setUsername(s.username ?: "")
                    .setPassword(s.credential ?: "")
                    .createIceServer()
            },
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            // Keep gathering, so a Wi‑Fi ↔ mobile switch finds new paths without a new call.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            keyType = PeerConnection.KeyType.ECDSA
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
        }
        pc = engine.factory.createPeerConnection(rtcConfig, Observer()) ?: error("can't create a peer connection")

        if (role == PeerRole.PARENT) {
            val audio = pc.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiverDirection.RECV_ONLY, listOf(STREAM_ID)),
            )
            audioTx = audio
            remoteAudio = (audio.receiver.track() as? AudioTrack)
            val video = pc.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiverDirection.RECV_ONLY, listOf(STREAM_ID)),
            )
            videoTx = video
            (video.receiver.track() as? VideoTrack)?.let { track ->
                remoteVideo = track
                track.addSink(frameSink)
                remoteVideoHandle = RemoteVideoHandle(media.eglBase.eglBaseContext, track)
            }
            watchdog = rtc.scheduleWithFixedDelay(::checkVideo, 500, 500, TimeUnit.MILLISECONDS)
        }
    }

    override val videoHandle: Any? get() = remoteVideoHandle

    // ---------- SDP ----------

    override fun createOffer(callback: SdpCallback) = onRtc(callback) {
        pc.createOffer(observer(callback, onCreated = { desc -> setLocal(desc, callback) }), MediaConstraints())
    }

    override fun answer(remoteOfferSdp: String, callback: SdpCallback) = onRtc(callback) {
        // WebRTC will capture the microphone for this call: let the detector's own recorder go first.
        media.nurseryMic.handOverToCall()
        pc.setRemoteDescription(
            observer(callback, onSet = {
                onRtc(callback) {
                    configureNurserySenders()
                    pc.createAnswer(observer(callback, onCreated = { desc -> setLocal(desc, callback) }), MediaConstraints())
                }
            }),
            SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp),
        )
    }

    override fun acceptAnswer(sdp: String, callback: SdpCallback) = onRtc(callback) {
        pc.setRemoteDescription(
            observer(callback, onSet = { callback.onSuccess("") }),
            SessionDescription(SessionDescription.Type.ANSWER, sdp),
        )
    }

    private fun setLocal(desc: SessionDescription, callback: SdpCallback) = onRtc(callback) {
        pc.setLocalDescription(observer(callback, onSet = { callback.onSuccess(desc.description) }), desc)
    }

    /** Nursery: microphone on the audio sender, the camera (if watched) on the video sender. */
    private fun configureNurserySenders() {
        for (t in pc.transceivers) {
            when (t.mediaType) {
                MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO -> if (audioTx == null) {
                    audioTx = t
                    t.direction = RtpTransceiverDirection.SEND_RECV // receives the parent's talk-back
                    t.sender.setTrack(media.acquireMicTrack(engine), false)
                    t.sender.setStreams(listOf(STREAM_ID))
                    usesMicTrack = true
                    remoteAudio = t.receiver.track() as? AudioTrack
                    applyVolume()
                }
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO -> if (videoTx == null) {
                    videoTx = t
                    t.direction = RtpTransceiverDirection.SEND_ONLY
                    t.sender.setStreams(listOf(STREAM_ID))
                    applyVideo()
                }
                else -> Unit
            }
        }
    }

    override fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) = onRtc {
        if (!pc.addIceCandidate(IceCandidate(sdpMid ?: "", sdpMLineIndex, candidate))) Log.w(TAG, "ICE candidate rejected")
    }

    // ---------- media controls ----------

    override fun setVideoSending(on: Boolean) = onRtc {
        sendingVideo = on
        applyVideo()
    }

    private fun applyVideo() {
        val sender = videoTx?.sender ?: return
        if (sendingVideo && !cameraOn) {
            val track = engine.camera.acquire() ?: return
            cameraOn = true
            sender.setTrack(track, false)
            // 640×480 at 15 fps needs ~500 kbps; cap it so a weak uplink stays smooth.
            val params = sender.parameters
            params.encodings.forEach {
                it.maxBitrateBps = MAX_VIDEO_BPS
                it.maxFramerate = CameraSource.FPS
            }
            sender.parameters = params
        } else if (!sendingVideo && cameraOn) {
            sender.setTrack(null, false)
            cameraOn = false
            engine.camera.release()
        }
    }

    override fun setTalking(on: Boolean) = onRtc {
        val tx = audioTx ?: return@onRtc
        if (role != PeerRole.PARENT) return@onRtc
        if (on && talkTrack == null) {
            val source = engine.factory.createAudioSource(MediaConstraints())
            talkSource = source
            val track = engine.factory.createAudioTrack("bm-talk", source)
            talkTrack = track
            tx.sender.setTrack(track, false)
            tx.direction = RtpTransceiverDirection.SEND_RECV // → onRenegotiationNeeded → new offer
        } else if (!on && talkTrack != null) {
            tx.sender.setTrack(null, false)
            tx.direction = RtpTransceiverDirection.RECV_ONLY // closes the microphone after renegotiation
            disposeTalk()
        }
    }

    private fun disposeTalk() {
        talkTrack?.dispose(); talkTrack = null
        talkSource?.dispose(); talkSource = null
    }

    override fun setPlaybackMuted(muted: Boolean) = onRtc {
        playbackMuted = muted
        // Volume, not enabled: the stream keeps decoding so the level meter still works.
        applyVolume()
    }

    override fun setPlaybackGain(gain: Float) = onRtc {
        playbackGain = gain.toDouble()
        applyVolume()
    }

    override fun setReceivedAudioSink(sink: ((ShortArray, Int) -> Unit)?) = onRtc {
        receivedAudio?.let { remoteAudio?.removeSink(it) }
        receivedAudio = sink?.let(::ReceivedAudio)?.also { remoteAudio?.addSink(it) }
    }

    /** AudioTrack.setVolume is a gain (0–10) applied to the received audio before it plays. */
    private fun applyVolume() {
        remoteAudio?.setVolume(if (playbackMuted) 0.0 else playbackGain)
    }

    override fun stats(callback: (PeerStats) -> Unit) {
        if (closed) return callback(PeerStats())
        rtc.execute {
            if (closed) return@execute callback(PeerStats())
            pc.getStats { report ->
                val parsed = StatsParser.parse(report.statsMap.values.map { StatEntry(it.id, it.type, it.members) })
                callback(
                    if (parsed.videoWidth == 0 && videoActive) parsed.copy(videoWidth = frameWidth, videoHeight = frameHeight)
                    else parsed,
                )
            }
        }
    }

    private fun checkVideo() {
        if (closed) return
        val active = lastFrameAt > 0 && SystemClock.elapsedRealtime() - lastFrameAt < VIDEO_STALE_MS
        if (active != videoActive) {
            videoActive = active
            listener.onRemoteVideo(active)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        rtc.execute {
            watchdog?.cancel(false)
            receivedAudio?.let { remoteAudio?.removeSink(it) }
            remoteVideoHandle?.dispose()
            remoteVideo?.removeSink(frameSink)
            pc.close()
            pc.dispose() // disposes transceivers and the remote tracks, not our local ones
            if (cameraOn) {
                cameraOn = false
                engine.camera.release()
            }
            if (usesMicTrack) media.releaseMicTrack()
            disposeTalk()
            media.onPeerClosed(this)
        }
    }

    // ---------- helpers ----------

    private fun onRtc(callback: SdpCallback? = null, block: () -> Unit) {
        rtc.execute {
            if (closed) {
                callback?.onError("closed")
                return@execute
            }
            try {
                block()
            } catch (e: Exception) {
                Log.e(TAG, "WebRTC operation failed", e)
                callback?.onError(e.message ?: e.toString())
            }
        }
    }

    private fun observer(
        callback: SdpCallback,
        onCreated: (SessionDescription) -> Unit = {},
        onSet: () -> Unit = {},
    ) = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) = onCreated(desc)
        override fun onSetSuccess() = onSet()
        override fun onCreateFailure(error: String?) = callback.onError(error ?: "create failed")
        override fun onSetFailure(error: String?) = callback.onError(error ?: "set failed")
    }

    private inner class Observer : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            if (!closed) listener.onIceCandidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            if (closed) return
            listener.onState(
                when (newState) {
                    PeerConnection.PeerConnectionState.NEW -> PeerState.NEW
                    PeerConnection.PeerConnectionState.CONNECTING -> PeerState.CONNECTING
                    PeerConnection.PeerConnectionState.CONNECTED -> PeerState.CONNECTED
                    PeerConnection.PeerConnectionState.DISCONNECTED -> PeerState.DISCONNECTED
                    PeerConnection.PeerConnectionState.FAILED -> PeerState.FAILED
                    PeerConnection.PeerConnectionState.CLOSED -> PeerState.CLOSED
                },
            )
        }

        override fun onRenegotiationNeeded() {
            // Only the parent offers; the nursery's answer-side changes never need a new offer.
            if (!closed && role == PeerRole.PARENT) listener.onNegotiationNeeded()
        }

        override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent) {
            Log.i(TAG, "path: ${event.local?.adapterType} ${event.local?.sdp?.substringAfter(" typ ")?.substringBefore(' ')}")
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
    }

    private companion object {
        const val TAG = "RtcPeer"
        const val STREAM_ID = "bm"
        const val MAX_VIDEO_BPS = 600_000
        const val VIDEO_STALE_MS = 1_500L
    }
}

/** The received audio (decoded, before the playback volume) as 16 kHz mono PCM, on WebRTC's audio thread. */
private class ReceivedAudio(private val sink: (ShortArray, Int) -> Unit) : AudioTrackSink {
    private var bytes = ByteArray(0)
    private var mono = ShortArray(0)
    private var resampler: Resampler? = null

    override fun onData(data: ByteBuffer, bitsPerSample: Int, sampleRate: Int, channels: Int, frames: Int, captureMs: Long) {
        if (bitsPerSample != 16 || channels < 1 || frames <= 0) return
        val length = frames * channels * 2
        if (data.remaining() < length) return
        if (bytes.size < length) bytes = ByteArray(length)
        data.duplicate().get(bytes, 0, length)
        if (mono.size < frames) mono = ShortArray(frames)
        downmixPcm16(bytes, length, channels, mono)
        val r = resampler?.takeIf { it.inRate == sampleRate } ?: Resampler(sampleRate, HowlDetector.SAMPLE_RATE).also { resampler = it }
        r.process(mono, frames, sink)
    }
}
