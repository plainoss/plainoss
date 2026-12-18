package app.plainoss.babymonitor.signal

import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.SpinLock
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.constantTimeEquals
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.pairing.Box
import app.plainoss.babymonitor.pairing.BoxKeys
import app.plainoss.babymonitor.pairing.Direction
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Envelope
import app.plainoss.babymonitor.protocol.Hello
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Welcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * End-to-end sealed messaging with the paired phones over a [SignalClient]: every relayed message is encrypted and
 * authenticated under the pair key ([Box]); the server only sees its type and addressing.
 *
 * Freshness: for each peer this phone picks a random receive nonce (`rx`) whenever it opens that peer's channel
 * (this phone connected, or the peer came online) and sends it in a `hello`. The peer binds every message for this
 * phone to that nonce, so nothing recorded before the channel opened can be replayed into it; within a channel each
 * sender's messages carry a counter that must grow. The `hello`s themselves are a three-step handshake: only one
 * that acknowledges this phone's current nonce is believed, so a recorded `hello` changes nothing either. A peer is
 * [isReady] once such a `hello` arrived; [ready] says so, which is when engines (re)send their state.
 *
 * Unsealed or forged relayed messages are dropped; [rejected] reports a peer whose box was bound to this phone's
 * current nonce but didn't authenticate (someone without the pair key, or a tampering server).
 *
 * Engines call it from their own scope, but its state (the channels, and the sending counter that is part of every
 * cipher nonce) is guarded by a lock anyway: a call from another thread (a WebRTC callback) can never reuse a nonce
 * or send counters out of order.
 */
class PeerLink(
    private val scope: CoroutineScope,
    val client: SignalClient,
    /** Which side this phone is: the baby talks to parents, a parent to its baby phone. */
    role: Role,
    /** The pair key shared with a peer, or null for a device this phone isn't paired with. */
    private val pairKey: (peerId: String) -> ByteArray?,
) {
    /** One peer's channel. A new one (with a new [myRx]) replaces it whenever the channel opens again. */
    private class Peer(val send: BoxKeys, val receive: BoxKeys) {
        /** This phone's receive nonce for this channel: what the peer's messages must be bound to. */
        val myRx: ByteArray = Crypto.randomBytes(Box.RX_BYTES)
        /** The peer's receive nonce, from its acknowledged hello: messages to it are bound to this. Null until then. */
        var rx: ByteArray? = null
        /** The peer's nonce this phone last acknowledged in a hello of its own. */
        var acked: ByteArray? = null
        /** The peer's sending epoch and its last counter in it. */
        var epoch: ByteArray? = null
        var counter = -1L
        /** The peer's epochs seen on this channel; one it left behind coming back is a replay. */
        val seenEpochs = mutableListOf<ByteArray>()
    }

    private val sendDirection = if (role == Role.BABY) Direction.BABY_TO_PARENT else Direction.PARENT_TO_BABY
    private val receiveDirection = if (role == Role.BABY) Direction.PARENT_TO_BABY else Direction.BABY_TO_PARENT
    private val otherRole = if (role == Role.BABY) Role.PARENT else Role.BABY

    private val lock = SpinLock()
    /** Guarded by [lock], as is [counter]. */
    private val peers = mutableMapOf<String, Peer>()
    /**
     * This phone's sending epoch (random per link) and counter: together the ChaCha20 nonce, so no two messages of
     * this phone ever share one under a key, across reconnects (the counter goes on) and restarts (a new epoch).
     */
    private val epoch = Crypto.randomBytes(Box.EPOCH_BYTES)
    private var counter = 0L

    /** Suspends (rather than drops) when a collector falls behind: an alert must never be lost to a full buffer. */
    private val _messages = MutableSharedFlow<Msg>(extraBufferCapacity = 256)
    /** The server's messages and the peers' opened messages (with `from` set), in arrival order. */
    val messages: SharedFlow<Msg> = _messages.asSharedFlow()

    private val _ready = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** A peer's channel is (again) open: send it what it should know. */
    val ready: SharedFlow<String> = _ready.asSharedFlow()

    private val _rejected = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** A peer's message failed authentication. */
    val rejected: SharedFlow<String> = _rejected.asSharedFlow()

    private var job: Job? = null

    fun start() {
        job = scope.launch {
            client.frames.collect { frame ->
                when (frame) {
                    is Envelope -> onEnvelope(frame)
                    is Msg -> onServer(frame)
                }
            }
        }
        client.start()
    }

    fun isReady(peerId: String): Boolean = lock.withLock { peers[peerId]?.rx != null }

    /** The peers whose channel is open. */
    val readyPeers: List<String> get() = lock.withLock { peers.filterValues { it.rx != null }.keys.toList() }

    /** Seals [msg] for [peerId]. Returns false when its channel isn't open or this phone is offline. */
    fun send(peerId: String, msg: Msg): Boolean = lock.withLock {
        val peer = peers[peerId] ?: return@withLock false
        val rx = peer.rx ?: return@withLock false
        seal(peerId, peer, rx, msg)
    }

    /** Notifies the server of an alert for an offline/backgrounded parent so it can wake it via APNs. */
    fun sendAlertPushHint(peerId: String): Boolean =
        client.sendRaw(Codec.encodeEnvelope(Envelope("alert", "", to = peerId)))

    /** Asks the server to sweep stale sockets when a peer's status is overdue. */
    fun checkPeer(): Boolean = client.sendRaw(CHECK)

    /** Forgets a peer's channel and keys (it was unpaired; paired again, it has a new key). */
    fun forget(peerId: String) {
        lock.withLock { peers.remove(peerId) }
    }

    /**
     * Ends the link: with [sayBye], a sealed goodbye to every open peer and a `leave` for the server (so the room
     * shows this phone as stopped on purpose), then closes.
     */
    fun stop(sayBye: Boolean) {
        if (sayBye) {
            readyPeers.forEach { send(it, Bye()) }
            client.sendRaw(LEAVE)
        }
        client.stop()
        job?.cancel()
        job = null
    }

    private suspend fun onServer(msg: Msg) {
        lock.withLock {
            when (msg) {
                is Welcome -> {
                    // A new connection: every channel opens again, with new nonces.
                    peers.clear()
                    msg.devices.filter { it.role == otherRole && reachable(it.online, it.listening) }.forEach { open(it.id) }
                }
                is Presence -> if (reachable(msg.online, msg.listening)) open(msg.id) else peers.remove(msg.id)
                else -> Unit
            }
        }
        _messages.emit(msg)
    }

    /**
     * Whether a peer can talk on its socket: a parent talks only to a baby phone that listens (its pairing screen's
     * socket has no channel); the baby phone talks to any connected parent (one stopping it connects without a session).
     */
    private fun reachable(online: Boolean, listening: Boolean): Boolean = if (otherRole == Role.BABY) listening else online

    /** Opens [peerId]'s channel anew: a new receive nonce for it, sent in a hello. */
    private fun open(peerId: String) {
        peers.remove(peerId)
        val peer = peer(peerId) ?: return
        hello(peerId, peer)
    }

    /** Sends this phone's receive nonce to the peer, acknowledging the peer's as far as it is known. */
    private fun hello(peerId: String, peer: Peer, ack: ByteArray? = null) {
        peer.acked = ack
        seal(peerId, peer, NO_RX, Hello(peer.myRx.b64u(), ack?.b64u()))
    }

    private fun peer(peerId: String): Peer? {
        peers[peerId]?.let { return it }
        val key = pairKey(peerId) ?: return null
        return Peer(BoxKeys.derive(key, sendDirection), BoxKeys.derive(key, receiveDirection)).also { peers[peerId] = it }
    }

    /** Under [lock]: the counter goes up and the message goes out in one step, so counters leave in order. */
    private fun seal(peerId: String, peer: Peer, rx: ByteArray, msg: Msg): Boolean {
        // The counter is part of the cipher's nonce and must never wrap (four billion messages: years of traffic).
        if (counter >= Box.MAX_COUNTER) return false
        val t = Codec.typeOf(msg)
        val box = Box.seal(peer.send, t, rx, epoch, ++counter, Codec.encode(msg).encodeToByteArray())
        return client.sendRaw(Codec.encodeEnvelope(Envelope(t, box, to = peerId)))
    }

    /** What an envelope comes to, decided under [lock] and announced outside it. */
    private sealed interface Opened {
        data class Message(val msg: Msg) : Opened
        data class Ready(val peerId: String) : Opened
        data class Rejected(val peerId: String) : Opened
    }

    private suspend fun onEnvelope(env: Envelope) {
        when (val opened = lock.withLock { openEnvelope(env) }) {
            is Opened.Message -> _messages.emit(opened.msg)
            is Opened.Ready -> _ready.emit(opened.peerId)
            is Opened.Rejected -> _rejected.emit(opened.peerId)
            null -> Unit
        }
    }

    private fun openEnvelope(env: Envelope): Opened? {
        val from = env.from ?: return null
        val parsed = Box.parse(env.box) ?: return null
        val peer = peer(from) ?: return null
        val isHello = env.t == HELLO
        // Bound to an earlier channel of this phone: stale, not an attack.
        if (!constantTimeEquals(parsed.rx, if (isHello) NO_RX else peer.myRx)) return null
        val plain = Box.open(peer.receive, env.t, parsed) ?: return Opened.Rejected(from)
        val msg = Codec.decode(plain.decodeToString(), from) ?: return null
        if (Codec.typeOf(msg) != env.t) return null
        if (msg is Hello) return if (onHello(from, peer, parsed, msg)) Opened.Ready(from) else null
        // Nothing but a hello counts before the channel is open (the sender couldn't know this phone's nonce).
        if (peer.rx == null || !inOrder(peer, parsed)) return null
        return Opened.Message(msg)
    }

    /**
     * A hello that acknowledges this channel's nonce was made for it just now: its nonce is the peer's current one.
     * Any other (the peer's first, or a recording) proves nothing and only gets a hello back that asks for one.
     * Returns whether the channel opened with it.
     */
    private fun onHello(from: String, peer: Peer, parsed: Box.Parsed, hello: Hello): Boolean {
        val rx = hello.rx.fromB64u()?.takeIf { it.size == Box.RX_BYTES } ?: return false
        val current = hello.ack?.fromB64u()?.let { constantTimeEquals(it, peer.myRx) } == true
        if (current && !inOrder(peer, parsed)) return false
        val opened = current && peer.rx?.contentEquals(rx) != true
        if (current) peer.rx = rx
        if (!current || peer.acked?.contentEquals(rx) != true) hello(from, peer, ack = rx)
        return opened
    }

    /** A counter that grows within the sender's epoch; an epoch already left behind never comes back. */
    private fun inOrder(peer: Peer, p: Box.Parsed): Boolean {
        val current = peer.epoch
        if (current != null && current.contentEquals(p.epoch)) {
            if (p.counter <= peer.counter) return false
        } else {
            if (peer.seenEpochs.any { it.contentEquals(p.epoch) }) return false
            peer.seenEpochs += p.epoch
            peer.epoch = p.epoch
        }
        peer.counter = p.counter
        return true
    }

    companion object {
        private const val HELLO = "hello"
        private val NO_RX = ByteArray(Box.RX_BYTES)
        /** Tells the server this phone is stopping on purpose (not relayed). */
        const val LEAVE = """{"t":"leave"}"""
        /** Asks the server to sweep stale sockets on demand (not relayed). */
        const val CHECK = """{"t":"check"}"""
    }
}
