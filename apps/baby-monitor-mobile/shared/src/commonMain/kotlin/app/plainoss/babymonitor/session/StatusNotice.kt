package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.night.LinkStatus
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.SessionState

/** How a status notification looks: the small icon's colour on the lock screen and in the shade. */
enum class NoticeTone { CALM, ATTENTION, ALARM }

/** Buttons on a notification; each maps to one engine call. */
enum class NoticeAction { GOING, PAUSE, MUTE, UNMUTE, STOP }

/**
 * What the ongoing "monitoring" notification shows, so the state is clear at a glance from the lock screen.
 *
 * [chronometerAt] > 0 shows a system-drawn timer (no per-second updates): counting up from it, or down to it when
 * [countDown].
 */
data class StatusNotice(
    val title: String,
    val text: String,
    val tone: NoticeTone = NoticeTone.CALM,
    val chronometerAt: Long = 0,
    val countDown: Boolean = false,
    val actions: List<NoticeAction> = emptyList(),
)

/** Status notification texts; the platform layer provides translated implementations. */
open class NoticeStrings {
    open val babyDefault: String = "your baby"
    open fun quietNamed(babyName: String): String = "$babyName · all quiet"
    open val quiet: String = "All quiet in the nursery"
    open val stirring: String = "Some sound in the nursery"
    open fun crying(name: String): String = "$name is crying"
    open fun babySounds(name: String): String = "$name is making sounds"
    open val anySound: String = "Sound in the nursery"
    open val test: String = "Test alert"
    // Where this phone stands with the baby phone (the same words as on the screen).
    open val checking: String = "Looking for the baby phone…"
    open val checkingText: String = "Usually takes a second."
    open val stopped: String = "The baby phone stopped listening"
    open fun stoppedAt(time: String): String = "Someone stopped it on the baby phone at $time. No alarm."
    open val offline: String = "This phone is offline"
    open val offlineText: String = "Turn on Wi‑Fi or mobile data. Alerts can't reach you until then."
    open val dropped: String = "Lost the baby phone"
    open val reconnectingText: String = "The alarm sounds when the timer runs out, unless it's back"
    open val lost: String = "Can't reach the baby phone"
    open fun lostSince(time: String): String = "Since $time · check its Wi‑Fi and power"
    open val notMonitoring: String = "Not monitoring"
    open val unpaired: String = "The baby phone was unpaired. Pair again to keep monitoring."
    open val alertHearing: String = "You're hearing the nursery"
    open val alertTap: String = "Tap to listen"
    open fun going(untilTime: String): String = "On your way · sound off here until $untilTime"
    open fun quietSince(time: String): String = "Quiet since $time"
    open fun mutedUntil(time: String): String = "Sound muted here until $time"
    open fun pausedUntil(time: String): String = "Alerts paused until $time"
    open val live: String = "Listening live"
    open val watching: String = "Watching the camera"
    open fun battery(percent: Int): String = "Baby phone $percent%"
    open fun batteryCharging(percent: Int): String = "Baby phone $percent% · charging"
    open fun batteryLow(percent: Int): String = "Baby phone battery low: $percent%"
    /** The baby phone reports it can't alert (see [AlertStrings.problemTitle] for the same texts). */
    open val problemMic: String = "The baby phone can't use its microphone"
    open val problemDetection: String = "The baby phone can't detect sounds"
    open val problemMicText: String = "No alerts until it can. Allow the microphone there, then start it again."
    open val problemDetectionText: String = "No alerts until it can. Restart the app on the baby phone."

    open fun nurseryTitleNamed(babyName: String): String = "Listening for $babyName"
    open val nurseryTitle: String = "Listening in the nursery"
    open val nurseryConnecting: String = "Connecting to the internet…"
    open val nurseryOffline: String = "No connection · reconnecting…"
    open val nurseryOfflineText: String = "Parent phones can't hear this one until it's back"
    open val nurseryWaiting: String = "No parent phone listening"
    open fun nurseryListenedBy(names: String): String = "Listened to by $names"
    open val parentPhone: String = "Parent phone"
    open val nurseryWatching: String = "Camera on · a parent is watching"
    open val nurseryTalking: String = "Parent is talking"
    open val nurseryMic: String = "Can't use the microphone"
    open val nurseryDetection: String = "Can't detect sounds · restart the app"

    open val actionGoing: String = "I'm going"
    open val actionPause: String = "Pause alerts 5 min"
    open val actionMute: String = "Mute 30 min"
    open val actionUnmute: String = "Unmute"
    open val actionStop: String = "Stop"

    fun action(action: NoticeAction): String = when (action) {
        NoticeAction.GOING -> actionGoing
        NoticeAction.PAUSE -> actionPause
        NoticeAction.MUTE -> actionMute
        NoticeAction.UNMUTE -> actionUnmute
        NoticeAction.STOP -> actionStop
    }
}

private fun String.capitalized() = replaceFirstChar { it.uppercaseChar() }
private const val SEP = " · "

/**
 * The parent phone's ongoing notification. [time] formats a wall-clock time the platform's way ("02:14", "2:14 AM").
 * Most important first: a problem with the link, then an alert, then the calm "all quiet" summary.
 */
fun parentNotice(u: ParentUi, babyName: String, now: Long, s: NoticeStrings, time: (Long) -> String): StatusNotice {
    val name = babyName.ifBlank { s.babyDefault }
    val paused = now < u.snoozedUntil
    val muted = u.soundMuted(now)
    val stop = listOf(NoticeAction.STOP)
    val pausedText = s.pausedUntil(time(u.snoozedUntil))

    when (val conn = u.conn) {
        ParentConn.Checking -> return StatusNotice(s.checking, s.checkingText, actions = stop)
        is ParentConn.Stopped -> return StatusNotice(s.stopped, s.stoppedAt(time(conn.at)), NoticeTone.ATTENTION, actions = stop)
        is ParentConn.ThisPhoneOffline -> {
            // Offline in the middle of a night still sounds the alarm when the link has been gone too long.
            val alarming = conn.alarming(now)
            val actions = if (alarming && !paused) listOf(NoticeAction.PAUSE, NoticeAction.STOP) else stop
            if (paused || alarming || conn.alarmAt == null)
                return StatusNotice(s.offline, if (paused) pausedText else s.offlineText, if (alarming && !paused) NoticeTone.ALARM else NoticeTone.ATTENTION, actions = actions)
            return StatusNotice(s.offline, s.offlineText, NoticeTone.ATTENTION, chronometerAt = conn.alarmAt, countDown = true, actions = stop)
        }
        is ParentConn.Dropped -> {
            if (paused) return StatusNotice(s.dropped, pausedText, NoticeTone.ATTENTION, actions = stop)
            return StatusNotice(s.dropped, s.reconnectingText, NoticeTone.ATTENTION, chronometerAt = conn.alarmAt, countDown = true, actions = stop)
        }
        is ParentConn.Lost -> {
            val text = if (paused) pausedText else s.lostSince(time(conn.since))
            return StatusNotice(s.lost, text, NoticeTone.ALARM, actions = if (paused) stop else listOf(NoticeAction.PAUSE, NoticeAction.STOP))
        }
        ParentConn.Unpaired -> return StatusNotice(s.notMonitoring, s.unpaired, NoticeTone.ATTENTION, actions = stop)
        ParentConn.Monitoring, ParentConn.Gap -> Unit
    }

    // The link is fine from here on. A nursery that can't detect sounds sends no alerts: that comes first.
    when (u.nurseryProblem) {
        NurseryProblem.MICROPHONE -> return StatusNotice(s.problemMic, s.problemMicText, NoticeTone.ALARM, actions = listOf(NoticeAction.STOP))
        NurseryProblem.DETECTION -> return StatusNotice(s.problemDetection, s.problemDetectionText, NoticeTone.ALARM, actions = listOf(NoticeAction.STOP))
        null -> Unit
    }
    val alert = u.alert
    if (alert != null) {
        val title = when {
            alert.test -> s.test
            alert.mode == AlertMode.CRYING -> s.crying(name).capitalized()
            alert.mode == AlertMode.BABY_SOUNDS -> s.babySounds(name).capitalized()
            else -> s.anySound
        }
        if (alert.acknowledged) {
            val text = when {
                muted -> s.going(time(u.mutedUntil))
                paused -> s.pausedUntil(time(u.snoozedUntil))
                u.hearing -> s.alertHearing
                else -> s.alertTap
            }
            val actions = listOfNotNull(if (muted) NoticeAction.UNMUTE else null, NoticeAction.STOP)
            return StatusNotice(title, text, NoticeTone.ATTENTION, chronometerAt = alert.startedAt, actions = actions)
        }
        val text = if (u.hearing && !muted) s.alertHearing else s.alertTap
        return StatusNotice(
            title, text, NoticeTone.ALARM, chronometerAt = alert.startedAt,
            actions = listOf(NoticeAction.GOING, NoticeAction.PAUSE, NoticeAction.STOP),
        )
    }

    val title = when {
        u.state != SessionState.QUIET -> s.stirring
        babyName.isBlank() -> s.quiet
        else -> s.quietNamed(babyName)
    }
    val parts = buildList {
        if (paused) add(s.pausedUntil(time(u.snoozedUntil)))
        if (muted) add(s.mutedUntil(time(u.mutedUntil)))
        else if (u.watching && u.videoActive) add(s.watching)
        else if (u.hearing) add(s.live)
        if (u.state == SessionState.QUIET && u.stateSince > 0) add(s.quietSince(time(u.stateSince)))
        if (u.battery >= 0) add(
            when {
                u.lowBattery -> s.batteryLow(u.battery)
                u.charging -> s.batteryCharging(u.battery)
                else -> s.battery(u.battery)
            },
        )
    }
    val actions = listOfNotNull(
        when {
            muted -> NoticeAction.UNMUTE
            u.hearing -> NoticeAction.MUTE
            else -> null
        },
        NoticeAction.STOP,
    )
    val tone = if (u.lowBattery || paused) NoticeTone.ATTENTION else NoticeTone.CALM
    return StatusNotice(title, parts.joinToString(SEP), tone, actions = actions)
}

/**
 * The baby phone's ongoing notification: is anyone listening, and what is a parent doing remotely.
 * [everConnected]: the server connection was up at least once this session (no warning while first connecting).
 */
fun nurseryNotice(u: NurseryUi, babyName: String, s: NoticeStrings, everConnected: Boolean = true): StatusNotice {
    val title = if (babyName.isBlank()) s.nurseryTitle else s.nurseryTitleNamed(babyName)
    val stop = listOf(NoticeAction.STOP)
    when (u.problem) {
        NurseryProblem.MICROPHONE -> return StatusNotice(title, s.nurseryMic, NoticeTone.ALARM, actions = stop)
        NurseryProblem.DETECTION -> return StatusNotice(title, s.nurseryDetection, NoticeTone.ALARM, actions = stop)
        null -> Unit
    }
    if (!u.connected && !everConnected) return StatusNotice(title, s.nurseryConnecting, actions = stop)
    if (!u.connected) return StatusNotice(s.nurseryOffline, s.nurseryOfflineText, NoticeTone.ATTENTION, actions = stop)
    if (u.listeners.isEmpty()) return StatusNotice(title, s.nurseryWaiting, NoticeTone.ATTENTION, actions = stop)
    val text = when {
        u.parentTalking -> s.nurseryTalking
        u.cameraOn -> s.nurseryWatching
        else -> s.nurseryListenedBy(u.listeners.joinToString(", ") { it.name.ifBlank { s.parentPhone } })
    }
    return StatusNotice(title, text, actions = stop)
}
