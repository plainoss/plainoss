package app.plainoss.babymonitor

import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.protocol.Welcome
import app.plainoss.babymonitor.signal.ConnState
import app.plainoss.babymonitor.signal.SignalClient
import app.plainoss.babymonitor.signal.SignalTiming
import app.plainoss.babymonitor.signal.WsConnection
import app.plainoss.babymonitor.signal.WsFactory
import app.plainoss.babymonitor.signal.WsListener
import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignalClientTest {
    /** A scripted server: each connect gets the next behaviour. */
    private class Script : WsFactory {
        val attempts = mutableListOf<String>()
        val sent = mutableListOf<String>()
        var behaviour: (WsListener) -> Unit = { it.onOpen(); it.onText(welcome()) }
        var listener: WsListener? = null
        var answerPings = true

        override fun connect(url: String, listener: WsListener): WsConnection {
            attempts += url
            this.listener = listener
            behaviour(listener)
            return object : WsConnection {
                override fun send(text: String): Boolean {
                    sent += text
                    if (text == SignalClient.PING && answerPings) listener.onText(SignalClient.PONG)
                    return true
                }
                override fun close(code: Int, reason: String) = Unit
            }
        }

        fun welcome() = Codec.encode(Welcome("me", Role.PARENT))
    }

    private fun TestScope.client(script: Script, onServerTime: (Long) -> Unit = {}) = SignalClient(
        backgroundScope, script, { "ws://x/${script.attempts.size}" }, { testScheduler.currentTime },
        SignalTiming(), Random(1), onServerTime,
    )

    @Test
    fun connectsAndDeliversMessages() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        assertIs<ConnState.Connected>(c.state.value)
        script.listener!!.onText(Codec.encode(Status(level = 0.3f)))
        runCurrent()
        assertTrue(c.sendRaw("{}"))
    }

    @Test
    fun sendsHeartbeatsAndGivesASilentSocketUpAfterMissedPong() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        advanceTimeBy(15_500)
        assertEquals(1, script.sent.count { it == SignalClient.PING }, "pings every 15 s")
        // The path dies silently (TCP doesn't notice): nothing comes back any more.
        script.answerPings = false
        val diedAt = currentTime
        advanceTimeBy(24_000)
        assertEquals(1, script.attempts.size, "not before silenceTimeoutMs (25 s) elapses")
        advanceTimeBy(2_000)
        assertTrue(script.attempts.size >= 2, "reconnected about 25 s after the last answer")
        assertTrue(currentTime - diedAt <= 26_000)
    }

    @Test
    fun pingsFlowEmitsOnEachHeartbeatTick() = runTest {
        val script = Script()
        val c = client(script)
        var ticks = 0
        backgroundScope.launch { c.pings.collect { ticks++ } }
        c.start()
        runCurrent()
        advanceTimeBy(46_000)
        assertEquals(3, ticks)
    }

    @Test
    fun pingsGoOutOnTimeWhileMessagesKeepArriving() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        // The baby phone is noisy: a status every half second. The server only counts pings as signs of life.
        repeat(70) {
            advanceTimeBy(500)
            script.listener!!.onText(Codec.encode(Status(level = 0.5f)))
        }
        assertTrue(script.sent.count { it == SignalClient.PING } >= 2, "pings: ${script.sent.count { it == SignalClient.PING }}")
    }

    @Test
    fun aNetworkChangeMakesTheSocketProveItselfWithinSeconds() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        advanceTimeBy(3_000)
        // The phone moved from Wi-Fi to mobile data: the old socket looks open but goes nowhere.
        script.answerPings = false
        c.nudge()
        runCurrent()
        assertEquals(SignalClient.PING, script.sent.last(), "a ping right away")
        advanceTimeBy(5_100)
        assertEquals(2, script.attempts.size, "replaced at once after 5 s without an answer, no backoff")
        // A socket that answers stays.
        script.answerPings = true
        runCurrent()
        assertIs<ConnState.Connected>(c.state.value)
        c.nudge()
        advanceTimeBy(10_000)
        assertEquals(2, script.attempts.size)
    }

    @Test
    fun aRefusedClockLearnsTheServersTimeAndTriesAgainAtOnce() = runTest {
        val script = Script()
        var first = true
        script.behaviour = { l -> if (first) { first = false; l.onFailure(false, "skew", serverTime = 42_000L) } else { l.onOpen(); l.onText(script.welcome()) } }
        val learned = mutableListOf<Long>()
        val c = client(script) { learned += it }
        c.start()
        runCurrent()
        assertEquals(listOf(42_000L), learned)
        assertIs<ConnState.Connected>(c.state.value, "the second attempt went without waiting")
    }

    @Test
    fun framesAreNeverDroppedForASlowCollector() = runTest {
        val script = Script()
        val c = client(script)
        val got = mutableListOf<app.plainoss.babymonitor.protocol.Frame>()
        backgroundScope.launch { c.frames.collect { got += it; kotlinx.coroutines.delay(10) } }
        c.start()
        runCurrent()
        repeat(500) { script.listener!!.onText(Codec.encode(Presence("p$it", online = true, listening = true))) }
        advanceTimeBy(20_000)
        // The welcome, then every message, in order: an alert in such a burst must not be the one that falls out.
        assertEquals(501, got.size)
        assertEquals("p499", (got.last() as Presence).id)
    }

    @Test
    fun backsOffBetweenFailedAttempts() = runTest {
        val script = Script()
        script.behaviour = { it.onFailure(false, "refused") }
        val c = client(script)
        c.start()
        runCurrent()
        val first = assertIs<ConnState.Waiting>(c.state.value)
        assertTrue(first.retryInMs in 400..600)
        advanceTimeBy(60_000)
        // 0.5 + 1 + 2 + 4 + 8 + 15 + 15 + 15 ≈ 60 s: about 8 attempts, not hundreds.
        assertTrue(script.attempts.size in 6..10, "attempts=${script.attempts.size}")
        // A network change skips the wait.
        val before = script.attempts.size
        c.nudge()
        runCurrent()
        assertEquals(before + 1, script.attempts.size)
    }

    @Test
    fun unpairedOnlyWhenTheServerSaysSoTwiceInARow() = runTest {
        val script = Script()
        script.behaviour = { it.onFailure(true, "unpaired") }
        val c = client(script)
        c.start()
        runCurrent()
        assertEquals(ConnState.Unpaired, c.state.value)
        assertEquals(2, script.attempts.size, "confirmed with a second attempt")
        advanceTimeBy(60_000)
        assertEquals(2, script.attempts.size)
    }

    @Test
    fun oneRefusalFollowedByAWelcomeIsNotUnpaired() = runTest {
        val script = Script()
        var refused = false
        script.behaviour = { l -> if (!refused) { refused = true; l.onFailure(true, "unpaired") } else { l.onOpen(); l.onText(script.welcome()) } }
        val c = client(script)
        c.start()
        runCurrent()
        assertIs<ConnState.Connected>(c.state.value)
    }

    @Test
    fun anErrorStatusInAnExceptionIsNeverReadAsUnpaired() = runTest {
        val script = Script()
        script.behaviour = { it.onFailure(false, "Expected status 101 but was 404 Not Found") }
        val c = client(script)
        c.start()
        advanceTimeBy(30_000)
        assertIs<ConnState.Waiting>(c.state.value)
    }

    @Test
    fun unpairedByTheServerStops() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        // After 4003 the next attempt is refused too: confirmed.
        script.behaviour = { it.onFailure(true, "unpaired") }
        script.listener!!.onClosed(4003, "bye")
        runCurrent()
        assertEquals(ConnState.Unpaired, c.state.value)
    }

    @Test
    fun replacedIsNeverTheEndButEachReplacementWaitsLonger() = runTest {
        val script = Script()
        val c = client(script)
        c.start()
        runCurrent()
        script.listener!!.onClosed(4001, "replaced")
        runCurrent()
        val waiting = assertIs<ConnState.Waiting>(c.state.value)
        assertEquals("replaced", waiting.reason)
        assertTrue(waiting.retryInMs >= 1_500, "not at once: ${waiting.retryInMs}")
        advanceTimeBy(waiting.retryInMs + 10)
        assertIs<ConnState.Connected>(c.state.value, "back, not silently dead")
        // Replaced again and again (two copies of one phone): the waits grow.
        script.listener!!.onClosed(4001, "replaced")
        runCurrent()
        val second = assertIs<ConnState.Waiting>(c.state.value)
        assertTrue(second.retryInMs > waiting.retryInMs, "${second.retryInMs} after ${waiting.retryInMs}")
    }

    @Test
    fun cannotSendWhileOffline() = runTest {
        val script = Script()
        script.behaviour = { it.onFailure(false, "offline") }
        val c = client(script)
        c.start()
        runCurrent()
        assertEquals(false, c.sendRaw("{}"))
    }
}

class PairingTest {
    @Test
    fun qrPayloadRoundTripsAndRejectsJunk() {
        val invite = PairingInvite.create(Crypto.randomBytes(16).b64u())
        assertEquals(invite, PairingInvite.parse(invite.payload()))
        assertEquals(invite, PairingInvite.parse(invite.link()))
        assertEquals(invite, PairingInvite.parse("  " + invite.link() + "\n"))
        assertNull(PairingInvite.parse("https://example.com"))
        assertNull(PairingInvite.parse("bm1:short.secret"))
        assertNull(PairingInvite.parse("WIFI:S:home;T:WPA;P:secret;;"))
    }

    @Test
    fun codesAreNormalisedAndFormatted() {
        assertEquals("482913", Pairing.normaliseCode(" 482 913 "))
        assertEquals("482913", Pairing.normaliseCode("482-9134"))
        assertEquals("482 913", Pairing.formatCode("482913"))
    }

    @Test
    fun joinProofsBindTheKeyTheDeviceAndItsPublicKey() {
        val key = Crypto.randomBytes(32)
        val room = Crypto.randomBytes(16).b64u()
        val proof = Pairing.joinProof(key, room, "dev", "pub")
        assertTrue(Pairing.verifyJoinProof(key, room, "dev", "pub", proof))
        assertEquals(false, Pairing.verifyJoinProof(Crypto.randomBytes(32), room, "dev", "pub", proof), "other key")
        assertEquals(false, Pairing.verifyJoinProof(key, room, "other", "pub", proof), "other device")
        assertEquals(false, Pairing.verifyJoinProof(key, room, "dev", "other", proof), "other public key")
        assertEquals(false, Pairing.verifyJoinProof(key, room, "dev", "pub", "junk!"))
    }

    @Test
    fun theCheckNumberIsFourDigitsOfTheProof() {
        val numbers = (1..200).map { Pairing.checkNumber("proof$it") }
        assertTrue(numbers.all { it.length == 4 && it.all(Char::isDigit) })
        assertTrue(numbers.toSet().size > 150, "spread over the range")
        assertEquals(Pairing.checkNumber("proof1"), Pairing.checkNumber("proof1"))
        assertEquals(firstFourBytesMod10000("bm-check-v1|abc"), Pairing.checkNumber("abc"))
    }

    /** The check number worked out the long way, from the hash's first four bytes. */
    private fun firstFourBytesMod10000(text: String): String {
        val h = Crypto.sha256(text.encodeToByteArray())
        var n = 0L
        for (i in 0 until 4) n = (n shl 8) or (h[i].toLong() and 0xff)
        return (n % 10_000).toString().padStart(4, '0')
    }

    @Test
    fun hkdfMatchesRfc5869TestCase1() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        val okm = app.plainoss.babymonitor.core.hkdfSha256(ikm, salt, info, 42)
        val hex = okm.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", hex)
    }
}
