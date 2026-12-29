package app.plainoss.babymonitor.platform

import app.plainoss.babymonitor.noise.SoundClassifier
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.protocol.IceServer
import kotlinx.coroutines.flow.StateFlow

/**
 * Everything the shared engines need from the phone. Android implements it in Kotlin (androidApp);
 * iOS implements it in Kotlin/Native and Swift (iosApp). Keep it small: logic belongs in shared code.
 */
interface Platform {
    val media: MediaPlatform
    val sound: SoundPlatform
    val device: DevicePlatform
    val storage: KeyValueStore
    val secure: KeyValueStore
    val keys: DeviceKeyStore
    val session: SessionHost
    val notifier: Notifier
    val permissions: Permissions
    /** The nursery phone's cry detection model. */
    val classifier: SoundClassifier
}

// ---------- Media (WebRTC) ----------

enum class PeerRole { NURSERY, PARENT }

enum class PeerState { NEW, CONNECTING, CONNECTED, DISCONNECTED, FAILED, CLOSED }

data class PeerConfig(val role: PeerRole, val iceServers: List<IceServer>)

interface PeerListener {
    fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
    fun onState(state: PeerState)
    /** The remote side started or stopped sending video. */
    fun onRemoteVideo(active: Boolean)
    /** The local tracks changed in a way that needs a new offer (parent talk-back). */
    fun onNegotiationNeeded()
}

data class PeerStats(
    val roundTripMs: Int? = null,
    /** 0–1 audio level of what we receive. */
    val inboundAudioLevel: Float? = null,
    /** True when the connection goes through a TURN relay. */
    val relayed: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
)

/**
 * One WebRTC peer connection.
 *
 * The parent always offers: audio (receive, plus send while talking) and video (receive). The nursery answers,
 * sends its microphone, and attaches its camera to the pre-negotiated video transceiver only while someone watches.
 */
interface Peer {
    /** Creates and applies a local offer; returns its SDP. Parent only. */
    fun createOffer(callback: SdpCallback)
    /** Applies the remote offer, creates and applies an answer; returns its SDP. Nursery only. */
    fun answer(remoteOfferSdp: String, callback: SdpCallback)
    /** Applies the remote answer; the callback gets an empty string on success. */
    fun acceptAnswer(sdp: String, callback: SdpCallback)
    fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
    /** Nursery: camera on or off (no renegotiation). */
    fun setVideoSending(on: Boolean)
    /** Parent: microphone for talk-back. May trigger [PeerListener.onNegotiationNeeded]. */
    fun setTalking(on: Boolean)
    /** Parent: hear the nursery or keep the stream silent ("alerts only" while a call stays up). */
    fun setPlaybackMuted(muted: Boolean)
    /**
     * How loud the received sound plays: 1 = as it arrives, up to [MAX_PLAYBACK_GAIN]. The parent's listening volume;
     * the nursery uses it to make talk-back clearly audible in the room.
     */
    fun setPlaybackGain(gain: Float)
    /**
     * Parent: hands what the nursery sends to [sink] as it arrives, 16 kHz mono 16-bit PCM, before the playback gain
     * and also while muted (the howl detector listens to it). Called on an audio thread; null stops it.
     */
    fun setReceivedAudioSink(sink: ((ShortArray, Int) -> Unit)?)
    fun stats(callback: (PeerStats) -> Unit)
    /** Platform video handle for the UI (Android: VideoTrack + EglBase, iOS: the remote RTCVideoTrack). Null without video. */
    val videoHandle: Any?
    fun close()
}

/** Async result for SDP operations (callbacks, because Swift can't implement Kotlin suspend functions). */
interface SdpCallback {
    fun onSuccess(sdp: String)
    fun onError(message: String)
}

interface MediaPlatform {
    fun createPeer(config: PeerConfig, listener: PeerListener): Peer

    /**
     * Nursery microphone for cry detection and the level meter: 16 kHz mono 16-bit PCM, delivered continuously whether or not a
     * call is running (the platform switches between its own recorder and the WebRTC capture as needed).
     * Returns false when the microphone can't be opened.
     */
    fun startNurseryMic(onPcm: (ShortArray, Int) -> Unit): Boolean
    fun stopNurseryMic()

    /** Nursery: show the camera preview locally (placement check) — handle for the UI or null. */
    fun localPreviewHandle(): Any?

    /** What the nursery phone can film with. */
    val cameras: CameraInfo

    /** Nursery: film with the front or the back camera (the running camera switches at once). */
    fun setCameraFacing(front: Boolean)

    /** Nursery: the flashlight on or off, whether or not the camera runs. */
    fun setTorch(on: Boolean)
}

/** Loudest playback boost (about +12 dB): WebRTC limits the result, so speech stays clean. */
const val MAX_PLAYBACK_GAIN = 4f

/** The quietest listening volume the parent can pick (about −6 dB); the howl guard may play quieter still. */
const val MIN_LISTEN_VOLUME = 0.5f

/**
 * The nursery plays the parent's voice this much louder than it arrives. Kept moderate: the parent's voice already
 * goes through gain control, and a distorting speaker defeats the nursery's echo canceller.
 */
const val TALK_BACK_GAIN = 1.5f

/** While the parent talks, the nursery's sound plays this quietly on the parent phone: no echo of their own voice. */
const val TALKING_DUCK_GAIN = 0.15f

data class CameraInfo(val hasBack: Boolean, val hasFront: Boolean, val hasTorch: Boolean) {
    val canFlip: Boolean get() = hasBack && hasFront
}

// ---------- Sound ----------

interface SoundPlatform {
    /**
     * Loud alarm on the parent phone, through the alarm stream where the OS has one, and vibration ([ALARM_VIBRATION],
     * over and over, as an alarm, so it buzzes in silent mode too): both go on until [stopAlarm].
     */
    fun startAlarm(kind: AlarmKind)
    fun stopAlarm()
    /** Short haptic + tone (alerts in "gentle" mode, test sounds), as a notification: it follows the ringer mode. */
    fun chime(kind: AlarmKind)
}

/**
 * One cycle of the alarm's vibration, Android-style ([off, on, off, on, …] in ms): three long pulses and a pause.
 * It repeats for as long as the alarm sounds.
 */
val ALARM_VIBRATION: LongArray = longArrayOf(0, 600, 300, 600, 300, 600, 1_400)

enum class AlarmKind {
    /** The baby is crying. */
    CRY,
    CONNECTION_LOST,
    /** The nursery phone needs attention (low battery, can't detect crying): a notice and a chime, never the loop. */
    WARNING,
    TEST,
    /** The baby phone this one waited for started listening: a short, friendly chime. */
    CONNECTED,
}

// ---------- Device ----------

data class Battery(val percent: Int, val charging: Boolean)

interface DevicePlatform {
    val battery: StateFlow<Battery>
    /** True when some network is available; used to nudge reconnects. */
    val online: StateFlow<Boolean>
    /**
     * Moves on whenever the default network changes (another Wi-Fi, Wi-Fi to mobile data, lost, back), even if some
     * network stays available throughout: a socket on the old one may be dead without anyone saying so.
     */
    val networkChanges: StateFlow<Long>
    val deviceName: String
    /** Keeps the screen on while the session screen is visible (nursery video on iOS, parent monitor). */
    fun keepScreenOn(on: Boolean)
    /** Screen brightness for this app: 0–1 (0 = the minimum, the nursery night screen) or null for the system's. */
    fun setScreenBrightness(level: Float?)
    /** One vibration ([off, on, off, …] ms) for an alert (the gentle style's), as an alarm: also in silent mode. */
    fun vibrate(pattern: LongArray)
    /** Wall-clock time: for what is shown or stored (when a cry started, the night log) and signed for the server. */
    fun nowMs(): Long
    /**
     * A clock that only moves forward, at a steady pace, whatever the user or the network does to the wall clock: for
     * every interval (heartbeats, "last heard", how long the link has been down). Its zero means nothing.
     */
    fun elapsedMs(): Long = MONOTONIC_START.elapsedNow().inWholeMilliseconds
}

private val MONOTONIC_START = kotlin.time.TimeSource.Monotonic.markNow()

// ---------- Storage and keys ----------

interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

interface DeviceKeyStore {
    /** The install's signing key, created on first use (Android Keystore / iOS Keychain). */
    fun getOrCreate(): DeviceKey
    fun delete()
}

// ---------- Background session ----------

/**
 * Keeps a monitoring session alive with the screen off: an Android foreground service (microphone / camera /
 * media playback types) or the iOS audio background mode. Must be started while the app is in the foreground.
 */
interface SessionHost {
    fun startNursery(babyName: String)
    fun updateNursery(cameraOn: Boolean)
    fun startParent(babyName: String)
    fun stop()
}

interface Notifier {
    /** High-priority alert notification ("Mila is crying"), also shown on the lock screen. */
    fun showAlert(title: String, body: String, kind: AlarmKind)
    fun clearAlert()
    /** Baby phone: a parent phone asks to listen; tapping opens the app, where the user allows or denies it. */
    fun showPairingRequest(title: String, body: String)
    fun clearPairingRequest()
}

// ---------- Permissions ----------

enum class Permission { MICROPHONE, CAMERA, NOTIFICATIONS }

interface Permissions {
    fun has(permission: Permission): Boolean
    /** Shows the system prompt (or returns the current answer when the OS won't ask again). */
    fun request(permission: Permission, callback: (Boolean) -> Unit)
    /** Whether the OS will show the permission prompt again after a denial (false when permanently denied). */
    fun canAskAgain(permission: Permission): Boolean
    /** Opens this app's page in the system settings. */
    fun openAppSettings()
    /** Android: whether the OS may stop the app in the background to save battery (null on iOS). */
    fun batteryOptimized(): Boolean?
    /** Android: asks to be exempt from battery optimisation. */
    fun requestBatteryExemption()
    /** Android 14+: whether lock-screen full-screen alarm alerts are allowed (null when not applicable). */
    fun fullScreenAlertsAllowed(): Boolean?
    /** Android 14+: opens the OS toggle for full-screen alarm notifications. */
    fun requestFullScreenAlerts()
}
