package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.net.ApiException
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.protocol.DeviceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** What a probe found: the baby phone's status, or that the pairing no longer exists on the server. */
sealed interface ProbeResult {
    data class Found(val status: BabyPhoneStatus) : ProbeResult
    data object Unpaired : ProbeResult
}

/**
 * Asks the server whether a baby phone is listening, without monitoring it: one signed request for the room's device
 * list. No socket is opened, so a look can never replace or disconnect this phone's own session in that room, and the
 * baby phone never sees this phone come and go.
 *
 * Only the server's own "unpaired" answer, given twice in a row, ends the pairing; anything else is "unknown".
 */
suspend fun probeBabyPhone(
    api: SignalBackend,
    key: () -> DeviceKey,
    pairing: ParentPairing,
    clock: () -> Long,
    timeoutMs: Long = PROBE_TIMEOUT_MS,
): ProbeResult {
    suspend fun ask(): ProbeResult? = try {
        withTimeoutOrNull(timeoutMs) {
            val r = api.devices(pairing.roomId, key(), pairing.myDeviceId)
            ProbeResult.Found(babyPhoneStatus(r.devices, r.serverTime, pairing.babyDeviceId, clock(), pairing.pairedAt))
        } ?: ProbeResult.Found(BabyPhoneStatus.Unknown)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        if (e.unpaired) null else ProbeResult.Found(BabyPhoneStatus.Unknown)
    } catch (e: Exception) {
        ProbeResult.Found(BabyPhoneStatus.Unknown)
    }
    return ask() ?: ask() ?: ProbeResult.Unpaired
}

/**
 * The baby phone's status from a room's device list; times move from the server's clock ([serverTime]) to this phone's.
 *
 * A session that ended without `leave` within [UNREACHABLE_FOR_MS] is "can't reach": it went away on its own (power,
 * network, the app ended). `lastSeen` is also when the device was added, so only a session that ended after this
 * phone paired ([pairedAt], which is always after the baby phone joined its room) counts as one.
 */
fun babyPhoneStatus(devices: List<DeviceInfo>, serverTime: Long, babyDeviceId: String, now: Long, pairedAt: Long): BabyPhoneStatus {
    val baby = devices.firstOrNull { it.id == babyDeviceId } ?: return BabyPhoneStatus.NotListening(null)
    // Listening means a running session; connected alone (its pairing screen) isn't.
    if (baby.listening) return BabyPhoneStatus.Listening
    val offset = if (serverTime > 0) now - serverTime else 0
    val at = baby.lastSeen?.let { it + offset }
    // Not stopped on purpose, and not online either (online but not listening is its pairing screen: the app is open
    // there, just not started).
    if (!baby.stopped && !baby.online && at != null && at > pairedAt && now - at < UNREACHABLE_FOR_MS) return BabyPhoneStatus.Unreachable(at)
    return BabyPhoneStatus.NotListening(at)
}

/** How long a baby phone that went away without being stopped is "can't reach" rather than "not listening". */
const val UNREACHABLE_FOR_MS = 60 * 60_000L

/** How long a probe waits for the server before calling the baby phone's status unknown. */
const val PROBE_TIMEOUT_MS = 6_000L
