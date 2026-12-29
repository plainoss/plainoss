package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.signal.ConnState
import app.plainoss.babymonitor.signal.PeerLink
import app.plainoss.babymonitor.signal.SignalClient
import app.plainoss.babymonitor.signal.WsFactory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Stops the nursery phone from a parent phone that isn't monitoring (any more): connects to the room just long enough
 * to open the sealed channel, send the stop and see the nursery phone say goodbye. Nothing else runs meanwhile: no
 * call, no alerts, no alarm.
 *
 * Returns true once the nursery phone confirmed (its goodbye, or it went offline after the stop); false when it
 * isn't connected or the room can't be reached within [timeoutMs].
 */
suspend fun stopNurseryRemotely(
    ws: WsFactory,
    signedUrl: suspend () -> String,
    nurseryId: String,
    pairKey: ByteArray,
    /** Monotonic, for the socket's heartbeats. */
    clock: () -> Long,
    timeoutMs: Long = REMOTE_STOP_TIMEOUT_MS,
    onServerTime: (Long) -> Unit = {},
): Boolean = coroutineScope {
    val client = SignalClient(this, ws, signedUrl, clock, onServerTime = onServerTime)
    val link = PeerLink(this, client, Role.PARENT) { id -> if (id == nurseryId) pairKey else null }
    try {
        withTimeoutOrNull(timeoutMs) {
            // Listening before connecting: the channel and the goodbye can follow at once.
            val ready = async(start = CoroutineStart.UNDISPATCHED) { link.ready.first { it == nurseryId } }
            val gone = async(start = CoroutineStart.UNDISPATCHED) { link.messages.first { it.isGoneFrom(nurseryId) } }
            link.start()
            val connected = client.state.first { it is ConnState.Connected || it == ConnState.Unpaired }
            val nurseryOnline = (connected as? ConnState.Connected)?.welcome?.devices?.any { it.id == nurseryId && it.listening } == true
            if (!nurseryOnline) {
                ready.cancel()
                gone.cancel()
                return@withTimeoutOrNull false
            }
            ready.await()
            if (!link.send(nurseryId, Command(Command.STOP, true))) {
                gone.cancel()
                return@withTimeoutOrNull false
            }
            gone.await()
            true
        } ?: false
    } finally {
        link.stop(sayBye = true)
    }
}

private fun Msg.isGoneFrom(id: String): Boolean = (this is Bye && from == id) || (this is Presence && this.id == id && !online)

/** How long "Stop it too" tries before saying the nursery phone isn't reachable. */
const val REMOTE_STOP_TIMEOUT_MS = 6_000L
