package app.plainoss.babymonitor.protocol

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Contract: docs/baby-monitor-protocol.md */
@OptIn(ExperimentalSerializationApi::class)
val ProtocolJson = Json {
    classDiscriminator = "t"
    ignoreUnknownKeys = true
    // An enum value this build doesn't know (say a new [NurseryProblem]) reads as the field's default, not a lost message.
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
enum class Role { @SerialName("baby") BABY, @SerialName("parent") PARENT }

/**
 * A device of the room: [online] while it has a live socket (it pinged within the last 30 s), [listening] while that
 * socket belongs to a running session (the baby phone listening, a parent monitoring; not a pairing screen or a one-off
 * stop). For one that isn't listening, [lastSeen] is when its last session ended (server clock) and [stopped] says it
 * ended with its own goodbye ([Bye]): stopped on purpose rather than gone.
 */
@Serializable
data class DeviceInfo(
    val id: String,
    val pub: String? = null,
    val name: String = "",
    val role: Role? = null,
    /** When it joined the room, or last paired again (server clock). */
    val pairedAt: Long? = null,
    val online: Boolean = false,
    val listening: Boolean = false,
    val lastSeen: Long? = null,
    val stopped: Boolean = false,
)

// ---------- HTTP bodies ----------

/** Opens an invite, creating the room first if needed. */
@Serializable data class CreateRoomRequest(val roomId: String, val device: DeviceInfo, val claimToken: String, val ts: Long, val nonce: String, val sig: String)
@Serializable data class CodeRequest(val roomId: String, val deviceId: String, val secret: String, val ts: Long, val nonce: String, val sig: String)
@Serializable data class CodeResponse(val code: String, val expiresAt: Long)
@Serializable data class ClaimCodeRequest(val code: String)
@Serializable data class ClaimCodeResponse(val roomId: String, val secret: String)
@Serializable data class JoinRequest(val claimToken: String, val device: DeviceInfo, val proof: String, val ts: Long, val nonce: String, val sig: String)
/** The baby phone admits a waiting parent phone (exactly the key it showed). */
@Serializable data class ApproveRequest(val deviceId: String, val pub: String, val ts: Long, val nonce: String, val sig: String)
@Serializable data class PushTokenRequest(val token: String, val sandbox: Boolean, val armed: Boolean, val ts: Long, val nonce: String, val sig: String)
/**
 * A room's devices as a paired device sees them without connecting (same fields as in [Welcome]); for a device still
 * waiting for the baby phone's approval, only [pending] and when the wait ends.
 */
@Serializable data class DevicesResponse(
    val devices: List<DeviceInfo> = emptyList(),
    val serverTime: Long = 0,
    val pending: Boolean = false,
    val expiresAt: Long = 0,
)
@Serializable data class ExpiresResponse(val expiresAt: Long)
/** The server's error body; [serverTime] comes with a refused timestamp (this phone's clock is off). */
@Serializable data class ErrorResponse(val error: String, val message: String = "", val serverTime: Long? = null)

/** A parent phone that joined and waits for this baby phone's approval; [proof] tells which invite it used. */
@Serializable
data class PendingDevice(val id: String, val name: String = "", val pub: String, val proof: String, val expiresAt: Long = 0)

@Serializable
data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

// ---------- WebSocket ----------

/** What the baby phone's detector makes of the room: [ALERT] while it alerts (for whatever its [AlertMode] listens for). */
enum class SessionState { @SerialName("quiet") QUIET, @SerialName("stirring") STIRRING, @SerialName("alert") ALERT }

/**
 * What wakes the parent: the baby phone alerts for this. Each mode has its own fixed, tested threshold
 * ([app.plainoss.babymonitor.noise.AlertDetector]).
 */
@Serializable
enum class AlertMode {
    /** Only crying (the sound model's crying classes). */
    @SerialName("crying") CRYING,
    /** Crying and the baby's or a child's other sounds: whimpering, babbling, laughing, calling out. */
    @SerialName("baby") BABY_SOUNDS,
    /** Anything clearly louder than the room usually is; no sound model. */
    @SerialName("sound") ANY_SOUND,
}

/** Why the nursery phone can't alert right now; it shows the problem and reports it in its [Status]. */
@Serializable
enum class NurseryProblem {
    /** The microphone is denied or failed. */
    @SerialName("microphone") MICROPHONE,

    /** The sound classifier failed to load or stopped producing results. */
    @SerialName("detection") DETECTION,
}

/**
 * What the nursery hears right now, in a few words ([app.plainoss.babymonitor.noise.SoundCategories] maps the
 * classifier's AudioSet classes to these). Shown on a parent's monitor screen; never stored.
 */
@Serializable
enum class Heard {
    /** Nothing but the room's steady background (silence, a fan, white noise). */
    @SerialName("quiet") QUIET,
    @SerialName("crying") CRYING,
    /** Babbling, baby laughter, whimpering. */
    @SerialName("baby") BABY,
    @SerialName("talking") TALKING,
    /** Music or singing (a lullaby). */
    @SerialName("music") MUSIC,
    /** Breathing or snoring. */
    @SerialName("breathing") BREATHING,
    /** Coughing, sneezing, hiccups. */
    @SerialName("coughing") COUGHING,
    /** Any other sound. */
    @SerialName("noise") NOISE,
}

/**
 * One of the sounds the nursery's classifier hears most right now: YAMNet class [i] (its index in the model's output,
 * named by [app.plainoss.babymonitor.noise.YamnetLabels]) with its score [s] (0–1, in steps of 0.05).
 */
@Serializable
data class HeardSound(val i: Int, val s: Float) {
    companion object {
        /** How many a status carries. */
        const val TOP = 3
    }
}

/** What arrives on the room socket: one of the server's own messages, or a sealed [Envelope] from another phone. */
sealed interface Frame

@Serializable
sealed interface Msg : Frame {
    val from: String?
    val to: String?
}

@Serializable @SerialName("welcome")
data class Welcome(
    val you: String,
    val role: Role,
    val devices: List<DeviceInfo> = emptyList(),
    /** Baby phone only: who waits for its approval. */
    val pending: List<PendingDevice> = emptyList(),
    val iceServers: List<IceServer> = emptyList(),
    val serverTime: Long = 0,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("presence")
data class Presence(
    val id: String,
    val online: Boolean,
    /** In a running session (see [DeviceInfo.listening]). */
    val listening: Boolean = false,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("devices")
data class Devices(val devices: List<DeviceInfo>, override val from: String? = null, override val to: String? = null) : Msg

/** Server → baby phone: who waits for its approval now. */
@Serializable @SerialName("pending")
data class PendingDevices(val devices: List<PendingDevice>, override val from: String? = null, override val to: String? = null) : Msg

/**
 * Opens the sealed channel to a peer: [rx] is the nonce the peer must bind its messages for this phone to, and [ack]
 * the peer's own, once known. Only a hello that acknowledges the receiver's current nonce counts (it can't be a
 * recording); any other is answered with a hello that asks for one.
 */
@Serializable @SerialName("hello")
data class Hello(val rx: String, val ack: String? = null, override val from: String? = null, override val to: String? = null) : Msg

@Serializable @SerialName("offer")
data class Offer(val sdp: String, val session: String, override val from: String? = null, override val to: String? = null) : Msg

@Serializable @SerialName("answer")
data class Answer(val sdp: String, val session: String, override val from: String? = null, override val to: String? = null) : Msg

@Serializable @SerialName("ice")
data class Ice(
    val session: String,
    val candidate: String,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int = 0,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("hangup")
data class Hangup(val session: String, override val from: String? = null, override val to: String? = null) : Msg

@Serializable @SerialName("status")
data class Status(
    val level: Float = 0f,
    val state: SessionState = SessionState.QUIET,
    val battery: Int = -1,
    val charging: Boolean = false,
    val camera: Boolean = false,
    val talk: Boolean = false,
    val since: Long = 0,
    /** Night light: screen glow brightness 0–1 (0 = off) and the camera flashlight. */
    val glowLevel: Float = 0f,
    val torch: Boolean = false,
    /** The nursery films with its front camera; [canFlip]: it has both; [hasTorch]: it has a flashlight. */
    val front: Boolean = false,
    val canFlip: Boolean = false,
    val hasTorch: Boolean = false,
    /** Seconds until the flashlight turns itself off (0 = off or no limit). */
    val torchLeftS: Int = 0,
    /** Set while the nursery can't alert; the parent shows it prominently. */
    val problem: NurseryProblem? = null,
    /** Only while a parent shows it ([Command.HEARS]): what the nursery hears. */
    val hears: Heard? = null,
    /**
     * Only while a parent shows the details ([Command.HEARS] with [Command.detail]): the latest window's top sounds,
     * best first, at most [HeardSound.TOP] (those that round to 0 left out).
     */
    val top: List<HeardSound>? = null,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("alert")
data class Alert(
    /** What the baby phone alerted for (its mode when the alert started). */
    val mode: AlertMode = AlertMode.CRYING,
    /** A test alert ("Test alert" in Settings), not a sound in the nursery. */
    val test: Boolean = false,
    val level: Float = 0f,
    val startedAt: Long,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("alert_end")
data class AlertEnd(
    val startedAt: Long,
    val endedAt: Long,
    val mode: AlertMode = AlertMode.CRYING,
    /** The end of a test alert. */
    val test: Boolean = false,
    /** The alert was held back (a parent's own sound played in the nursery) and ended before it went out as an alert. */
    val held: Boolean = false,
    /**
     * The sound started and ended while this parent phone couldn't be reached: its alert never went out, and this end
     * comes late, once the channel is open again.
     */
    val missed: Boolean = false,
    override val from: String? = null, override val to: String? = null,
) : Msg

@Serializable @SerialName("cmd")
data class Command(
    val name: String,
    val on: Boolean,
    /** [GLOW]: screen brightness 0–1 and flashlight. */
    val level: Float? = null,
    val torch: Boolean? = null,
    /** [CAMERA]: film with the front camera. */
    val front: Boolean? = null,
    /** [HEARS]: also the top sounds behind it ([Status.top]), while the parent shows them. */
    val detail: Boolean? = null,
    override val from: String? = null, override val to: String? = null,
) : Msg {
    companion object {
        const val VIDEO = "video"; const val GLOW = "glow"; const val TALK = "talk"
        /** The parent's alarm is ringing ([on]); repeated while it rings, as the nursery forgets it after a while. */
        const val ALARM = "alarm"
        const val CAMERA = "camera"
        /**
         * The parent's monitor screen shows what the nursery hears ([on]): its statuses then carry [Status.hears], and
         * with [detail] also [Status.top]. Sent again whenever [detail] changes.
         */
        const val HEARS = "hears"
        /**
         * The parent's monitor screen is open ([on]): while any parent's is, the baby phone sends a status at least
         * every [app.plainoss.babymonitor.session.NurseryEngine.SCREEN_STATUS_MS], so the screen shows a gap within
         * seconds.
         */
        const val SCREEN = "screen"
        const val STOP = "stop_session"
    }
}

/** Parent → nursery: what the nursery's [app.plainoss.babymonitor.noise.AlertDetector] alerts for. */
@Serializable @SerialName("settings")
data class SettingsMsg(val alertMode: AlertMode = AlertMode.CRYING, override val from: String? = null, override val to: String? = null) : Msg

@Serializable @SerialName("bye")
data class Bye(override val from: String? = null, override val to: String? = null) : Msg

/**
 * A relayed message as it travels: its type and addressing in the clear for the server, everything else sealed under
 * the pair key ([app.plainoss.babymonitor.pairing.Box]).
 */
data class Envelope(val t: String, val box: String, val from: String? = null, val to: String? = null) : Frame

object Codec {
    /** Types only the server sends; they are never sealed. */
    private val SERVER_TYPES = setOf("welcome", "presence", "devices", "pending")

    fun encode(msg: Msg): String = ProtocolJson.encodeToString(Msg.serializer(), msg)

    /** The `t` a message travels under. */
    fun typeOf(msg: Msg): String = ProtocolJson.encodeToJsonElement(Msg.serializer(), msg).jsonObject["t"]!!.jsonPrimitive.content

    fun encodeEnvelope(e: Envelope): String = JsonObject(
        buildMap {
            put("t", JsonPrimitive(e.t))
            e.to?.let { put("to", JsonPrimitive(it)) }
            put("box", JsonPrimitive(e.box))
        },
    ).toString()

    /** The server's own frames and sealed envelopes. Anything else (an unsealed relayed type, junk) is dropped. */
    fun decodeFrame(text: String): Frame? {
        val obj = runCatching { ProtocolJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val t = (obj["t"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (t in SERVER_TYPES) return decode(text)
        val box = (obj["box"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val from = (obj["from"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val to = (obj["to"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return Envelope(t, box, from, to)
    }

    /** Decodes a message (a server frame, or an opened box with [from] set). Unknown or malformed ones return null. */
    fun decode(text: String, from: String? = null): Msg? = try {
        val obj = ProtocolJson.parseToJsonElement(text).jsonObject
        val withFrom = if (from == null) obj else JsonObject(obj + ("from" to JsonPrimitive(from)))
        ProtocolJson.decodeFromJsonElement(Msg.serializer(), withFrom)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun decodeError(text: String): ErrorResponse? = try {
        ProtocolJson.decodeFromString(ErrorResponse.serializer(), text)
    } catch (_: Exception) {
        null
    }
}
