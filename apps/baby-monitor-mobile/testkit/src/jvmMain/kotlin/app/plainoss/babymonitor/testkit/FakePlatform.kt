package app.plainoss.babymonitor.testkit

import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.randomId
import app.plainoss.babymonitor.noise.AlertDetector
import app.plainoss.babymonitor.noise.ClassifierScores
import app.plainoss.babymonitor.noise.SoundCategories
import app.plainoss.babymonitor.noise.SoundClassifier
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.Battery
import app.plainoss.babymonitor.platform.DeviceKeyStore
import app.plainoss.babymonitor.platform.CameraInfo
import app.plainoss.babymonitor.platform.DevicePlatform
import app.plainoss.babymonitor.platform.KeyValueStore
import app.plainoss.babymonitor.platform.MediaPlatform
import app.plainoss.babymonitor.platform.Notifier
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.platform.PeerState
import app.plainoss.babymonitor.platform.PeerStats
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.Permissions
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.platform.SdpCallback
import app.plainoss.babymonitor.platform.SessionHost
import app.plainoss.babymonitor.platform.SoundPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

class MemoryStore : KeyValueStore {
    val map = mutableMapOf<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

/** A real P-256 key with P1363 signatures, like the phones'. */
class SoftwareKey : DeviceKey {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    override val publicKey: String = (pair.public as ECPublicKey).w.let { w ->
        fun fixed(b: java.math.BigInteger) = b.toByteArray().dropWhile { it == 0.toByte() }.toByteArray().let { ByteArray(32 - it.size) + it }
        (byteArrayOf(4) + fixed(w.affineX) + fixed(w.affineY)).b64u()
    }
    override fun sign(message: String): String {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private); update(message.encodeToByteArray()); sign()
        }
        return app.plainoss.babymonitor.pairing.derToP1363(der).b64u()
    }
}

/**
 * Fake WebRTC: peers made in the same [MediaHub] connect to each other when an offer is answered and the answer
 * applied. SDPs carry a per-peer DTLS fingerprint, as real ones do.
 */
class MediaHub {
    val peers = mutableListOf<FakePeer>()
    /** False: calls get through signalling but the media never connects (a firewall, say). */
    var connects = true
    /**
     * True: peers call their listeners (ICE candidates, state, remote video) from a thread of their own, as WebRTC
     * does, each call finished before the peer goes on.
     */
    var callbacksOnOwnThread = false

    fun byOfferId(id: String) = peers.firstOrNull { it.localId == id }
}

class FakePeer(val hub: MediaHub, val role: PeerRole, val listener: PeerListener) : Peer {
    val localId = randomId(6)
    var remoteId: String? = null
    var videoOn = false
    var talkOn = false
    var muted = false
    var closed = false
    var peerState = PeerState.NEW
    val iceAdded = mutableListOf<String>()
    var inboundLevel = 0.2f

    /** Calls the listener as WebRTC would: on its own thread when the hub says so. */
    private fun onOwnThread(block: () -> Unit) {
        if (!hub.callbacksOnOwnThread) return block()
        val t = Thread(block, "webrtc-signaling")
        t.start()
        t.join()
    }

    private fun sdp(kind: String) = "v=0\r\no=- $localId 2 IN IP4 127.0.0.1\r\ns=$kind\r\na=fingerprint:sha-256 ${localId.encodeToByteArray().joinToString(":") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }}\r\n"

    override fun createOffer(callback: SdpCallback) {
        callback.onSuccess(sdp("offer"))
        onOwnThread { listener.onIceCandidate("candidate:$localId 1 udp 1 127.0.0.1 9 typ host", "0", 0) }
    }

    override fun answer(remoteOfferSdp: String, callback: SdpCallback) {
        remoteId = Regex("o=- (\\S+)").find(remoteOfferSdp)?.groupValues?.get(1)
        callback.onSuccess(sdp("answer"))
        onOwnThread { listener.onIceCandidate("candidate:$localId 1 udp 1 127.0.0.1 9 typ host", "0", 0) }
    }

    override fun acceptAnswer(sdp: String, callback: SdpCallback) {
        remoteId = Regex("o=- (\\S+)").find(sdp)?.groupValues?.get(1)
        callback.onSuccess("")
        if (!hub.connects) return
        val other = remoteId?.let(hub::byOfferId)
        moveTo(PeerState.CONNECTED)
        other?.moveTo(PeerState.CONNECTED)
        if (other?.videoOn == true) onOwnThread { listener.onRemoteVideo(true) }
    }

    fun moveTo(s: PeerState) { peerState = s; onOwnThread { listener.onState(s) } }

    override fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) { iceAdded += candidate }

    override fun setVideoSending(on: Boolean) {
        videoOn = on
        hub.peers.firstOrNull { it.remoteId == localId && it.peerState == PeerState.CONNECTED }?.let { other ->
            other.onOwnThread { other.listener.onRemoteVideo(on) }
        }
    }

    override fun setTalking(on: Boolean) { talkOn = on }
    override fun setPlaybackMuted(muted: Boolean) { this.muted = muted }
    var gain = 1f
    override fun setPlaybackGain(gain: Float) { this.gain = gain }
    /** What the parent's engine listens to: tests play the received sound into it. */
    var receivedAudio: ((ShortArray, Int) -> Unit)? = null
    override fun setReceivedAudioSink(sink: ((ShortArray, Int) -> Unit)?) { receivedAudio = sink }
    override fun stats(callback: (PeerStats) -> Unit) = callback(PeerStats(roundTripMs = 42, inboundAudioLevel = inboundLevel))
    override val videoHandle: Any? get() = if (peerState == PeerState.CONNECTED) "video:$localId" else null
    override fun close() { closed = true; peerState = PeerState.CLOSED }
}

/**
 * With [scope], a running microphone delivers something every second, as a real one does (empty frames: tests play
 * real sound with [feed]); [micDelivers] false makes it go quiet, like a recorder that died and keeps retrying.
 */
class FakeMedia(val hub: MediaHub, private val scope: CoroutineScope? = null) : MediaPlatform {
    var micCallback: ((ShortArray, Int) -> Unit)? = null
    var micAvailable = true
    var micDelivers = true
    private var micJob: Job? = null
    val created = mutableListOf<FakePeer>()

    override fun createPeer(config: PeerConfig, listener: PeerListener): Peer =
        FakePeer(hub, config.role, listener).also { hub.peers += it; created += it }

    override fun startNurseryMic(onPcm: (ShortArray, Int) -> Unit): Boolean {
        if (!micAvailable) return false
        micCallback = onPcm
        micJob?.cancel()
        micJob = scope?.launch {
            while (true) {
                delay(1_000)
                if (micDelivers) micCallback?.invoke(ShortArray(0), 0)
            }
        }
        return true
    }

    override fun stopNurseryMic() {
        micCallback = null
        micJob?.cancel()
        micJob = null
    }
    override fun localPreviewHandle(): Any? = null
    override var cameras = CameraInfo(hasBack = true, hasFront = true, hasTorch = true)
    var frontCamera = false
    var torchOn = false
    override fun setCameraFacing(front: Boolean) { frontCamera = front }
    override fun setTorch(on: Boolean) { torchOn = on }

    fun feed(pcm: ShortArray) { micCallback?.invoke(pcm, pcm.size) }
}

class FakeSound : SoundPlatform {
    var alarm: AlarmKind? = null
    val chimes = mutableListOf<AlarmKind>()
    val alarms = mutableListOf<AlarmKind>()
    override fun startAlarm(kind: AlarmKind) { alarm = kind; alarms += kind }
    override fun stopAlarm() { alarm = null }
    override fun chime(kind: AlarmKind) { chimes += kind }
}

/** [nowMs] is the test clock moved by [wallOffsetMs] (the user or the network set the clock); [elapsedMs] never jumps. */
class FakeDevice(private val clock: () -> Long, name: String) : DevicePlatform {
    var wallOffsetMs = 0L
    override val battery = MutableStateFlow(Battery(80, true))
    override val online = MutableStateFlow(true)
    override val networkChanges = MutableStateFlow(0L)
    /** The phone moved to another network (Wi-Fi to mobile data), staying online. */
    fun changeNetwork() { networkChanges.value++ }
    override val deviceName = name
    var screenOn = false
    /** Null: the system brightness. */
    var brightness: Float? = null
    val vibrations = mutableListOf<LongArray>()
    override fun keepScreenOn(on: Boolean) { screenOn = on }
    override fun setScreenBrightness(level: Float?) { brightness = level }
    override fun vibrate(pattern: LongArray) { vibrations += pattern }
    override fun nowMs(): Long = clock() + wallOffsetMs
    override fun elapsedMs(): Long = clock()
}

class FakeSessionHost : SessionHost {
    var running: String? = null
    var cameraOn = false
    override fun startNursery(babyName: String) { running = "nursery" }
    override fun updateNursery(cameraOn: Boolean) { this.cameraOn = cameraOn }
    override fun startParent(babyName: String) { running = "parent" }
    override fun stop() { running = null }
}

class FakeNotifier : Notifier {
    val shown = mutableListOf<Pair<String, AlarmKind>>()
    var current: String? = null
    override fun showAlert(title: String, body: String, kind: AlarmKind) { shown += title to kind; current = title }
    override fun clearAlert() { current = null }
    /** The pairing request notification on screen (its title), if any. */
    var pairingRequest: String? = null
    override fun showPairingRequest(title: String, body: String) { pairingRequest = title }
    override fun clearPairingRequest() { pairingRequest = null }
}

class FakePermissions : Permissions {
    val granted = mutableSetOf(Permission.MICROPHONE, Permission.CAMERA, Permission.NOTIFICATIONS)
    var canRetry = true
    var batteryOpt: Boolean? = false
    override fun has(permission: Permission) = permission in granted
    override fun request(permission: Permission, callback: (Boolean) -> Unit) = callback(permission in granted)
    override fun canAskAgain(permission: Permission) = canRetry
    override fun openAppSettings() = Unit
    override fun batteryOptimized(): Boolean? = batteryOpt
    override fun requestBatteryExemption() = Unit
    override fun fullScreenAlertsAllowed(): Boolean? = null
    override fun requestFullScreenAlerts() = Unit
}

class FakeKeys : DeviceKeyStore {
    private var key: SoftwareKey? = null
    override fun getOrCreate(): DeviceKey = key ?: SoftwareKey().also { key = it }
    override fun delete() { key = null }
}

class FakePlatform(clock: () -> Long, hub: MediaHub, name: String, scope: CoroutineScope? = null) : Platform {
    override val media = FakeMedia(hub, scope)
    override val sound = FakeSound()
    override val device = FakeDevice(clock, name)
    override val storage = MemoryStore()
    override val secure = MemoryStore()
    override val keys = FakeKeys()
    override val session = FakeSessionHost()
    override val notifier = FakeNotifier()
    override val permissions = FakePermissions()
    override val classifier = FakeClassifier()
}

/**
 * Stands in for YAMNet: like the real classifiers it scores the latest second of fed audio (16 000 samples) every half
 * second ([AlertDetector.WINDOW_MS]) and reports one result each. Its cry score comes from [hears], which by default
 * calls any loud window (above −40 dBFS) a cry, so tests can play [Sounds.cry] and [Sounds.room] at the nursery; set it
 * to script other scores. [alsoHears] adds other AudioSet classes' scores by index (see
 * [app.plainoss.babymonitor.noise.SoundCategories]).
 */
class FakeClassifier : SoundClassifier {
    /** False: the model fails to load. */
    var loads = true
    /** Results stop coming, like a classifier that hangs. */
    var hangs = false
    var hears: (ShortArray) -> Float = { window -> if (dbfs(window) > -40.0) 0.9f else 0.02f }
    var alsoHears: (ShortArray) -> Map<Int, Float> = { emptyMap() }
    private var onScores: ((ClassifierScores) -> Unit)? = null
    private val ring = ShortArray(Sounds.RATE)
    private var pos = 0
    private var filled = 0
    private var sinceLast = 0
    val running: Boolean get() = onScores != null

    override fun start(onScores: (ClassifierScores) -> Unit): Boolean {
        if (!loads) return false
        this.onScores = onScores
        filled = 0
        sinceLast = 0
        return true
    }

    override fun feed(pcm: ShortArray, count: Int) {
        val report = onScores ?: return
        for (i in 0 until count) {
            ring[pos] = pcm[i]
            pos = (pos + 1) % ring.size
            if (filled < ring.size) filled++
            sinceLast++
            if (filled == ring.size && sinceLast >= HOP) {
                sinceLast = 0
                if (!hangs) report(score(ShortArray(ring.size) { ring[(pos + it) % ring.size] }))
            }
        }
    }

    override fun stop() { onScores = null }

    private fun score(window: ShortArray): ClassifierScores {
        val scores = FloatArray(SoundCategories.CLASSES)
        alsoHears(window).forEach { (index, score) -> scores[index] = score }
        scores[SoundCategories.BABY_CRY] = hears(window)
        return ClassifierScores(scores)
    }

    private companion object { val HOP = (Sounds.RATE * AlertDetector.WINDOW_MS / 1000).toInt() }

    private fun dbfs(x: ShortArray): Double {
        var sum = 0.0
        for (v in x) sum += (v / 32768.0) * (v / 32768.0)
        return 10 * kotlin.math.log10(sum / x.size + 1e-12)
    }
}
