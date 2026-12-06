package app.plainoss.babymonitor.media

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.platform.PeerState
import app.plainoss.babymonitor.platform.PeerStats
import app.plainoss.babymonitor.platform.answerOffer
import app.plainoss.babymonitor.platform.applyAnswer
import app.plainoss.babymonitor.platform.currentStats
import app.plainoss.babymonitor.platform.offer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Two peers in one process: parent offers, nursery answers, ICE over host candidates, media flows. */
@RunWith(AndroidJUnit4::class)
class WebRtcLoopbackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var media: AndroidMedia
    private val peers = mutableListOf<Peer>()

    @Before
    fun setUp() {
        listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        media = AndroidMedia(context)
    }

    @After
    fun tearDown() {
        peers.forEach { it.close() }
        media.stopNurseryMic()
        media.testToneHz = 0.0
    }

    private inner class Side(val name: String) : PeerListener {
        lateinit var other: Side
        lateinit var peer: Peer
        val connected = CountDownLatch(1)
        val videoOn = CountDownLatch(1)
        val renegotiate = AtomicInteger()
        private val pending = mutableListOf<Triple<String, String?, Int>>()
        private var ready = false

        override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) = synchronized(this) {
            if (other.ready) other.peer.addIceCandidate(candidate, sdpMid, sdpMLineIndex)
            else pending += Triple(candidate, sdpMid, sdpMLineIndex)
        }

        override fun onState(state: PeerState) {
            if (state == PeerState.CONNECTED) connected.countDown()
        }

        override fun onRemoteVideo(active: Boolean) {
            if (active) videoOn.countDown()
        }

        override fun onNegotiationNeeded() {
            renegotiate.incrementAndGet()
        }

        /** The remote description is set: candidates can flow both ways. */
        fun markReady() {
            ready = true
            synchronized(other) {
                other.pending.forEach { (c, m, i) -> peer.addIceCandidate(c, m, i) }
                other.pending.clear()
            }
        }
    }

    private fun connect(): Pair<Side, Side> = runBlocking {
        val nursery = Side("nursery")
        val parent = Side("parent")
        nursery.other = parent
        parent.other = nursery
        // Nursery first: the shared factory then has the nursery's microphone tap.
        nursery.peer = media.createPeer(PeerConfig(PeerRole.NURSERY, emptyList()), nursery).also { peers += it }
        parent.peer = media.createPeer(PeerConfig(PeerRole.PARENT, emptyList()), parent).also { peers += it }

        withTimeout(10_000) {
            val offer = parent.peer.offer()
            assertTrue(offer.contains("m=audio") && offer.contains("m=video"))
            assertTrue(offer.contains("a=recvonly"), "the parent's microphone stays closed")
            val answer = nursery.peer.answerOffer(offer)
            nursery.markReady()
            parent.peer.applyAnswer(answer)
            parent.markReady()
            assertTrue(answer.contains("a=sendonly"))
        }
        assertTrue(nursery.connected.await(20, TimeUnit.SECONDS), "nursery connected")
        assertTrue(parent.connected.await(20, TimeUnit.SECONDS), "parent connected")
        nursery to parent
    }

    @Test
    fun connectsAndCarriesAudio() {
        media.testToneHz = 440.0
        val (_, parent) = connect()
        var stats = PeerStats()
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            stats = runBlocking { parent.peer.currentStats() }
            if ((stats.inboundAudioLevel ?: 0f) > 0.05f) break
            Thread.sleep(250)
        }
        assertNotNull(stats.roundTripMs, "round trip measured")
        assertFalse(stats.relayed)
        assertTrue((stats.inboundAudioLevel ?: 0f) > 0.05f, "parent hears the nursery's tone: $stats")
    }

    @Test
    fun cameraAttachesWithoutRenegotiation() {
        val (nursery, parent) = connect()
        val before = parent.renegotiate.get()
        nursery.peer.setVideoSending(true)
        assertTrue(parent.videoOn.await(20, TimeUnit.SECONDS), "parent receives video")
        assertNotNull(parent.peer.videoHandle as? AndroidVideoHandle)
        assertEquals(before, parent.renegotiate.get())
        nursery.peer.setVideoSending(false)
    }

    @Test
    fun talkBackRenegotiates() {
        val (_, parent) = connect()
        val before = parent.renegotiate.get()
        parent.peer.setTalking(true)
        val deadline = System.currentTimeMillis() + 5_000
        while (parent.renegotiate.get() == before && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue(parent.renegotiate.get() > before, "talk-back asks for a new offer")
        val offer = runBlocking { parent.peer.offer() }
        assertTrue(offer.contains("a=sendrecv"))
    }

    @Test
    fun nurseryMicSwitchesToTheCallAndBack() {
        media.testToneHz = 440.0
        val chunks = AtomicInteger()
        val rms = java.util.concurrent.atomic.AtomicReference(0.0)
        val ok = media.startNurseryMic { pcm, n ->
            var s = 0.0
            for (i in 0 until n) s += pcm[i].toDouble() * pcm[i]
            rms.set(sqrt(s / n))
            chunks.incrementAndGet()
        }
        assertTrue(ok, "microphone opens")
        Thread.sleep(1_000)
        assertTrue(chunks.get() > 10, "own recorder delivers PCM before a call")

        val (nursery, _) = connect()
        // During the call the detector is fed from WebRTC's capture, which carries the injected tone.
        val deadline = System.currentTimeMillis() + 10_000
        while (rms.get() < 3_000 && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(rms.get() > 3_000, "detector hears WebRTC's capture (rms ${rms.get()})")

        media.testToneHz = 0.0
        nursery.peer.close()
        peers.remove(nursery.peer)
        Thread.sleep(1_500)
        val after = chunks.get()
        Thread.sleep(1_000)
        assertTrue(chunks.get() > after + 10, "own recorder takes over again after the call")
    }
}
