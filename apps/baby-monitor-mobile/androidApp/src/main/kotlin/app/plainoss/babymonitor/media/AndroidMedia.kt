package app.plainoss.babymonitor.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import app.plainoss.babymonitor.platform.CameraInfo
import app.plainoss.babymonitor.platform.MediaPlatform
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnectionFactory
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import kotlin.math.PI
import kotlin.math.sin

/**
 * WebRTC for both roles. One [PeerConnectionFactory] at a time, configured for the phone's role: the nursery
 * captures the room as it is (no hardware echo cancelling or noise suppression, a recognition/unprocessed source)
 * and plays talk-back on the loudspeaker; the parent uses the voice-call path (hardware AEC for talk-back,
 * earpiece or loudspeaker routing).
 *
 * Everything WebRTC is touched from one thread ([rtc]), so peers, the shared camera and the shared microphone
 * track need no further locking.
 */
class AndroidMedia(private val context: Context) : MediaPlatform {
    internal val rtc: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "bm-rtc") }
    internal val eglBase: EglBase by lazy { EglBase.create() }
    val nurseryMic = NurseryMic(context)
    private val nurseryCamera = NurseryCamera(context)

    internal class Engine(
        val role: PeerRole,
        val factory: PeerConnectionFactory,
        val adm: JavaAudioDeviceModule,
        val camera: CameraSource,
    )

    private var engine: Engine? = null
    private val peers = mutableSetOf<RtcPeer>()
    private var micSource: AudioSource? = null
    private var micTrack: AudioTrack? = null
    private var micRefs = 0
    private val previewSinks = mutableMapOf<VideoSink, VideoTrack>()
    private val routing = AudioRouting(context)
    @Volatile private var loudspeaker = true

    /** Tests: replaces what WebRTC captures with a sine of this frequency (0 = off). */
    @Volatile var testToneHz: Double = 0.0
    private var testTonePhase = 0.0

    override fun createPeer(config: PeerConfig, listener: PeerListener): Peer =
        rtc.submit<RtcPeer> {
            val e = engineFor(config.role)
            if (config.role == PeerRole.PARENT && peers.none { it.role == PeerRole.PARENT }) routing.start(loudspeaker)
            RtcPeer(this, e, config, listener).also { peers += it }
        }.get()

    internal fun onPeerClosed(peer: RtcPeer) {
        peers -= peer
        if (peer.role == PeerRole.NURSERY && peers.none { it.role == PeerRole.NURSERY }) nurseryMic.callsEnded()
        if (peer.role == PeerRole.PARENT && peers.none { it.role == PeerRole.PARENT }) routing.stop()
    }

    override fun startNurseryMic(onPcm: (ShortArray, Int) -> Unit): Boolean = nurseryMic.start(onPcm)

    override fun stopNurseryMic() = nurseryMic.stop()

    override fun localPreviewHandle(): Any = LocalPreviewHandle(
        eglBase.eglBaseContext,
        onAttach = { sink ->
            rtc.execute {
                val track = engineFor(PeerRole.NURSERY).camera.acquire() ?: return@execute
                track.addSink(sink)
                previewSinks[sink] = track
            }
        },
        onDetach = { sink ->
            rtc.execute {
                val track = previewSinks.remove(sink) ?: return@execute
                track.removeSink(sink)
                engine?.camera?.release()
            }
        },
    )

    override val cameras: CameraInfo get() = nurseryCamera.info

    override fun setCameraFacing(front: Boolean) {
        rtc.execute { nurseryCamera.setFront(front) }
    }

    override fun setTorch(on: Boolean) {
        rtc.execute { nurseryCamera.setTorch(on) }
    }

    override fun setLoudspeaker(on: Boolean) {
        loudspeaker = on
        rtc.execute { if (peers.any { it.role == PeerRole.PARENT }) routing.route(on) }
    }

    // ---------- shared nursery microphone track (rtc thread) ----------

    internal fun acquireMicTrack(e: Engine): AudioTrack {
        micRefs++
        micTrack?.let { return it }
        // The room as it is: no gain riding or noise suppression (they would hide a baby's soft sounds). Software
        // echo cancelling stays on so the parent doesn't hear their own talk-back echoed from the nursery speaker.
        val constraints = MediaConstraints().apply {
            mandatory += MediaConstraints.KeyValuePair("googEchoCancellation", "true")
            mandatory += MediaConstraints.KeyValuePair("googAutoGainControl", "false")
            mandatory += MediaConstraints.KeyValuePair("googNoiseSuppression", "false")
            mandatory += MediaConstraints.KeyValuePair("googHighpassFilter", "true")
        }
        val source = e.factory.createAudioSource(constraints)
        micSource = source
        return e.factory.createAudioTrack("bm-mic", source).also { track ->
            micTrack = track
            // Same processing as iOS: WebRTC's full software echo canceller (not the weaker mobile mode), so the
            // parent's talk-back played in the nursery isn't sent back to them. No noise suppression or gain riding.
            val result = track.setAudioProcessingOptions(NURSERY_PROCESSING)
            if (!result.isSuccess) Log.w(TAG, "nursery audio processing: ${result.message}")
        }
    }

    internal fun releaseMicTrack() {
        if (micRefs == 0 || --micRefs > 0) return
        micTrack?.dispose(); micTrack = null
        micSource?.dispose(); micSource = null
    }

    // ---------- factory (rtc thread) ----------

    private fun engineFor(role: PeerRole): Engine {
        engine?.let { current ->
            // Re-pairing in the other role: rebuild once nothing uses the old factory.
            if (current.role == role || peers.isNotEmpty() || previewSinks.isNotEmpty()) return current
            current.camera.release()
            current.factory.dispose()
            current.adm.release()
            engine = null
        }
        initialize(context)
        val nursery = role == PeerRole.NURSERY
        val attrs = AudioAttributes.Builder()
            .setUsage(if (nursery) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val adm = JavaAudioDeviceModule.builder(context)
            .setAudioAttributes(attrs)
            .setUseHardwareAcousticEchoCanceler(!nursery && JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(!nursery && JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioBufferCallback { buffer, format, channels, rate, bytes, ts ->
                if (testToneHz > 0) fillTestTone(buffer, channels, rate, bytes)
                ts
            }
            .apply {
                if (nursery) {
                    setAudioSource(nurseryMic.audioSource)
                    setSamplesReadyCallback { s -> nurseryMic.onWebRtcSamples(s.audioFormat, s.channelCount, s.sampleRate, s.data) }
                    setAudioRecordStateCallback(object : JavaAudioDeviceModule.AudioRecordStateCallback {
                        override fun onWebRtcAudioRecordStart() = nurseryMic.onWebRtcRecordingStarted()
                        override fun onWebRtcAudioRecordStop() = nurseryMic.onWebRtcRecordingStopped()
                    })
                }
                setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                    override fun onWebRtcAudioRecordInitError(message: String) = recordError(message)
                    override fun onWebRtcAudioRecordStartError(code: JavaAudioDeviceModule.AudioRecordStartErrorCode, message: String) = recordError(message)
                    override fun onWebRtcAudioRecordError(message: String) = recordError(message)
                })
            }
            .createAudioDeviceModule()
        val egl = eglBase.eglBaseContext
        val factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl))
            .createPeerConnectionFactory()
        return Engine(role, factory, adm, CameraSource(context, factory, egl, nurseryCamera)).also { engine = it }
    }

    private fun recordError(message: String) {
        Log.w(TAG, "WebRTC recording error: $message")
        nurseryMic.onWebRtcRecordingStopped()
    }

    private fun fillTestTone(buffer: ByteBuffer, channels: Int, rate: Int, bytes: Int) {
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = bytes / 2 / channels
        val step = 2 * PI * testToneHz / rate
        for (f in 0 until frames) {
            val v = (sin(testTonePhase) * 0.5 * Short.MAX_VALUE).toInt().toShort()
            testTonePhase += step
            for (c in 0 until channels) b.putShort((f * channels + c) * 2, v)
        }
        testTonePhase %= 2 * PI
    }

    private companion object {
        const val TAG = "AndroidMedia"
        val NURSERY_PROCESSING = org.webrtc.audio.AudioProcessingOptions(
            org.webrtc.audio.AudioProcessingComponentOptions(true, org.webrtc.audio.AudioProcessingMode.SOFTWARE),
            org.webrtc.audio.AudioProcessingComponentOptions(false),
            org.webrtc.audio.AudioProcessingComponentOptions(false),
            org.webrtc.audio.AudioProcessingComponentOptions(true, org.webrtc.audio.AudioProcessingMode.SOFTWARE),
        )
        @Volatile var initialized = false

        fun initialize(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
            )
            initialized = true
        }
    }
}

/** Parent-side speaker routing while a call runs: loudspeaker, or the earpiece / a connected headset. */
private class AudioRouting(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var active = false

    fun start(loudspeaker: Boolean) {
        active = true
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        route(loudspeaker)
    }

    fun route(loudspeaker: Boolean) {
        if (!active) return
        if (Build.VERSION.SDK_INT >= 31) {
            val devices = am.availableCommunicationDevices
            val headset = devices.firstOrNull { it.type in HEADSETS }
            val target = when {
                headset != null -> headset
                loudspeaker -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                else -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            }
            if (target != null) am.setCommunicationDevice(target) else am.clearCommunicationDevice()
        } else {
            val headset = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADSETS }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = loudspeaker && !headset
        }
    }

    fun stop() {
        if (!active) return
        active = false
        if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
        else @Suppress("DEPRECATION") run { am.isSpeakerphoneOn = false }
        am.mode = AudioManager.MODE_NORMAL
    }

    private companion object {
        val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET, 26, /* TYPE_BLE_HEADSET */
        )
    }
}
