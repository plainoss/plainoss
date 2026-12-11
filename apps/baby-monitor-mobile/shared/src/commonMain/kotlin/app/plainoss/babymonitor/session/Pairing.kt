package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.randomId
import app.plainoss.babymonitor.net.ApiException
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Devices
import app.plainoss.babymonitor.protocol.DevicesResponse
import app.plainoss.babymonitor.protocol.PendingDevices
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Welcome
import app.plainoss.babymonitor.signal.SignalClient
import app.plainoss.babymonitor.signal.WsFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why pairing failed, in terms the UI can explain. */
enum class PairingError {
    NETWORK, CODE_WRONG, CODE_EXPIRED, RATE_LIMITED, ROOM_FULL, NOT_A_PAIRING_CODE,
    /** The baby phone denied this phone, or nobody allowed it in time. */
    NOT_APPROVED,
    UNKNOWN,
}

fun Throwable.toPairingError(): PairingError = when (this) {
    is ApiException -> when {
        code == "rate_limited" || status == 429 -> PairingError.RATE_LIMITED
        code == "expired" || status == 410 -> PairingError.CODE_EXPIRED
        code == "room_full" -> PairingError.ROOM_FULL
        status == 404 -> PairingError.CODE_WRONG
        status in 500..599 -> PairingError.NETWORK
        else -> PairingError.UNKNOWN
    }
    else -> PairingError.NETWORK
}

/** The 6-digit code on the baby phone's pairing screen: only made when asked for (it passes the server). */
sealed interface CodeState {
    data object Hidden : CodeState
    data object Loading : CodeState
    data class Shown(val code: String) : CodeState
    data object Failed : CodeState
}

sealed interface NurseryPairingState {
    data object Preparing : NurseryPairingState
    data class Ready(val invite: PairingInvite, val expiresAt: Long, val code: CodeState = CodeState.Hidden) : NurseryPairingState
    data class Paired(val parentName: String) : NurseryPairingState
    data class Failed(val error: PairingError) : NurseryPairingState
}

/**
 * The nursery side of pairing: makes (or reuses) the room, shows a QR code (its secret never leaves the phones) and,
 * only when asked, a 6-digit code with a secret of its own. Keeps both open while the screen shows them, passes the
 * parent phones that ask to join on to [requests] for the user's approval, and waits until one is admitted.
 *
 * Its room socket waits for those requests only: it never makes this phone count as listening, it is closed while
 * the app is in the background ([background]) and opened fresh when it comes back, and it closes with the screen.
 * [mayRun] says whether it may connect at all: never while this phone's own session runs (both would use this
 * device's one socket in the room and replace each other).
 */
class NurseryPairingFlow(
    private val scope: CoroutineScope,
    private val api: SignalBackend,
    private val store: AppStore,
    private val key: () -> DeviceKey,
    private val deviceName: String,
    private val ws: WsFactory,
    private val clock: () -> Long,
    private val requests: ParentRequests,
    private val background: StateFlow<Boolean> = MutableStateFlow(false),
    private val mayRun: () -> Boolean = { true },
    /** Monotonic, for the socket's heartbeats. */
    private val elapsed: () -> Long = clock,
    /** Open a room socket to watch for pairing requests (false when NurseryEngine already holds the socket). */
    private val watchSocket: Boolean = true,
) {
    private val _state = MutableStateFlow<NurseryPairingState>(NurseryPairingState.Preparing)
    val state: StateFlow<NurseryPairingState> = _state.asStateFlow()
    private var job: Job? = null
    private var codeJob: Job? = null
    private var signal: SignalClient? = null
    private var codeInvite: PairingInvite? = null

    fun start() {
        stop()
        if (!mayRun()) return
        _state.value = NurseryPairingState.Preparing
        job = scope.launch {
            try {
                val room = ensureRoom()
                val known = room.parents.map { it.id }.toSet()
                val qr = PairingInvite.create(room.roomId)
                var expiresAt = open(qr, PairingVia.QR)
                if (watchSocket) watchForParent(room.roomId, known)
                _state.update { if (it is NurseryPairingState.Paired) it else NurseryPairingState.Ready(qr, expiresAt) }
                while (true) {
                    // Renew a little before expiry so what is on screen always works.
                    delay((expiresAt - clock() - RENEW_EARLY_MS).coerceAtLeast(30_000))
                    expiresAt = open(qr, PairingVia.QR)
                    codeInvite?.let { open(it, PairingVia.CODE); api.code(it, key(), store.deviceId) }
                    setReady { it.copy(expiresAt = expiresAt) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Baby Monitor: nursery pairing failed: ${e::class.simpleName}: ${e.message}")
                // Nothing on screen works any more: nothing waits in the room either.
                closeSocket()
                _state.value = NurseryPairingState.Failed(e.toPairingError())
            }
        }
    }

    /**
     * "Show a code instead": a second invite with its own secret, which the server learns behind a 6-digit code.
     * With [refresh], makes a brand-new invite and 6-digit code (e.g. after a consumed code was denied or expired).
     */
    fun showCode(refresh: Boolean = false) {
        if (job?.isActive != true) return
        val ready = _state.value as? NurseryPairingState.Ready ?: return
        if (!refresh && (ready.code is CodeState.Loading || ready.code is CodeState.Shown)) return
        codeJob?.cancel()
        if (refresh) codeInvite = null
        setReady { it.copy(code = CodeState.Loading) }
        codeJob = scope.launch {
            val code = try {
                val invite = codeInvite ?: PairingInvite.create(ready.invite.roomId).also { codeInvite = it }
                open(invite, PairingVia.CODE)
                CodeState.Shown(api.code(invite, key(), store.deviceId).code)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Baby Monitor: pairing code not available: ${e::class.simpleName}: ${e.message}")
                CodeState.Failed
            }
            setReady { it.copy(code = code) }
        }
    }

    /** A code-based request was denied: the one-time code was consumed on the server, so replace it right away. */
    fun onRequestDenied(via: PairingVia) {
        if (via != PairingVia.CODE || job?.isActive != true) return
        val ready = _state.value as? NurseryPairingState.Ready ?: return
        if (ready.code is CodeState.Shown) showCode(refresh = true)
    }

    private fun setReady(transform: (NurseryPairingState.Ready) -> NurseryPairingState.Ready) =
        _state.update { if (it is NurseryPairingState.Ready) transform(it) else it }

    /** This phone's own room: the one it has, or a new one (made on the server with the first invite). */
    private fun ensureRoom(): NurseryRoom {
        store.pairings.nursery?.takeIf { it.serverUrl == api.baseUrl }?.let { return it }
        val room = NurseryRoom(serverUrl = api.baseUrl, roomId = randomId(), myDeviceId = store.deviceId, createdAt = clock())
        store.updatePairings { it.copy(nursery = room) }
        return room
    }

    /** Opens (or renews) an invite on the server and remembers its pair key until a join with it can't come any more. */
    private suspend fun open(invite: PairingInvite, via: PairingVia): Long {
        val expiresAt = api.openInvite(invite.roomId, key(), store.deviceId, deviceName, invite.claimToken)
        val now = clock()
        val keep = now + (expiresAt - now).coerceAtLeast(0) + APPROVAL_WAIT_MS
        val entry = OpenInvite(invite.claimToken, Pairing.pairKey(invite.roomId, invite.secret).b64u(), via, keep)
        store.updatePairings { all ->
            val room = all.nursery ?: return@updatePairings all
            all.copy(nursery = room.copy(invites = room.liveInvites(now).filter { it.claimToken != entry.claimToken } + entry))
        }
        return expiresAt
    }

    private fun watchForParent(roomId: String, known: Set<String>) {
        closeSocket()
        val client = SignalClient(scope, ws, { api.wsUrl(roomId, key(), store.deviceId, listening = false) }, elapsed, onServerTime = api::learnServerTime)
        signal = client
        // When each parent paired, as the room said first: a parent paired again from this screen (one that lost its
        // pairing while the room kept it) is missing from it or comes back with a later time.
        var pairedAtFirst: Map<String, Long?>? = null
        // Connected only while the app is in the foreground (a frozen app's socket would look alive for a while).
        socketJob = scope.launch {
            background.collect { bg ->
                if (bg) client.stop()
                else if (mayRun()) client.start()
            }
        }
        framesJob = scope.launch {
            client.frames.collect { msg ->
                val devices = when (msg) {
                    is Devices -> msg.devices
                    is Welcome -> {
                        requests.update(msg.pending)
                        if (pairedAtFirst == null) pairedAtFirst = msg.devices.associate { it.id to it.pairedAt }
                        msg.devices
                    }
                    is PendingDevices -> {
                        requests.update(msg.devices)
                        return@collect
                    }
                    else -> return@collect
                }
                val newcomer = devices.firstOrNull { it.role == Role.PARENT && (it.id !in known || pairedAgain(it, pairedAtFirst)) }
                    ?: return@collect
                store.updatePairings { all -> all.copy(nursery = all.nursery?.copy(devices = devices.map { it.copy(online = false) })) }
                _state.value = NurseryPairingState.Paired(newcomer.name.ifBlank { "Parent phone" })
                stop()
            }
        }
    }

    /**
     * A parent this phone knew that paired again while the screen was open: it was missing from the room's first
     * list (it had left to ask again before the screen connected), or it comes back with a later pairing time.
     */
    private fun pairedAgain(device: DeviceInfo, first: Map<String, Long?>?): Boolean {
        if (first == null) return false
        if (device.id !in first) return true
        val now = device.pairedAt ?: return false
        val before = first[device.id] ?: return false
        return now > before
    }

    private var socketJob: Job? = null
    private var framesJob: Job? = null

    private fun closeSocket() {
        socketJob?.cancel()
        socketJob = null
        framesJob?.cancel()
        framesJob = null
        signal?.stop()
        signal = null
    }

    /** Whether its room socket is open (or opening). */
    val connected: Boolean get() = signal?.state?.value.let { it != null && it != app.plainoss.babymonitor.signal.ConnState.Idle }

    fun stop() {
        job?.cancel()
        job = null
        codeJob?.cancel()
        codeJob = null
        codeInvite = null
        closeSocket()
        if (_state.value !is NurseryPairingState.Paired) _state.value = NurseryPairingState.Preparing
    }

    companion object {
        const val RENEW_EARLY_MS = 60_000L
        /** How long the server lets a joined parent phone wait for approval. */
        const val APPROVAL_WAIT_MS = 10 * 60_000L
    }
}

/** The parent side: turns a scanned QR code or a typed code into a stored pairing with one more baby phone. */
class ParentPairingFlow(
    private val api: SignalBackend,
    private val store: AppStore,
    private val key: () -> DeviceKey,
    private val deviceName: String,
    private val clock: () -> Long,
) {
    /**
     * Joins with a scanned QR code or link. Once the server has it, [onWaiting] is called with the number to show
     * ([Pairing.checkNumber]): the baby phone, which shows the same one, must now allow this phone, and this suspends
     * until it does (or denies it, or the wait runs out).
     */
    suspend fun joinWithScan(text: String, babyName: String, onWaiting: (check: String) -> Unit = {}): ParentPairing {
        val invite = PairingInvite.parse(text) ?: throw PairingFailure(PairingError.NOT_A_PAIRING_CODE)
        return join(invite, PairingVia.QR, babyName, onWaiting)
    }

    suspend fun joinWithCode(code: String, babyName: String, onWaiting: (check: String) -> Unit = {}): ParentPairing {
        val digits = Pairing.normaliseCode(code)
        if (digits.length != Pairing.CODE_LENGTH) throw PairingFailure(PairingError.CODE_WRONG)
        val invite = try {
            api.claimCode(digits)
        } catch (e: ApiException) {
            throw PairingFailure(e.toPairingError())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PairingFailure(PairingError.NETWORK)
        }
        return join(invite, PairingVia.CODE, babyName, onWaiting)
    }

    private suspend fun join(invite: PairingInvite, via: PairingVia, babyName: String, onWaiting: (check: String) -> Unit): ParentPairing {
        val deviceId = store.deviceId
        // Paired with this baby phone already: leave first (a device's key can't be replaced in a room).
        store.pairings.parent(invite.roomId)?.let { old ->
            runCatching { api.removeDevice(old.roomId, key(), old.myDeviceId, old.myDeviceId) }
            store.updatePairings { it.withoutParent(old.roomId) }
        }
        val pairKey = Pairing.pairKey(invite.roomId, invite.secret)
        val proof = Pairing.joinProof(pairKey, invite.roomId, deviceId, key().publicKey)
        try {
            api.join(invite, key(), deviceId, deviceName, proof)
        } catch (e: ApiException) {
            println("Baby Monitor: joining failed: ${e.status} ${e.code}: ${e.message}")
            throw PairingFailure(if (e.status == 404 || e.status == 410) PairingError.CODE_EXPIRED else e.toPairingError())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("Baby Monitor: joining failed: ${e::class.simpleName}: ${e.message}")
            throw PairingFailure(PairingError.NETWORK)
        }
        onWaiting(Pairing.checkNumber(proof))
        val room = awaitApproval(invite.roomId, deviceId)
        val baby = room.devices.firstOrNull { it.role == Role.BABY } ?: throw PairingFailure(PairingError.UNKNOWN)
        val pairing = ParentPairing(
            serverUrl = api.baseUrl,
            roomId = invite.roomId,
            myDeviceId = deviceId,
            babyDeviceId = baby.id,
            babyName = babyName,
            pairKey = pairKey.b64u(),
            via = via,
            devices = room.devices.map { it.copy(online = false, lastSeen = null, stopped = false) },
            pairedAt = clock(),
        )
        store.updatePairings { it.withParent(pairing) }
        store.lastBabyPhone = pairing.roomId
        return pairing
    }

    /**
     * Asks every [APPROVAL_POLL_MS] how this phone stands until the baby phone admitted it (the room's devices
     * come back) or turned it down (the server no longer knows it, said twice). Leaving the screen withdraws.
     */
    private suspend fun awaitApproval(roomId: String, deviceId: String): DevicesResponse {
        val giveUpAt = clock() + NurseryPairingFlow.APPROVAL_WAIT_MS + APPROVAL_POLL_MS * 5
        var refusals = 0
        try {
            while (clock() < giveUpAt) {
                delay(APPROVAL_POLL_MS)
                val r = try {
                    api.devices(roomId, key(), deviceId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    if (e.unpaired && ++refusals >= 2) throw PairingFailure(PairingError.NOT_APPROVED)
                    continue
                } catch (e: Exception) {
                    continue // offline for a moment: keep waiting
                }
                refusals = 0
                if (!r.pending) return r
            }
            throw PairingFailure(PairingError.NOT_APPROVED)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { runCatching { api.removeDevice(roomId, key(), deviceId, deviceId) } }
            throw e
        }
    }

    companion object {
        const val APPROVAL_POLL_MS = 2_000L
    }
}

class PairingFailure(val error: PairingError) : Exception(error.name)
