package app.plainoss.babymonitor.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatsParserTest {
    private fun report(localType: String, viaTransport: Boolean = true) = listOf(
        StatEntry("T1", "transport", if (viaTransport) mapOf("selectedCandidatePairId" to "CP1") else emptyMap()),
        StatEntry("CP0", "candidate-pair", mapOf("localCandidateId" to "L0", "remoteCandidateId" to "R0", "currentRoundTripTime" to 0.9, "state" to "failed")),
        StatEntry("CP1", "candidate-pair", mapOf("localCandidateId" to "L1", "remoteCandidateId" to "R1", "currentRoundTripTime" to 0.042, "nominated" to true, "state" to "succeeded")),
        StatEntry("L1", "local-candidate", mapOf("candidateType" to localType)),
        StatEntry("R1", "remote-candidate", mapOf("candidateType" to "srflx")),
        StatEntry("IA", "inbound-rtp", mapOf("kind" to "audio", "audioLevel" to 0.25)),
        StatEntry("IV", "inbound-rtp", mapOf("kind" to "video", "frameWidth" to 640L, "frameHeight" to 480L)),
    )

    @Test
    fun readsTheSelectedPath() {
        val s = StatsParser.parse(report("host"))
        assertEquals(42, s.roundTripMs)
        assertFalse(s.relayed)
        assertEquals(0.25f, s.inboundAudioLevel)
        assertEquals(640, s.videoWidth)
        assertEquals(480, s.videoHeight)
    }

    @Test
    fun detectsTurnRelay() {
        assertTrue(StatsParser.parse(report("relay")).relayed)
        assertTrue(StatsParser.parse(report("relay", viaTransport = false)).relayed)
    }

    @Test
    fun emptyReport() {
        val s = StatsParser.parse(emptyList())
        assertNull(s.roundTripMs)
        assertNull(s.inboundAudioLevel)
        assertFalse(s.relayed)
        assertEquals(0, s.videoWidth)
    }
}
