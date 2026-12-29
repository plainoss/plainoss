package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.protocol.PendingDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A parent phone that asks to listen to this baby phone ("Anna's iPhone wants to listen"). [check] is the number that
 * phone shows while it waits ([Pairing.checkNumber]).
 */
data class ParentRequest(val id: String, val name: String, val via: PairingVia, val check: String)

/**
 * Baby phone: the parent phones waiting for this phone's approval, from whichever room socket hears about them (the
 * pairing screen's, or the session's while it listens). Nobody gets in without the user's Allow.
 *
 * Each waiting phone must prove it knows the pair key of one of this phone's open invites ([Pairing.joinProof]); that
 * also says which one it used. One that can't (it never had the secret) is turned down without asking.
 */
class ParentRequests(
    private val scope: CoroutineScope,
    private val api: SignalBackend,
    private val store: AppStore,
    private val key: () -> DeviceKey,
    private val clock: () -> Long,
) {
    private class Match(val device: PendingDevice, val invite: OpenInvite)

    private val _requests = MutableStateFlow<List<ParentRequest>>(emptyList())
    val requests: StateFlow<List<ParentRequest>> = _requests.asStateFlow()

    private val matches = mutableMapOf<String, Match>()
    /** Being approved or denied right now; a list from the server meanwhile doesn't bring them back. */
    private val handled = mutableSetOf<String>()

    /** The server's current list of waiting phones. */
    fun update(pending: List<PendingDevice>) {
        val room = store.pairings.nursery ?: return
        val now = clock()
        val invites = room.liveInvites(now)
        matches.keys.retainAll(pending.map { it.id }.toSet())
        handled.retainAll(pending.map { it.id }.toSet())
        for (p in pending) {
            if (p.id in matches || p.id in handled) continue
            val invite = invites.firstOrNull { inv ->
                inv.key.fromB64u()?.let { Pairing.verifyJoinProof(it, room.roomId, p.id, p.pub, p.proof) } == true
            }
            if (invite == null) {
                // Not from a phone that holds one of this phone's pairing secrets.
                deny(p.id)
                continue
            }
            matches[p.id] = Match(p, invite)
        }
        publish()
    }

    /** Admits the phone: its pair key is kept first, so its first messages can already be opened. */
    fun approve(id: String) {
        val match = matches[id] ?: return
        val room = store.pairings.nursery ?: return
        handled += id
        publish()
        store.updatePairings { all ->
            val r = all.nursery ?: return@updatePairings all
            all.copy(
                nursery = r.copy(
                    parentKeys = r.parentKeys + (id to ParentKey(match.invite.key, match.invite.via)),
                    invites = r.invites.filter { it.claimToken != match.invite.claimToken },
                ),
            )
        }
        scope.launch {
            try {
                api.approve(room.roomId, key(), room.myDeviceId, match.device)
                matches -= id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Baby Monitor: approving failed: ${e::class.simpleName}: ${e.message}")
                // Not admitted: forget its key again and ask once more (unless it is gone meanwhile).
                store.updatePairings { all ->
                    val r = all.nursery ?: return@updatePairings all
                    all.copy(nursery = r.copy(parentKeys = r.parentKeys - id, invites = r.invites + match.invite))
                }
                handled -= id
            }
            publish()
        }
    }

    /** Turns the phone down: the server forgets it, and it can't try again without a new code or QR. */
    fun deny(id: String) {
        val room = store.pairings.nursery ?: return
        handled += id
        matches -= id
        publish()
        scope.launch { runCatching { api.removeDevice(room.roomId, key(), room.myDeviceId, id) } }
    }

    private fun publish() = _requests.update {
        matches.values.filter { it.device.id !in handled }.map {
            ParentRequest(it.device.id, it.device.name, it.invite.via, Pairing.checkNumber(it.device.proof))
        }
    }
}
