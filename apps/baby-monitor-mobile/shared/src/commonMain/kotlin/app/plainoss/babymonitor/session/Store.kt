package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.randomId
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.night.NightLog
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.platform.KeyValueStore
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.ProtocolJson
import app.plainoss.babymonitor.protocol.Role
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** What this phone is right now, chosen on the mode screen at every launch. */
enum class PhoneMode { BABY, PARENT }

/**
 * The session this phone runs, kept while it runs: the baby phone listening ([roomId] its own room) or a parent
 * monitoring the baby phone of [roomId]. [aliveAt] is renewed every minute. Found at launch, it means the session
 * ended without a Stop (the system ended the app, it crashed, the phone restarted): the mode screen says so.
 */
@Serializable
data class RunningSession(
    val mode: PhoneMode,
    val roomId: String,
    val startedAt: Long,
    val aliveAt: Long,
    /** A parent session monitored the baby phone at least once: resumed, its connection-lost alarm is armed. */
    val monitored: Boolean = false,
    /** Parent session's active listen mode: kept only so an Android system restart continues as before. */
    val listenMode: String = ListenMode.ALERTS_ONLY.name,
) {
    val listen: ListenMode get() = runCatching { ListenMode.valueOf(listenMode) }.getOrDefault(ListenMode.ALERTS_ONLY)
}

/** The pair key (base64url) of one approved parent phone, and how it was paired. */
@Serializable
data class ParentKey(val key: String, val via: PairingVia)

/**
 * A pairing this baby phone offers right now (its QR code, or a code): the parent phone that uses it proves it knows
 * [key]. Kept until [keepUntil], so a phone that joined at the last moment can still be approved.
 */
@Serializable
data class OpenInvite(val claimToken: String, val key: String, val via: PairingVia, val keepUntil: Long)

/**
 * The room this phone owns as a baby phone: made the first time it pairs, kept when it acts as a parent phone
 * meanwhile. Holds the pair key of each approved parent phone and of the invites it offers (the secure store keeps
 * them).
 */
@Serializable
data class NurseryRoom(
    val serverUrl: String,
    val roomId: String,
    val myDeviceId: String,
    /** Per approved parent device id. */
    val parentKeys: Map<String, ParentKey> = emptyMap(),
    val invites: List<OpenInvite> = emptyList(),
    val devices: List<DeviceInfo> = emptyList(),
    val createdAt: Long = 0,
    /** User-chosen labels for paired parent phones, keyed by parent device id. */
    val parentNames: Map<String, String> = emptyMap(),
) {
    val parents: List<DeviceInfo> get() = devices.filter { it.role == Role.PARENT }

    /** The invites still worth keeping at [now]. */
    fun liveInvites(now: Long): List<OpenInvite> = invites.filter { it.keepUntil > now }
}

/** One baby phone this phone listens to as a parent phone: its room, and the pair key from its QR code. */
@Serializable
data class ParentPairing(
    val serverUrl: String,
    val roomId: String,
    val myDeviceId: String,
    val babyDeviceId: String,
    val babyName: String = "",
    /** Base64url pair key shared with the baby phone. */
    val pairKey: String,
    /** Paired by QR code (the server never saw the key) or by a typed code. */
    val via: PairingVia = PairingVia.QR,
    val devices: List<DeviceInfo> = emptyList(),
    val pairedAt: Long = 0,
) {
    /** The baby phone's own name ("Pixel 6"), as it joined the room. */
    val babyPhoneName: String get() = devices.firstOrNull { it.id == babyDeviceId }?.name.orEmpty()
}

/** Everything this phone is paired with: at most one room of its own, and the baby phones it listens to. */
@Serializable
data class Pairings(
    val nursery: NurseryRoom? = null,
    val parents: List<ParentPairing> = emptyList(),
) {
    fun parent(roomId: String): ParentPairing? = parents.firstOrNull { it.roomId == roomId }

    /** Adds [p], or replaces the pairing with the same room (paired again). */
    fun withParent(p: ParentPairing): Pairings = copy(parents = parents.filter { it.roomId != p.roomId } + p)

    fun updateParent(roomId: String, transform: (ParentPairing) -> ParentPairing): Pairings =
        copy(parents = parents.map { if (it.roomId == roomId) transform(it) else it })

    fun withoutParent(roomId: String): Pairings = copy(parents = parents.filter { it.roomId != roomId })
}

enum class ListenMode { ALERTS_ONLY, LIVE }

enum class AlertStyle {
    /** Alarm sound and vibration. */
    LOUD,
    /** Vibration and a soft chime, so a partner can sleep on. */
    GENTLE,
}

@Serializable
data class Settings(
    /** What the baby phone alerts for ([AlertMode]); the parent sets it and the baby phone keeps the last one. */
    val alertMode: String = AlertMode.CRYING.name,
    val alertStyle: String = AlertStyle.LOUD.name,
    val videoAutoStopMinutes: Int = 10,
    val nightMode: String = "auto",
    /** Nursery: last night-light brightness (used when the light is turned on) and camera choice. */
    val glowLevel: Float = NightLight.DEFAULT_LEVEL,
    val frontCamera: Boolean = false,
    /** Parent: how loud the nursery plays here (1 = as received). */
    val listenVolume: Float = 1.5f,
    /** The moon button: night colours forced on (true) or off (false) until [nightOverrideUntil]; then automatic again. */
    val nightOverride: Boolean = false,
    val nightOverrideUntil: Long = 0,
    /** Parent: the monitor screen shows what the nursery hears. */
    val showHears: Boolean = true,
) {
    val alerts: AlertMode get() = runCatching { AlertMode.valueOf(alertMode) }.getOrDefault(AlertMode.CRYING)
    val style: AlertStyle get() = runCatching { AlertStyle.valueOf(alertStyle) }.getOrDefault(AlertStyle.LOUD)

    companion object {
        /** Canonical video auto-stop options (minutes) shared across Android and iOS. */
        val VIDEO_AUTO_STOP_OPTIONS: List<Int> = listOf(5, 10, 20)
    }
}

/** Typed access to what the app keeps on the phone. Nothing here leaves the phone. */
class AppStore(private val plain: KeyValueStore, private val secure: KeyValueStore) {
    val deviceId: String
        get() = plain.get(K_DEVICE) ?: randomId().also { plain.put(K_DEVICE, it) }

    var pairings: Pairings
        get() = secure.get(K_PAIRINGS)?.let { runCatching { ProtocolJson.decodeFromString(Pairings.serializer(), it) }.getOrNull() } ?: Pairings()
        set(value) {
            if (value == Pairings()) secure.remove(K_PAIRINGS) else secure.put(K_PAIRINGS, ProtocolJson.encodeToString(Pairings.serializer(), value))
        }

    fun updatePairings(transform: (Pairings) -> Pairings) {
        pairings = transform(pairings)
    }

    /** The room of the baby phone this parent phone listened to last: offered first on the parent's start screen. */
    var lastBabyPhone: String?
        get() = plain.get(K_LAST_BABY_PHONE)
        set(value) = if (value == null) plain.remove(K_LAST_BABY_PHONE) else plain.put(K_LAST_BABY_PHONE, value)

    var settings: Settings
        get() = plain.get(K_SETTINGS)?.let { runCatching { ProtocolJson.decodeFromString(Settings.serializer(), it) }.getOrNull() } ?: Settings()
        set(value) = plain.put(K_SETTINGS, ProtocolJson.encodeToString(Settings.serializer(), value))

    /** The running session, cleared by a Stop (see [RunningSession]). */
    var session: RunningSession?
        get() = plain.get(K_SESSION)?.let { runCatching { ProtocolJson.decodeFromString(RunningSession.serializer(), it) }.getOrNull() }
        set(value) = if (value == null) plain.remove(K_SESSION) else plain.put(K_SESSION, ProtocolJson.encodeToString(RunningSession.serializer(), value))

    private val eventsSerializer = ListSerializer(NightEvent.serializer())

    fun nightEvents(): List<NightEvent> =
        plain.get(K_NIGHT)?.let { runCatching { ProtocolJson.decodeFromString(eventsSerializer, it) }.getOrNull() } ?: emptyList()

    fun addNightEvent(event: NightEvent, now: Long) {
        val pruned = NightLog.prune(nightEvents() + event, now)
        plain.put(K_NIGHT, ProtocolJson.encodeToString(eventsSerializer, pruned))
    }

    /** Drops all pairings (they were made against another server) and what belonged to them. */
    fun forgetPairings() {
        secure.remove(K_PAIRINGS)
        listOf(K_NIGHT, K_SESSION, K_LAST_BABY_PHONE).forEach(plain::remove)
    }

    private companion object {
        const val K_DEVICE = "device_id"
        const val K_PAIRINGS = "pairings_v3"
        const val K_SETTINGS = "settings_v1"
        const val K_LAST_BABY_PHONE = "last_baby_phone"
        const val K_SESSION = "session_v1"
        const val K_NIGHT = "night_v1"
    }
}

/** The nursery's night light: the screen glowing warm at [level] (0 = off), and optionally the flashlight. */
data class NightLight(val level: Float = 0f, val torch: Boolean = false) {
    val on: Boolean get() = level > 0f || torch

    companion object {
        const val DEFAULT_LEVEL = 0.6f
        const val SOFT = 0.25f
        const val BRIGHT = 1f
        val OFF = NightLight()
    }
}
