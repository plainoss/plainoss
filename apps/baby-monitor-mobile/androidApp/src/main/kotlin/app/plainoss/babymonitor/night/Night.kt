package app.plainoss.babymonitor.night

import app.plainoss.babymonitor.protocol.AlertMode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Whether the parent can still hear the nursery. The parent phone checks this every second.
 *
 * The link is degraded as soon as the server connection or the nursery phone is gone. It turns into [LinkStatus.Lost]
 * (the loud alarm) after [lostAfterMs], unless the nursery phone ended the session on purpose.
 */
class LinkMonitor(private val lostAfterMs: Long = 30_000) {
    private var badSince: Long? = null

    fun update(now: Long, signalUp: Boolean, nurseryOnline: Boolean, endedOnPurpose: Boolean): LinkStatus {
        if (endedOnPurpose) { badSince = null; return LinkStatus.Ended }
        if (signalUp && nurseryOnline) { badSince = null; return LinkStatus.Ok }
        val since = badSince ?: now.also { badSince = it }
        return if (now - since >= lostAfterMs) LinkStatus.Lost(since) else LinkStatus.Degraded(since)
    }

    fun reset() { badSince = null }

    /** The link has really been down since [since] (e.g. the nursery's last status), not just since we noticed. */
    fun badSinceAtLeast(since: Long) {
        badSince = minOf(badSince ?: since, since)
    }
}

/** Whether the baby phone is heard; which phone is to blame is [app.plainoss.babymonitor.session.ParentConn]'s job. */
sealed interface LinkStatus {
    data object Ok : LinkStatus
    data object Ended : LinkStatus
    data class Degraded(val since: Long) : LinkStatus
    data class Lost(val since: Long) : LinkStatus
}

@Serializable
sealed interface NightEvent {
    val at: Long

    @Serializable @SerialName("start") data class Started(override val at: Long) : NightEvent
    @Serializable @SerialName("stop") data class Stopped(override val at: Long) : NightEvent
    /**
     * The baby phone heard what it alerts for ([mode]) from [at] to [endedAt]; [alerted]: the alarm sounded (alerts
     * weren't paused); [missed]: it happened while the phones couldn't reach each other, and this phone learned of it
     * only afterwards.
     */
    @Serializable @SerialName("alert")
    data class Alert(
        override val at: Long,
        val endedAt: Long,
        val mode: AlertMode = AlertMode.CRYING,
        val alerted: Boolean,
        val missed: Boolean = false,
    ) : NightEvent
    @Serializable @SerialName("lost") data class LinkLost(override val at: Long, val endedAt: Long) : NightEvent
    @Serializable @SerialName("action") data class Action(override val at: Long, val name: String) : NightEvent
}

object NightLog {
    const val KEEP_MS = 7L * 24 * 60 * 60 * 1000

    /** Drops events older than a week. Nothing else is kept: no audio, no video. */
    fun prune(events: List<NightEvent>, now: Long): List<NightEvent> = events.filter { now - it.at <= KEEP_MS }
}
