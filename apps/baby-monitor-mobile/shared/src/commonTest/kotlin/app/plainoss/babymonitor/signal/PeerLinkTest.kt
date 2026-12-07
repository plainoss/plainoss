package app.plainoss.babymonitor.signal

import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.pairing.Box
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Envelope
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.protocol.Welcome
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The sealed channel against a server that does what a hostile one could: record and replay, reorder, change, relabel
 * and lie about who is online. It can always drop messages; it must never get one accepted twice, late, or changed.
 */
class PeerLinkTest {
    /** A relay for one baby and one parent phone that records every frame it passes on. */
    private class Hub : WsFactory {
        inner class Sock(val id: String, val listener: WsListener) : WsConnection {
            var open = true
            override fun send(text: String): Boolean {
                if (!open) return false
                if (text == SignalClient.PING) listener.onText(SignalClient.PONG) else relay(id, text)
                return true
            }
            override fun close(code: Int, reason: String) {
                if (!open) return
                open = false
                others(id).forEach { it.listener.onText(Codec.encode(Presence(id, false, false))) }
            }
        }

        private val roles = mapOf(BABY to Role.BABY, PARENT to Role.PARENT)
        private val socks = mutableMapOf<String, Sock>()
        /** Every relayed frame, as (receiver, text), in order. */
        val relayed = mutableListOf<Pair<String, String>>()
        /** While true, relayed frames are recorded but not delivered. */
        var hold = false

        private fun others(id: String) = socks.values.filter { it.id != id && it.open }

        override fun connect(url: String, listener: WsListener): WsConnection {
            val id = url.substringAfterLast('/')
            val sock = Sock(id, listener)
            socks[id] = sock
            listener.onOpen()
            val devices = roles.map { val on = socks[it.key]?.open == true; DeviceInfo(it.key, role = it.value, online = on, listening = on) }
            listener.onText(Codec.encode(Welcome(id, roles.getValue(id), devices)))
            others(id).forEach { it.listener.onText(Codec.encode(Presence(id, true, true))) }
            return sock
        }

        private fun relay(from: String, text: String) {
            val env = Codec.decodeFrame(text) as? Envelope ?: return
            val to = env.to ?: return
            val out = """{"t":"${env.t}","from":"$from","to":"$to","box":"${env.box}"}"""
            relayed += to to out
            if (!hold) deliver(to, out)
        }

        fun deliver(to: String, text: String) {
            socks[to]?.takeIf { it.open }?.listener?.onText(text)
        }

        /** The frames relayed to [to] so far, of type [t] if given. */
        fun framesTo(to: String, t: String? = null) =
            relayed.filter { it.first == to }.map { it.second }.filter { t == null || (Codec.decodeFrame(it) as Envelope).t == t }

        /** The connection breaks under [id]; its client connects again. */
        fun drop(id: String) {
            val sock = socks[id] ?: return
            sock.open = false
            sock.listener.onClosed(1006, "")
        }
    }

    private class Phone(val link: PeerLink) {
        val got = mutableListOf<Msg>()
        val ready = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        /** What the other phone sent it (the server's own messages left out). */
        val fromPeer get() = got.filter { it.from != null }
    }

    private val key = Crypto.randomBytes(32)

    private fun TestScope.phone(hub: Hub, id: String, pairKey: ByteArray = key): Phone {
        val peer = if (id == BABY) PARENT else BABY
        val client = SignalClient(backgroundScope, hub, { "ws://x/$id" }, { testScheduler.currentTime })
        val phone = Phone(PeerLink(backgroundScope, client, if (id == BABY) Role.BABY else Role.PARENT) { if (it == peer) pairKey else null })
        val now = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(now) { phone.link.messages.collect { phone.got += it } }
        backgroundScope.launch(now) { phone.link.ready.collect { phone.ready += it } }
        backgroundScope.launch(now) { phone.link.rejected.collect { phone.rejected += it } }
        phone.link.start()
        runCurrent()
        return phone
    }

    private fun TestScope.pair(hub: Hub): Pair<Phone, Phone> {
        val baby = phone(hub, BABY)
        val parent = phone(hub, PARENT)
        assertTrue(baby.link.isReady(PARENT) && parent.link.isReady(BABY), "the channel opens both ways")
        return baby to parent
    }

    private fun stop(on: Boolean) = Command(Command.STOP, on)

    @Test
    fun opensWithHellosAndDeliversBothWays() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        assertEquals(listOf(PARENT), baby.ready)
        assertEquals(listOf(BABY), parent.ready)
        // Both greet at once here (one on its welcome, one on the other's presence), and each answers the other's.
        assertEquals(4, hub.relayed.size)
        assertTrue(hub.relayed.all { (Codec.decodeFrame(it.second) as Envelope).t == "hello" })
        assertTrue(parent.link.send(BABY, stop(true)))
        assertTrue(baby.link.send(PARENT, Status(level = 0.5f)))
        runCurrent()
        assertEquals(listOf<Msg>(stop(true).copy(from = PARENT)), baby.fromPeer)
        assertEquals(listOf<Msg>(Status(level = 0.5f, from = BABY)), parent.fromPeer)
        assertTrue(hub.relayed.none { "stop_session" in it.second || "level" in it.second }, "nothing readable passes the server")
    }

    @Test
    fun nothingGoesOutBeforeTheChannelIsOpen() = runTest {
        val hub = Hub()
        val parent = phone(hub, PARENT)
        assertFalse(parent.link.send(BABY, stop(true)), "the baby phone isn't there")
        assertFalse(parent.link.send("stranger", stop(true)), "not paired with it")
        assertTrue(hub.relayed.isEmpty())
    }

    @Test
    fun aMessageIsAcceptedOnce() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        parent.link.send(BABY, stop(true))
        runCurrent()
        val frame = hub.framesTo(BABY, "cmd").single()
        repeat(3) { hub.deliver(BABY, frame) }
        runCurrent()
        assertEquals(1, baby.fromPeer.size)
        assertTrue(baby.rejected.isEmpty(), "a replay is dropped quietly")
    }

    @Test
    fun messagesOutOfOrderAreDroppedNotAcceptedLate() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        hub.hold = true
        parent.link.send(BABY, stop(true))
        parent.link.send(BABY, stop(false))
        val (first, second) = hub.framesTo(BABY, "cmd")
        hub.deliver(BABY, second)
        hub.deliver(BABY, first)
        runCurrent()
        assertEquals(listOf<Msg>(stop(false).copy(from = PARENT)), baby.fromPeer, "the held-back older one can't overtake")
    }

    @Test
    fun aChangedOrRelabelledBoxIsRejected() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        hub.hold = true
        parent.link.send(BABY, stop(true))
        val env = Codec.decodeFrame(hub.framesTo(BABY, "cmd").single()) as Envelope
        val bytes = env.box.fromB64u()!!
        fun frame(t: String, box: ByteArray) = """{"t":"$t","from":"$PARENT","to":"$BABY","box":"${box.b64u()}"}"""
        // The ciphertext, the tag, the counter, the type: each alone is enough.
        for (i in listOf(bytes.size - 20, bytes.size - 1, 28)) {
            hub.deliver(BABY, frame("cmd", bytes.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }))
        }
        hub.deliver(BABY, frame("settings", bytes))
        runCurrent()
        assertTrue(baby.fromPeer.isEmpty())
        assertEquals(4, baby.rejected.size)
        // The untouched one still opens afterwards: a forgery uses up nothing.
        hub.deliver(BABY, frame("cmd", bytes))
        runCurrent()
        assertEquals(1, baby.fromPeer.size)
    }

    @Test
    fun aPhoneWithAnotherKeyGetsNowhere() = runTest {
        val hub = Hub()
        val baby = phone(hub, BABY)
        val stranger = phone(hub, PARENT, pairKey = Crypto.randomBytes(32))
        assertFalse(baby.link.isReady(PARENT))
        assertFalse(stranger.link.isReady(BABY))
        assertTrue(baby.rejected.isNotEmpty() && stranger.rejected.isNotEmpty())
        assertTrue(baby.fromPeer.isEmpty() && stranger.fromPeer.isEmpty())
    }

    @Test
    fun recordingsAreWorthlessAfterTheReceiverReconnects() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        parent.link.send(BABY, stop(true))
        runCurrent()
        val recorded = hub.framesTo(BABY)
        hub.drop(BABY)
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(baby.link.isReady(PARENT), "back, with a new channel")
        baby.got.clear()
        recorded.forEach { hub.deliver(BABY, it) }
        runCurrent()
        assertTrue(baby.fromPeer.isEmpty(), "bound to the old channel")
        assertTrue(baby.rejected.isEmpty(), "stale, not forged")
        // The channel still works.
        parent.link.send(BABY, stop(false))
        runCurrent()
        assertEquals(listOf<Msg>(stop(false).copy(from = PARENT)), baby.fromPeer)
    }

    @Test
    fun aServerLyingAboutPresenceCannotReplayIntoTheNewChannel() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        parent.link.send(BABY, stop(true))
        runCurrent()
        val recorded = hub.framesTo(BABY)
        // "The parent went away and came back": the baby phone opens a new channel, with a new nonce. The parent
        // never hears of it, and everything it ever sent is played back.
        hub.hold = true
        hub.deliver(BABY, Codec.encode(Presence(PARENT, false, false)))
        hub.deliver(BABY, Codec.encode(Presence(PARENT, true, true)))
        baby.got.clear()
        baby.ready.clear()
        repeat(2) { recorded.forEach { hub.deliver(BABY, it) } }
        runCurrent()
        assertTrue(baby.fromPeer.isEmpty(), "the recorded stop isn't carried out again")
        assertFalse(baby.link.isReady(PARENT), "recorded hellos open nothing")
        assertTrue(baby.ready.isEmpty())
    }

    @Test
    fun aRecordedHelloNeitherReopensNorBreaksAnOpenChannel() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        val hellos = hub.framesTo(BABY, "hello")
        // An earlier session of the parent, recorded too: another sending epoch.
        parent.link.stop(sayBye = false)
        runCurrent()
        val again = phone(hub, PARENT)
        assertTrue(baby.link.isReady(PARENT) && again.link.isReady(BABY))
        baby.ready.clear()
        hellos.forEach { hub.deliver(BABY, it) }
        runCurrent()
        assertTrue(baby.ready.isEmpty())
        again.link.send(BABY, stop(true))
        runCurrent()
        assertEquals(listOf<Msg>(stop(true).copy(from = PARENT)), baby.fromPeer, "the real phone is still heard")
    }

    @Test
    fun aRestartedPhoneIsHeardAndItsOldSessionIsNot() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        hub.hold = true
        parent.link.send(BABY, stop(true)) // sent, never delivered
        val late = hub.framesTo(BABY, "cmd").single()
        hub.hold = false
        // The parent app restarts and takes over its connection: the baby phone sees no presence change at all.
        val again = phone(hub, PARENT)
        assertTrue(again.link.isReady(BABY))
        again.link.send(BABY, stop(false))
        runCurrent()
        hub.deliver(BABY, late)
        runCurrent()
        assertEquals(listOf<Msg>(stop(false).copy(from = PARENT)), baby.fromPeer, "the old session's message can't come back")
    }

    @Test
    fun noNonceIsEverUsedTwiceAcrossReconnects() = runTest {
        val hub = Hub()
        val (baby, parent) = pair(hub)
        repeat(3) {
            repeat(5) { baby.link.send(PARENT, Status(level = it / 10f)) }
            hub.drop(BABY)
            advanceTimeBy(20_000)
            runCurrent()
            assertTrue(baby.link.isReady(PARENT))
        }
        val nonces = hub.framesTo(PARENT).map { Box.parse((Codec.decodeFrame(it) as Envelope).box)!! }.map { it.epoch.b64u() to it.counter }
        assertTrue(nonces.size > 20)
        assertEquals(nonces.size, nonces.toSet().size)
        assertEquals(1, nonces.map { it.first }.toSet().size, "one epoch per session, the counter goes on")
        assertEquals(nonces.map { it.second }.sorted(), nonces.map { it.second })
        parent.link.send(BABY, Bye())
    }

    private companion object {
        const val BABY = "baby"
        const val PARENT = "parent"
    }
}
