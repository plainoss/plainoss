package app.plainoss.babymonitor.ui

import android.content.Context
import app.plainoss.babymonitor.R
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.session.AlertStrings
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.session.friendlyName

/**
 * Notification alert texts backed by Android string resources (with `Context.getString` formatting).
 */
class AndroidAlertStrings(private val context: Context) : AlertStrings() {
    override fun alertTitle(mode: AlertMode, name: String): String {
        val display = name.ifBlank { context.getString(R.string.baby_default) }
        return when (mode) {
            AlertMode.CRYING -> context.getString(R.string.alert_crying, display)
            AlertMode.BABY_SOUNDS -> context.getString(R.string.alert_baby, display)
            AlertMode.ANY_SOUND -> context.getString(R.string.alert_sound)
        }
    }

    override val alertBody: String get() = context.getString(R.string.alert_body)
    override val testTitle: String get() = context.getString(R.string.alert_test)
    override val lostTitle: String get() = context.getString(R.string.lost_title)
    override val lostBody: String get() = context.getString(R.string.lost_body)
    override val offlineTitle: String get() = context.getString(R.string.conn_offline_title)
    override val offlineBody: String get() = context.getString(R.string.conn_offline_body)
    override val lowBatteryTitle: String get() = context.getString(R.string.low_battery_title)
    override fun lowBatteryBody(percent: Int): String = context.getString(R.string.low_battery_body, percent)
    override val unpairedTitle: String get() = context.getString(R.string.st_not_monitoring)
    override val unpairedBody: String get() = context.getString(R.string.unpaired_body)
    override val notListeningBody: String get() = context.getString(R.string.st_off_title)

    override fun missedTitle(mode: AlertMode, name: String): String {
        val display = name.ifBlank { context.getString(R.string.baby_default) }
        return when (mode) {
            AlertMode.CRYING -> context.getString(R.string.cry_missed_title, display)
            AlertMode.BABY_SOUNDS -> context.getString(R.string.baby_missed_title, display)
            AlertMode.ANY_SOUND -> context.getString(R.string.sound_missed_title)
        }
    }

    override val missedBody: String get() = context.getString(R.string.cry_missed_body)

    override fun pairingRequestTitle(name: String): String {
        val display = friendlyName(name) ?: context.getString(R.string.approve_someone)
        return context.getString(R.string.approve_title, display)
    }

    override val pairingRequestBody: String get() = context.getString(R.string.pairing_request_body)

    override fun problemTitle(problem: NurseryProblem): String = context.getString(
        when (problem) {
            NurseryProblem.MICROPHONE -> R.string.problem_mic
            NurseryProblem.DETECTION -> R.string.problem_detection
        },
    )

    override fun problemBody(problem: NurseryProblem): String = context.getString(
        when (problem) {
            NurseryProblem.MICROPHONE -> R.string.problem_mic_body
            NurseryProblem.DETECTION -> R.string.problem_detection_body
        },
    )
}

/** Ongoing foreground-service status notification texts backed by Android string resources. */
class AndroidNoticeStrings(private val context: Context) : NoticeStrings() {
    override val babyDefault: String get() = context.getString(R.string.baby_default)
    override fun quietNamed(babyName: String): String = context.getString(R.string.ntf_quiet_named, babyName)
    override val quiet: String get() = context.getString(R.string.ntf_quiet)
    override val stirring: String get() = context.getString(R.string.ntf_stirring)
    override fun crying(name: String): String = context.getString(R.string.alert_crying, name)
    override fun babySounds(name: String): String = context.getString(R.string.alert_baby, name)
    override val anySound: String get() = context.getString(R.string.alert_sound)
    override val test: String get() = context.getString(R.string.alert_test)
    override val checking: String get() = context.getString(R.string.st_checking_title)
    override val checkingText: String get() = context.getString(R.string.st_checking_body)
    override val stopped: String get() = context.getString(R.string.st_stopped_title)
    override fun stoppedAt(time: String): String = context.getString(R.string.st_stopped_body, time)
    override val offline: String get() = context.getString(R.string.conn_offline_title)
    override val offlineText: String get() = context.getString(R.string.conn_offline_body)
    override val dropped: String get() = context.getString(R.string.st_dropped_title)
    override val reconnectingText: String get() = context.getString(R.string.ntf_reconnecting_text)
    override val lost: String get() = context.getString(R.string.lost_title)
    override fun lostSince(time: String): String = context.getString(R.string.ntf_lost_since, time)
    override val notMonitoring: String get() = context.getString(R.string.st_not_monitoring)
    override val unpaired: String get() = context.getString(R.string.unpaired_body)
    override val alertHearing: String get() = context.getString(R.string.ntf_alert_hearing)
    override val alertTap: String get() = context.getString(R.string.alert_body)
    override fun going(untilTime: String): String = context.getString(R.string.ntf_going, untilTime)
    override fun quietSince(time: String): String = context.getString(R.string.ntf_quiet_since, time)
    override fun mutedUntil(time: String): String = context.getString(R.string.ntf_muted_until, time)
    override fun pausedUntil(time: String): String = context.getString(R.string.ntf_paused_until, time)
    override val live: String get() = context.getString(R.string.ntf_live)
    override val watching: String get() = context.getString(R.string.ntf_watching)
    override fun battery(percent: Int): String = context.getString(R.string.nursery_battery_short, percent)
    override fun batteryCharging(percent: Int): String = context.getString(R.string.ntf_battery_charging, percent)
    override fun batteryLow(percent: Int): String = context.getString(R.string.ntf_battery_low, percent)
    override val problemMic: String get() = context.getString(R.string.problem_mic)
    override val problemDetection: String get() = context.getString(R.string.problem_detection)
    override val problemMicText: String get() = context.getString(R.string.problem_mic_body)
    override val problemDetectionText: String get() = context.getString(R.string.problem_detection_body)

    override fun nurseryTitleNamed(babyName: String): String = context.getString(R.string.ntf_nursery_title_named, babyName)
    override val nurseryTitle: String get() = context.getString(R.string.ntf_nursery_title)
    override val nurseryConnecting: String get() = context.getString(R.string.nursery_connecting)
    override val nurseryOffline: String get() = context.getString(R.string.ntf_nursery_offline)
    override val nurseryOfflineText: String get() = context.getString(R.string.ntf_nursery_offline_text)
    override val nurseryWaiting: String get() = context.getString(R.string.nursery_no_parent)
    override fun nurseryListenedBy(names: String): String = context.getString(R.string.ntf_listened_by, names)
    override val parentPhone: String get() = context.getString(R.string.mode_parent)
    override val nurseryWatching: String get() = context.getString(R.string.ntf_nursery_watching)
    override val nurseryTalking: String get() = context.getString(R.string.nursery_parent_talking)
    override val nurseryMic: String get() = context.getString(R.string.ntf_nursery_mic)
    override val nurseryDetection: String get() = context.getString(R.string.ntf_nursery_detection)

    override val actionGoing: String get() = context.getString(R.string.alert_going)
    override val actionPause: String get() = context.getString(R.string.alert_snooze)
    override val actionMute: String get() = context.getString(R.string.ntf_mute)
    override val actionUnmute: String get() = context.getString(R.string.ntf_unmute)
    override val actionStop: String get() = context.getString(R.string.ntf_stop)
}
