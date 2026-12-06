package app.plainoss.babymonitor.media

import app.plainoss.babymonitor.platform.PeerStats

/** One entry of an RTCStatsReport, decoupled from org.webrtc so it can be tested on the JVM. */
data class StatEntry(val id: String, val type: String, val members: Map<String, Any?>)

/** Reads the numbers the session needs from a WebRTC stats report (W3C webrtc-stats names). */
object StatsParser {
    fun parse(entries: Collection<StatEntry>): PeerStats {
        val byId = entries.associateBy { it.id }
        val selectedId = entries.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String
        val pair = selectedId?.let(byId::get)
            ?: entries.firstOrNull { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded" }
        val rtt = (pair?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
        val relayed = pair != null && listOf("localCandidateId", "remoteCandidateId").any { key ->
            val candidate = (pair.members[key] as? String)?.let(byId::get)
            candidate?.members?.get("candidateType") == "relay"
        }
        val inbound = entries.filter { it.type == "inbound-rtp" }
        val audio = inbound.firstOrNull { it.members["kind"] == "audio" }
        val video = inbound.firstOrNull { it.members["kind"] == "video" }
        return PeerStats(
            roundTripMs = rtt?.let { (it * 1000).toInt() },
            inboundAudioLevel = (audio?.members?.get("audioLevel") as? Number)?.toFloat()?.coerceIn(0f, 1f),
            relayed = relayed,
            videoWidth = (video?.members?.get("frameWidth") as? Number)?.toInt() ?: 0,
            videoHeight = (video?.members?.get("frameHeight") as? Number)?.toInt() ?: 0,
        )
    }
}
