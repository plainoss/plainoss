package app.plainoss.babymonitor.testkit

import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.net.ApiException
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.protocol.CodeResponse
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Devices
import app.plainoss.babymonitor.protocol.DevicesResponse
import app.plainoss.babymonitor.protocol.IceServer
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.PendingDevice
import app.plainoss.babymonitor.protocol.PendingDevices
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.ProtocolJson
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Welcome
import app.plainoss.babymonitor.signal.WsConnection
import app.plainoss.babymonitor.signal.WsFactory
import app.plainoss.babymonitor.signal.WsListener
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An in-memory signalling server with the Worker's rules (docs/baby-monitor-protocol.md), minus signature checks:
 * joined parents wait for the baby phone's approval, relayed messages must be sealed (only `t`, `to`, `from` and
 * `box` pass), unknown rooms and devices answer "unpaired". Delivery is synchronous, so tests are deterministic.
 *
 * Presence works like the Worker's: a device is online while it has a live socket (one that pinged within
 * [LIVENESS_MS]) and listening while that socket belongs to a running session (`listening=1`); a newer socket of a
 * device replaces the older ones (4001) without a word to the others unless what the room knows changes, but an
 * upgrade signed before the live socket's, or one outside a session that would end a running session that didn't say
 * `leave`, is refused (409 superseded); a socket that stops pinging is found by the sweep (on connects and looks, on
 * messages at most every [SWEEP_INTERVAL_MS], and with [scope] when the first live socket would go stale, like the
 * Worker's alarm), closed with 4002 and announced. Upgrades carry the phone's signed time and a nonce: more than five
 * minutes off is refused with the server's time, a nonce seen before is refused. Relaying has the Worker's budget
 * (a socket over it is closed with 4004; alerts, their ends, goodbyes and `leave` are never limited) and frame cap.
 *
 * Knobs model what the real network does: [dropSocket] (the server notices a dead network), [dropSocketSilently]
 * (nobody notices: the sweep will), [deferClientCloses] (a phone's close reaches the server only later, after its
 * next socket may have connected), [holdUpgrades] (upgrades reach the server only at [deliverUpgrades], possibly after
 * the phone gave up on them and connected again) and [devicesDelayMs].
 *
 * Every frame a phone sends must come from the thread that made this server (the test's): [offThreadSends] lists any
 * that didn't (a WebRTC callback that wasn't moved to the engine's scope).
 */
class FakeServer(private val clock: () -> Long, scope: CoroutineScope? = null) : WsFactory {
    val baseUrl = "http://fake.test"

    private class Device(val id: String, val role: Role, var name: String, val pub: String) {
        /** When its last session ended, and whether it said it was leaving first (stopped on purpose). */
        var lastSeen = 0L
        var stopped = false
        /** When it joined the room, or last paired again. */
        var pairedAt = 0L
    }
    private class Waiting(val device: PendingDevice, val claimToken: String)
    private class Room(val id: String) {
        val devices = linkedMapOf<String, Device>()
        val pending = linkedMapOf<String, Waiting>()
        val invites = mutableMapOf<String, Long>()
    }

    private val rooms = mutableMapOf<String, Room>()
    private val codes = mutableMapOf<String, Triple<String, String, Long>>()
    /** Sockets the server holds, oldest first: like the Worker, each room has its own (one Durable Object per room). */
    private val sockets = mutableListOf<FakeSocket>()
    private var nextCode = 482913
    /** While false, new WebSocket connections fail (no internet). */
    var reachable = true
    /** Every message relayed between the phones (sealed, with `from`): the traffic the real server sees. */
    val relayed = mutableListOf<String>()
    /** Every secret the server learned (from code requests): QR secrets must never show up here. */
    val secretsSeen = mutableListOf<String>()
    /** How often a phone looked at a room's devices without connecting. */
    var devicesRequests = 0
    /** Every WebSocket connection attempt, as "room/device": looks at a room must never add one. */
    val connects = mutableListOf<String>()
    /** A compromised server: changes the sealed box of relayed answers (a man in the middle). */
    var tamperAnswers = false
    /** While true, a phone's own close reaches the server only at [deliverClientCloses] (as over a slow network). */
    var deferClientCloses = false
    private val pendingCloses = mutableListOf<FakeSocket>()
    /** How long the answer to a look at a room's devices takes to arrive (it says how things stood when asked). */
    var devicesDelayMs = 0L
    /** Every presence the server sent, as "to: id online listening". */
    val presenceLog = mutableListOf<String>()
    /** While true, upgrades wait until [deliverUpgrades] (in order), as if held up on the way. */
    var holdUpgrades = false
    private val heldUpgrades = mutableListOf<FakeSocket>()
    /** Every refused upgrade, as "device: reason". */
    val refusals = mutableListOf<String>()
    /** Nonces of upgrades seen in the last ten minutes, as the Worker keeps them. */
    private val nonces = mutableMapOf<String, Long>()
    private var lastSweep = Long.MIN_VALUE / 2
    private val ownerThread = Thread.currentThread()
    /** Frames phones sent from another thread than the test's (they should never). */
    val offThreadSends = java.util.Collections.synchronizedList(mutableListOf<String>())

    init {
        // The Worker's alarm: while sockets are open, silent ones are found even when nothing else happens, at the
        // moment the first of them would count as gone.
        scope?.launch {
            while (true) {
                delay(1_000)
                val due = sockets.filter { it.open && it.closing == null }.minOfOrNull { it.aliveAt + LIVENESS_MS + 1 } ?: continue
                if (clock() >= due) sweep()
            }
        }
    }

    inner class FakeSocket(
        val roomId: String,
        val deviceId: String,
        val listening: Boolean,
        val listener: WsListener,
        /** When the phone signed the upgrade (its clock), if it said. */
        val ts: Long? = null,
    ) : WsConnection {
        /** The upgrade reached the server (it may still be refused). */
        var arrived = false
        /** Relay budget, as the Worker's token bucket. */
        var tokens = RELAY_BURST.toDouble()
        var tokensAt = clock()
        /** The server holds it (until it closes, the phone closes it, or it is replaced or found silent). */
        var open = true
        /** The phone can't reach it any more and the server hasn't noticed. */
        var silent = false
        /** Closed by the server on purpose: what it says or does afterwards changes nothing. */
        var closing: String? = null
        var bye = false
        var aliveAt = clock()
        /** The phone closed it (its close may still be on the way). */
        var closedByClient = false
        var nonce: String? = null

        override fun send(text: String): Boolean {
            if (Thread.currentThread() != ownerThread) offThreadSends += text
            if (closedByClient) return false
            if (!open || silent) return true // lost on the way
            if (text == "ping") { aliveAt = clock(); listener.onText("pong"); return true }
            relay(this, text)
            return true
        }
        override fun close(code: Int, reason: String) {
            if (closedByClient) return
            closedByClient = true
            if (!arrived) return // still on its way: the server sees it (and its end) when it arrives
            if (silent) return // the network is gone: the server never hears of it
            if (deferClientCloses) pendingCloses += this else serverSeesClose(this)
        }
    }

    /**
     * Upgrades held back by [holdUpgrades] reach the server now, in order. One whose phone closed it meanwhile is
     * accepted or refused as any other; accepted, its close follows at once (the phone tore it down).
     */
    fun deliverUpgrades() {
        val held = heldUpgrades.toList()
        heldUpgrades.clear()
        held.forEach(::arrive)
    }

    /** Delivers the phones' closes held back by [deferClientCloses]. */
    fun deliverClientCloses() {
        val closes = pendingCloses.toList()
        pendingCloses.clear()
        closes.forEach(::serverSeesClose)
    }

    // ---------- HTTP API (called directly; no HTTP in tests) ----------

    /** Thrown like [ApiException] by the real client. */
    private fun fail(status: Int, code: String): Nothing = throw ApiException(status, code, code)
    private fun unpaired(): Nothing = fail(401, "unpaired")

    val backend: SignalBackend = object : SignalBackend {
        override val baseUrl = this@FakeServer.baseUrl

        override suspend fun openInvite(roomId: String, key: DeviceKey, deviceId: String, name: String, claimToken: String): Long {
            if (!reachable) fail(503, "unreachable")
            val room = rooms.getOrPut(roomId) { Room(roomId) }
            val baby = room.devices.getOrPut(deviceId) { Device(deviceId, Role.BABY, name, key.publicKey).also { it.lastSeen = clock(); it.pairedAt = clock() } }
            if (baby.role != Role.BABY || baby.pub != key.publicKey) fail(409, "conflict")
            val exp = clock() + 600_000
            room.invites[claimToken] = exp
            return exp
        }

        override suspend fun code(invite: PairingInvite, key: DeviceKey, deviceId: String): CodeResponse {
            val room = rooms[invite.roomId] ?: unpaired()
            val exp = room.invites[invite.claimToken] ?: fail(404, "not_found")
            val secret = invite.secret.b64u()
            secretsSeen += secret
            codes.entries.firstOrNull { it.value.first == invite.roomId && it.value.second == secret }?.let {
                codes[it.key] = Triple(invite.roomId, secret, exp)
                return CodeResponse(it.key, exp)
            }
            val code = (nextCode++).toString()
            codes[code] = Triple(invite.roomId, secret, exp)
            return CodeResponse(code, exp)
        }

        override suspend fun claimCode(code: String): PairingInvite {
            val (room, secret, exp) = codes.remove(code) ?: fail(404, "not_found")
            if (exp < clock()) fail(404, "not_found")
            return PairingInvite.parse("${PairingInvite.PREFIX}$room.$secret") ?: fail(500, "bad")
        }

        override suspend fun join(invite: PairingInvite, key: DeviceKey, deviceId: String, name: String, proof: String): Long {
            val room = rooms[invite.roomId] ?: fail(404, "not_found")
            room.devices[deviceId]?.let { member ->
                // A parent that lost its pairing while the room kept it: with its own key and a live invite it leaves
                // the room and asks again like a new phone.
                val live = room.invites[invite.claimToken]
                if (member.role != Role.PARENT || member.pub != key.publicKey || live == null || live <= clock()) fail(409, "conflict")
            }
            val exp = room.invites[invite.claimToken] ?: fail(404, "not_found")
            if (exp <= clock()) fail(410, "expired")
            val returning = room.devices[deviceId] != null
            if (room.devices.values.count { it.role == Role.PARENT } - (if (returning) 1 else 0) + room.pending.size >= 5) fail(409, "room_full")
            if (room.pending.size >= 3) fail(409, "conflict")
            room.invites.remove(invite.claimToken)
            if (returning) {
                // It leaves the room as it starts to wait; its sockets are closed as unpaired.
                room.devices.remove(deviceId)
                sockets.filter { it.roomId == room.id && it.deviceId == deviceId && it.open }.forEach { serverCloses(it, 4003, "unpaired") }
                broadcastDevices(room)
            }
            codes.entries.removeAll { it.value.first == invite.roomId && it.value.second == invite.secret.b64u() }
            val until = clock() + 600_000
            room.pending[deviceId] = Waiting(PendingDevice(deviceId, name, key.publicKey, proof, until), invite.claimToken)
            sendPending(room)
            return until
        }

        override suspend fun approve(roomId: String, key: DeviceKey, deviceId: String, target: PendingDevice) {
            val room = rooms[roomId] ?: unpaired()
            if (room.devices[deviceId]?.role != Role.BABY) fail(403, "forbidden")
            expirePending(room)
            val waiting = room.pending[target.id] ?: fail(404, "not_found")
            if (waiting.device.pub != target.pub) fail(409, "conflict")
            room.pending.remove(target.id)
            room.devices[target.id] = Device(target.id, Role.PARENT, waiting.device.name, target.pub).also { it.lastSeen = clock(); it.pairedAt = clock() }
            broadcastDevices(room)
            sendPending(room)
        }

        override suspend fun removeDevice(roomId: String, key: DeviceKey, signerId: String, targetId: String) {
            val room = rooms[roomId] ?: return
            if (room.pending.remove(targetId) != null) {
                sendPending(room)
                return
            }
            val target = room.devices[targetId] ?: return
            if (target.role == Role.BABY) {
                sockets.filter { it.roomId == roomId && it.open }.forEach { serverCloses(it, 4003, "unpaired") }
                rooms.remove(room.id)
            } else {
                room.devices.remove(target.id)
                sockets.filter { it.roomId == roomId && it.deviceId == target.id && it.open }.forEach { serverCloses(it, 4003, "unpaired") }
                broadcastDevices(room)
            }
        }

        override suspend fun devices(roomId: String, key: DeviceKey, deviceId: String): DevicesResponse {
            if (!reachable) throw java.io.IOException("unreachable")
            devicesRequests++
            sweep()
            val room = rooms[roomId] ?: unpaired()
            expirePending(room)
            room.pending[deviceId]?.let { return DevicesResponse(pending = true, expiresAt = it.device.expiresAt) }
            if (deviceId !in room.devices) unpaired()
            val answer = DevicesResponse(deviceList(room), clock())
            // The answer is what the room knew when it was asked; it arrives later.
            if (devicesDelayMs > 0) delay(devicesDelayMs)
            return answer
        }

        override fun wsUrl(roomId: String, key: DeviceKey, deviceId: String, listening: Boolean) =
            wsUrlAt(roomId, deviceId, listening, clock())

        override fun learnServerTime(serverTime: Long) = Unit
    }

    private fun wsUrlAt(roomId: String, deviceId: String, listening: Boolean, ts: Long) =
        "ws://fake.test/v1/rooms/$roomId/ws?device=$deviceId&ts=$ts&nonce=${java.util.UUID.randomUUID()}&listening=${if (listening) 1 else 0}"

    /**
     * The server as one phone sees it: requests are signed with [phoneClock] (corrected by what the server said its
     * time is, like [app.plainoss.babymonitor.net.SignalApi]), so a phone whose clock is off is refused until it learned.
     */
    fun backendFor(phoneClock: () -> Long): SignalBackend = object : SignalBackend by backend {
        private var offset = 0L
        override fun wsUrl(roomId: String, key: DeviceKey, deviceId: String, listening: Boolean) =
            wsUrlAt(roomId, deviceId, listening, phoneClock() + offset)
        override fun learnServerTime(serverTime: Long) { offset = serverTime - phoneClock() }
    }

    // ---------- test controls ----------

    /** Who waits for approval in [roomId]. */
    fun pendingIn(roomId: String): List<PendingDevice> = rooms[roomId]?.pending?.values?.map { it.device }.orEmpty()

    /** Makes every waiting phone's time run out, as the Worker's alarm does. */
    fun expireWaiting() {
        rooms.values.forEach { room ->
            if (room.pending.isEmpty()) return@forEach
            room.pending.clear()
            sendPending(room)
        }
    }

    /** A phone joins [roomId] as a waiting parent without the pairing secret (the server forging one). */
    fun injectPending(roomId: String, device: PendingDevice) {
        val room = rooms[roomId] ?: return
        room.pending[device.id] = Waiting(device, "forged")
        sendPending(room)
    }

    /** Delivers [text] to [deviceId]'s socket as if the server relayed it (a replay, or a forgery). */
    fun inject(deviceId: String, text: String) {
        sockets.filter { it.deviceId == deviceId && it.open && !it.silent }.forEach { it.listener.onText(text) }
    }

    private fun expirePending(room: Room) {
        if (room.pending.values.removeAll { it.device.expiresAt <= clock() }) sendPending(room)
    }

    // ---------- WebSocket ----------

    override fun connect(url: String, listener: WsListener): WsConnection {
        val u = Url(url.replaceFirst("ws://", "http://"))
        val roomId = u.encodedPath.trim('/').split('/')[2]
        val deviceId = u.parameters["device"] ?: ""
        val listening = u.parameters["listening"] == "1"
        connects += "$roomId/$deviceId" + if (listening) "" else " (not listening)"
        val socket = FakeSocket(roomId, deviceId, listening, listener, u.parameters["ts"]?.toLongOrNull())
        socket.nonce = u.parameters["nonce"]
        if (!reachable) {
            socket.open = false
            listener.onFailure(false, "unreachable")
            return socket
        }
        socket.open = false
        if (holdUpgrades) heldUpgrades += socket else arrive(socket)
        return socket
    }

    /** An upgrade reaches the server: checked like the Worker does, then accepted (replacing older sockets) or refused. */
    private fun arrive(socket: FakeSocket) {
        socket.arrived = true
        val listener = socket.listener
        val roomId = socket.roomId
        val deviceId = socket.deviceId
        val listening = socket.listening
        val now = clock()
        fun refuse(reason: String, unpaired: Boolean = false, serverTime: Long? = null) {
            refusals += "$deviceId: $reason"
            if (!socket.closedByClient) listener.onFailure(unpaired, reason, serverTime)
        }
        val ts = socket.ts
        if (ts != null && kotlin.math.abs(now - ts) > MAX_SKEW_MS) return refuse("clock skew", serverTime = now)
        val room = rooms[roomId]
        val device = room?.devices?.get(deviceId)
        if (room == null || device == null) return refuse("unpaired", unpaired = true)
        socket.nonce?.let { nonce ->
            nonces.values.removeAll { it <= now }
            if (nonce in nonces) return refuse("nonce already used")
            nonces[nonce] = now + NONCE_TTL_MS
        }
        sweep()
        val before = presenceOf(room.id, deviceId)
        val older = sockets.filter { it.roomId == roomId && it.deviceId == deviceId && it.open }
        for (other in older.filter { live(it) }) {
            if (ts != null && other.ts != null && ts < other.ts) return refuse("superseded: a newer connection is open")
            if (!listening && other.listening && !other.bye) return refuse("superseded: the session is running")
        }
        val saidBye = older.any { it.listening && it.bye && it.closing == null }
        older.forEach { serverCloses(it, 4001, "replaced") }
        socket.open = true
        socket.aliveAt = now
        socket.tokensAt = now
        sockets += socket
        if (listening) device.stopped = false
        else if (before.second) sessionEnded(device, now, saidBye)
        expirePending(room)
        if (!socket.closedByClient) {
            listener.onOpen()
            val pending = if (device.role == Role.BABY) room.pending.values.map { it.device } else emptyList()
            send(socket, Welcome(deviceId, device.role, deviceList(room), pending, listOf(IceServer(listOf("stun:stun.cloudflare.com:3478"))), now))
        }
        // A session that ended on purpose and a new one already: the others hear of the new one (as the Worker does).
        announce(room, deviceId, if (listening && saidBye) false to false else before, true to listening)
        // The phone had given up on it: it tears the socket down as soon as it opens.
        if (socket.closedByClient) {
            if (deferClientCloses) pendingCloses += socket else serverSeesClose(socket)
        }
    }

    /** The server closes [socket] (on purpose, over its budget or frame size) and says what changed. */
    private fun serverClosesAndAnnounces(socket: FakeSocket, code: Int, reason: String) {
        serverCloses(socket, code, reason)
        ended(socket, clock())
    }

    /** The server closes [socket] on purpose: it is gone at once, and its own close later says nothing. */
    private fun serverCloses(socket: FakeSocket, code: Int, reason: String) {
        socket.closing = reason
        socket.open = false
        if (!socket.closedByClient && !socket.silent) socket.listener.onClosed(code, reason)
    }

    /** The phone's close (or a broken connection) reached the server. */
    private fun serverSeesClose(socket: FakeSocket) {
        if (!socket.open || socket.closing != null) return
        socket.open = false
        ended(socket, clock())
    }

    /** [socket] is gone (since [endedAt]): what its device still has is its other live sockets. */
    private fun ended(socket: FakeSocket, endedAt: Long) {
        val room = rooms[socket.roomId] ?: return
        val device = room.devices[socket.deviceId] ?: return
        val after = presenceOf(room.id, device.id)
        val before = true to (after.second || socket.listening)
        if (socket.listening && !after.second) sessionEnded(device, endedAt, socket.bye)
        announce(room, device.id, before, after)
    }

    private fun sessionEnded(device: Device, at: Long, bye: Boolean) {
        device.lastSeen = at
        device.stopped = bye
    }

    private fun live(socket: FakeSocket) = socket.open && socket.closing == null && clock() - socket.aliveAt <= LIVENESS_MS

    /** (online, listening) of a device from its live sockets. */
    private fun presenceOf(roomId: String, deviceId: String): Pair<Boolean, Boolean> {
        val live = sockets.filter { it.roomId == roomId && it.deviceId == deviceId && live(it) }
        return live.isNotEmpty() to live.any { it.listening }
    }

    private fun announce(room: Room, id: String, before: Pair<Boolean, Boolean>, after: Pair<Boolean, Boolean>) {
        if (before == after) return
        broadcast(room, except = id) { Presence(id, after.first, after.second) }
    }

    /** Closes the sockets that stopped pinging (4002) and tells the others, like the Worker. */
    fun sweep() {
        sockets.removeAll { !it.open && it !in pendingCloses }
        val now = clock()
        lastSweep = now
        for (socket in sockets.toList()) {
            if (!socket.open || socket.closing != null || now - socket.aliveAt <= LIVENESS_MS) continue
            serverCloses(socket, 4002, "stale")
            ended(socket, socket.aliveAt)
        }
    }

    /** Simulates the network vanishing under [deviceId]: the server notices, the phone doesn't (yet). */
    fun dropSocket(deviceId: String, notifyClient: Boolean = false) {
        val s = sockets.lastOrNull { it.deviceId == deviceId && it.open } ?: return
        s.silent = true
        serverSeesClose(s)
        if (notifyClient) s.listener.onFailure(false, "network lost")
    }

    /** The phone vanished and nobody noticed (yet): nothing goes either way, and pings stop; the sweep will find it. */
    fun dropSocketSilently(deviceId: String) {
        sockets.filter { it.deviceId == deviceId && it.open }.forEach { it.silent = true }
    }

    /** Whether [deviceId] has a live socket (in [roomId], or in any room). */
    fun isOnline(deviceId: String, roomId: String? = null) =
        sockets.any { it.deviceId == deviceId && (roomId == null || it.roomId == roomId) && live(it) }

    /** Whether [deviceId] listens (a running session's live socket) in [roomId]. */
    fun isListening(deviceId: String, roomId: String) = presenceOf(roomId, deviceId).second

    /** How many sockets of [deviceId] the server holds open in [roomId] (never more than one). */
    fun openSockets(deviceId: String, roomId: String) = sockets.count { it.deviceId == deviceId && it.roomId == roomId && it.open }

    private val relayedTypes = mapOf(
        "hello" to null, "offer" to Role.PARENT, "answer" to Role.BABY, "ice" to null, "hangup" to null, "status" to Role.BABY,
        "alert" to Role.BABY, "alert_end" to Role.BABY, "cmd" to Role.PARENT, "settings" to Role.PARENT, "bye" to null,
    )

    private fun relay(from: FakeSocket, text: String) {
        if (text.encodeToByteArray().size > MAX_FRAME_BYTES) return serverClosesAndAnnounces(from, 1009, "message too large")
        if (from.closing != null) return
        val now = clock()
        if (now - lastSweep >= SWEEP_INTERVAL_MS) sweep()
        if (!from.open) return
        val obj = runCatching { ProtocolJson.parseToJsonElement(text).jsonObject }.getOrNull()
        val t = (obj?.get("t") as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (t !in UNLIMITED_TYPES) {
            from.tokens = minOf(RELAY_BURST.toDouble(), from.tokens + (now - from.tokensAt) / 1000.0 * RELAY_PER_SECOND)
            from.tokensAt = now
            if (from.tokens < 1) return serverClosesAndAnnounces(from, 4004, "rate limited")
            from.tokens -= 1
        }
        if (obj == null || t == null) return
        val room = rooms[from.roomId] ?: return
        val sender = room.devices[from.deviceId] ?: return
        if (t == "leave") { from.bye = true; return }
        if (t !in relayedTypes) return
        relayedTypes[t]?.let { if (it != sender.role) return }
        var box = (obj["box"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
        if (tamperAnswers && t == "answer") box = box.fromB64u()!!.also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }.b64u()
        val to = (obj["to"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
        val target = room.devices[to]?.takeIf { it.role != sender.role } ?: return
        val out = JsonObject(
            mapOf("t" to JsonPrimitive(t), "from" to JsonPrimitive(sender.id), "to" to JsonPrimitive(to), "box" to JsonPrimitive(box)),
        ).toString()
        relayed += out
        sockets.filter { it.roomId == room.id && it.deviceId == target.id && it.open && !it.silent }.forEach { it.listener.onText(out) }
    }

    private fun deviceList(room: Room) = room.devices.values.map {
        val (online, listening) = presenceOf(room.id, it.id)
        DeviceInfo(
            it.id, name = it.name, role = it.role, pairedAt = it.pairedAt, online = online, listening = listening,
            lastSeen = if (listening) null else it.lastSeen, stopped = !listening && it.stopped,
        )
    }

    private fun broadcastDevices(room: Room) = broadcast(room, except = null) { Devices(deviceList(room)) }

    private fun sendPending(room: Room) {
        val baby = room.devices.values.firstOrNull { it.role == Role.BABY } ?: return
        sockets.filter { it.roomId == room.id && it.deviceId == baby.id && it.open && !it.silent }
            .forEach { send(it, PendingDevices(room.pending.values.map { w -> w.device })) }
    }

    private fun send(socket: FakeSocket, msg: Msg) = socket.listener.onText(ProtocolJson.encodeToString(Msg.serializer(), msg))

    private fun broadcast(room: Room, except: String?, msg: () -> Msg) {
        val m = msg()
        val text = ProtocolJson.encodeToString(Msg.serializer(), m)
        sockets.filter { it.roomId == room.id && it.deviceId != except && it.open && !it.silent }.forEach {
            if (m is Presence) presenceLog += "${it.deviceId}: ${m.id} ${m.online} ${m.listening}"
            it.listener.onText(text)
        }
    }

    companion object {
        /** As the Worker: a socket that didn't ping for this long is gone. */
        const val LIVENESS_MS = 30_000L
        /** As the Worker: a message wakes a sweep at most this often. */
        const val SWEEP_INTERVAL_MS = 5_000L
        const val MAX_SKEW_MS = 5 * 60_000L
        const val NONCE_TTL_MS = 10 * 60_000L
        const val RELAY_BURST = 400
        const val RELAY_PER_SECOND = 40
        const val MAX_FRAME_BYTES = 65_536
        val UNLIMITED_TYPES = setOf("leave", "alert", "alert_end", "bye")
    }
}
