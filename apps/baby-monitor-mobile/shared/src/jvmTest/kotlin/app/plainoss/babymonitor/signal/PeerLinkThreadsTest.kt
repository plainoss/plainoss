package app.plainoss.babymonitor.signal

import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.pairing.Box
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Envelope
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.protocol.Welcome
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Sends from several threads at once (an engine bug, or a platform calling back on its own thread) still give every
 * message its own counter, leaving in order: a nonce is never used twice, and the receiver drops nothing as replayed.
 */
class PeerLinkThreadsTest {
    private class Relay : WsFactory {
        val listeners = Collections.synchronizedMap(mutableMapOf<String, WsListener>())
        /** Everything the baby phone sent, in the order it went out. */
        val fromBaby = Collections.synchronizedList(mutableListOf<String>())

        override fun connect(url: String, listener: WsListener): WsConnection {
            val id = url.substringAfterLast('/')
            listeners[id] = listener
            listener.onOpen()
            val devices = listOf(DeviceInfo("baby", role = Role.BABY, online = true, listening = true), DeviceInfo("parent", role = Role.PARENT, online = true, listening = true))
            listener.onText(Codec.encode(Welcome(id, if (id == "baby") Role.BABY else Role.PARENT, devices)))
            (listeners.keys - id).forEach { listeners[it]?.onText(Codec.encode(Presence(id, true, true))) }
            return object : WsConnection {
                override fun send(text: String): Boolean {
                    if (text == SignalClient.PING) { listener.onText(SignalClient.PONG); return true }
                    val env = Codec.decodeFrame(text) as? Envelope ?: return true
                    val out = """{"t":"${env.t}","from":"$id","to":"${env.to}","box":"${env.box}"}"""
                    if (id == "baby") fromBaby += out
                    listeners[env.to]?.onText(out)
                    return true
                }
                override fun close(code: Int, reason: String) = Unit
            }
        }
    }

    @Test
    fun sendsFromManyThreadsNeverShareACounter() = runTest {
        val relay = Relay()
        val key = Crypto.randomBytes(32)
        fun link(id: String, role: Role, other: String) = PeerLink(
            backgroundScope, SignalClient(backgroundScope, relay, { "ws://x/$id" }, { testScheduler.currentTime }), role,
        ) { if (it == other) key else null }
        val baby = link("baby", Role.BABY, "parent")
        val parent = link("parent", Role.PARENT, "baby")
        baby.start()
        runCurrent()
        parent.start()
        runCurrent()
        assertTrue(baby.isReady("parent"))
        relay.fromBaby.clear()

        val threads = (1..8).map { t -> thread { repeat(500) { baby.send("parent", Status(level = t / 10f)) } } }
        threads.forEach { it.join() }

        val counters = relay.fromBaby.map { Box.parse((Codec.decodeFrame(it) as Envelope).box)!!.counter }
        assertEquals(4_000, counters.size)
        assertEquals(counters.size, counters.toSet().size, "a counter (part of the nonce) used twice")
        assertEquals(counters.sorted(), counters, "counters left out of order")
    }
}
