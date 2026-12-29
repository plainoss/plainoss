package app.plainoss.babymonitor.ui

import android.content.Context
import app.plainoss.babymonitor.R
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.session.AlertStrings
import app.plainoss.babymonitor.session.NoticeStrings

import kotlinx.coroutines.flow.update
import java.util.Locale

internal fun String.capitalizeSentence(): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

/**
 * Notification texts from the app's translations. The engines need them outside composition, so the UI loads
 * them once at start (and again if the language changes); until then the English defaults apply.
 */
class LocalizedAlertStrings : AlertStrings() {
    override fun alertTitle(mode: AlertMode, name: String): String =
        (loaded[mode.key]?.replace("%1\$s", name.ifBlank { loaded["baby"] ?: "" }) ?: super.alertTitle(mode, name)).capitalizeSentence()
    override val alertBody: String get() = loaded["body"] ?: super.alertBody
    override val testTitle: String get() = loaded["test"] ?: super.testTitle
    override val lostTitle: String get() = loaded["lostTitle"] ?: super.lostTitle
    override val lostBody: String get() = loaded["lostBody"] ?: super.lostBody
    override val offlineTitle: String get() = loaded["offlineTitle"] ?: super.offlineTitle
    override val offlineBody: String get() = loaded["offlineBody"] ?: super.offlineBody
    override val lowBatteryTitle: String get() = loaded["lowTitle"] ?: super.lowBatteryTitle
    override fun lowBatteryBody(percent: Int): String =
        loaded["lowBody"]?.replace("%1\$d", percent.toString()) ?: super.lowBatteryBody(percent)
    override val unpairedTitle: String get() = loaded["unpairedTitle"] ?: super.unpairedTitle
    override val unpairedBody: String get() = loaded["unpairedBody"] ?: super.unpairedBody
    override val notListeningBody: String get() = loaded["notListeningBody"] ?: super.notListeningBody
    override fun missedTitle(mode: AlertMode, name: String): String =
        (loaded["missed_" + mode.key]?.replace("%1\$s", name.ifBlank { loaded["baby"] ?: "" }) ?: super.missedTitle(mode, name)).capitalizeSentence()
    override val missedBody: String get() = loaded["missedBody"] ?: super.missedBody
    override fun pairingRequestTitle(name: String): String =
        loaded["requestTitle"]?.replace("%1\$s", friendlyName(name) ?: loaded["someone"] ?: "") ?: super.pairingRequestTitle(name)
    override val pairingRequestBody: String get() = loaded["requestBody"] ?: super.pairingRequestBody
    override fun problemTitle(problem: NurseryProblem): String = loaded[problem.key + "Title"] ?: super.problemTitle(problem)
    override fun problemBody(problem: NurseryProblem): String = loaded[problem.key + "Body"] ?: super.problemBody(problem)
    private val NurseryProblem.key: String get() = when (this) {
        NurseryProblem.MICROPHONE -> "mic"
        NurseryProblem.DETECTION -> "detection"
    }
    private val AlertMode.key: String get() = when (this) {
        AlertMode.CRYING -> "crying"
        AlertMode.BABY_SOUNDS -> "babySounds"
        AlertMode.ANY_SOUND -> "anySound"
    }

    companion object {
        @Volatile private var loaded: Map<String, String> = emptyMap()

        fun load(context: Context) {
            fun getString(id: Int) = context.getString(id)
            loaded = mapOf(
                "baby" to getString(R.string.baby_default),
                "crying" to getString(R.string.alert_crying),
                "babySounds" to getString(R.string.alert_baby),
                "anySound" to getString(R.string.alert_sound),
                "body" to getString(R.string.alert_body),
                "test" to getString(R.string.alert_test),
                "lostTitle" to getString(R.string.lost_title),
                "lostBody" to getString(R.string.lost_body),
                "offlineTitle" to getString(R.string.conn_offline_title),
                "offlineBody" to getString(R.string.conn_offline_body),
                "lowTitle" to getString(R.string.low_battery_title),
                "lowBody" to getString(R.string.low_battery_body),
                "micTitle" to getString(R.string.problem_mic),
                "micBody" to getString(R.string.problem_mic_body),
                "detectionTitle" to getString(R.string.problem_detection),
                "detectionBody" to getString(R.string.problem_detection_body),
                "unpairedTitle" to getString(R.string.st_not_monitoring),
                "notListeningBody" to getString(R.string.st_off_title),
                "unpairedBody" to getString(R.string.unpaired_body),
                "missed_crying" to getString(R.string.cry_missed_title),
                "missed_babySounds" to getString(R.string.baby_missed_title),
                "missed_anySound" to getString(R.string.sound_missed_title),
                "missedBody" to getString(R.string.cry_missed_body),
                "requestTitle" to getString(R.string.approve_title),
                "someone" to getString(R.string.approve_someone),
                "requestBody" to getString(R.string.pairing_request_body),
            )
            LocalizedNoticeStrings.load(context)
        }
    }
}

/** Status notification texts (the ongoing "monitoring" notification) from the app's translations. */
class LocalizedNoticeStrings : NoticeStrings() {
    private fun t(key: String, fallback: String) = loaded[key] ?: fallback

    override val babyDefault get() = t("baby", super.babyDefault)
    override val quietNamed get() = t("quietNamed", super.quietNamed)
    override val quiet get() = t("quiet", super.quiet)
    override val stirring get() = t("stirring", super.stirring)
    override val crying get() = t("crying", super.crying)
    override val babySounds get() = t("babySounds", super.babySounds)
    override val anySound get() = t("anySound", super.anySound)
    override val test get() = t("test", super.test)
    override val checking get() = t("checking", super.checking)
    override val checkingText get() = t("checkingText", super.checkingText)
    override val stopped get() = t("stopped", super.stopped)
    override val stoppedAt get() = t("stoppedAt", super.stoppedAt)
    override val offline get() = t("offline", super.offline)
    override val offlineText get() = t("offlineText", super.offlineText)
    override val dropped get() = t("dropped", super.dropped)
    override val reconnectingText get() = t("reconnectingText", super.reconnectingText)
    override val lost get() = t("lost", super.lost)
    override val lostSince get() = t("lostSince", super.lostSince)
    override val notMonitoring get() = t("notMonitoring", super.notMonitoring)
    override val unpaired get() = t("unpaired", super.unpaired)
    override val alertHearing get() = t("alertHearing", super.alertHearing)
    override val alertTap get() = t("alertTap", super.alertTap)
    override val going get() = t("going", super.going)
    override val quietSince get() = t("quietSince", super.quietSince)
    override val mutedUntil get() = t("mutedUntil", super.mutedUntil)
    override val pausedUntil get() = t("pausedUntil", super.pausedUntil)
    override val live get() = t("live", super.live)
    override val watching get() = t("watching", super.watching)
    override val battery get() = t("battery", super.battery)
    override val batteryCharging get() = t("batteryCharging", super.batteryCharging)
    override val batteryLow get() = t("batteryLow", super.batteryLow)
    override val problemMic get() = t("problemMic", super.problemMic)
    override val problemDetection get() = t("problemDetection", super.problemDetection)
    override val problemMicText get() = t("problemMicText", super.problemMicText)
    override val problemDetectionText get() = t("problemDetectionText", super.problemDetectionText)
    override val nurseryTitleNamed get() = t("nurseryTitleNamed", super.nurseryTitleNamed)
    override val nurseryTitle get() = t("nurseryTitle", super.nurseryTitle)
    override val nurseryConnecting get() = t("nurseryConnecting", super.nurseryConnecting)
    override val nurseryOffline get() = t("nurseryOffline", super.nurseryOffline)
    override val nurseryOfflineText get() = t("nurseryOfflineText", super.nurseryOfflineText)
    override val nurseryWaiting get() = t("nurseryWaiting", super.nurseryWaiting)
    override val nurseryListenedBy get() = t("nurseryListenedBy", super.nurseryListenedBy)
    override val parentPhone get() = t("parentPhone", super.parentPhone)
    override val nurseryWatching get() = t("nurseryWatching", super.nurseryWatching)
    override val nurseryTalking get() = t("nurseryTalking", super.nurseryTalking)
    override val nurseryMic get() = t("nurseryMic", super.nurseryMic)
    override val nurseryDetection get() = t("nurseryDetection", super.nurseryDetection)
    override val actionGoing get() = t("actionGoing", super.actionGoing)
    override val actionPause get() = t("actionPause", super.actionPause)
    override val actionMute get() = t("actionMute", super.actionMute)
    override val actionUnmute get() = t("actionUnmute", super.actionUnmute)
    override val actionStop get() = t("actionStop", super.actionStop)

    companion object {
        @Volatile private var loaded: Map<String, String> = emptyMap()

        /** Loads the current language's texts; called with [LocalizedAlertStrings.load]. */
        fun load(context: Context) {
            fun getString(id: Int) = context.getString(id)
            loaded = mapOf(
                "baby" to getString(R.string.baby_default),
                "quietNamed" to getString(R.string.ntf_quiet_named),
                "quiet" to getString(R.string.ntf_quiet),
                "stirring" to getString(R.string.ntf_stirring),
                "crying" to getString(R.string.alert_crying),
                "babySounds" to getString(R.string.alert_baby),
                "anySound" to getString(R.string.alert_sound),
                "test" to getString(R.string.alert_test),
                "checking" to getString(R.string.st_checking_title),
                "checkingText" to getString(R.string.st_checking_body),
                "stopped" to getString(R.string.st_stopped_title),
                "stoppedAt" to getString(R.string.st_stopped_body),
                "offline" to getString(R.string.conn_offline_title),
                "offlineText" to getString(R.string.conn_offline_body),
                "dropped" to getString(R.string.st_dropped_title),
                "reconnectingText" to getString(R.string.ntf_reconnecting_text),
                "lost" to getString(R.string.lost_title),
                "lostSince" to getString(R.string.ntf_lost_since),
                "notMonitoring" to getString(R.string.st_not_monitoring),
                "unpaired" to getString(R.string.unpaired_body),
                "alertHearing" to getString(R.string.ntf_alert_hearing),
                "alertTap" to getString(R.string.alert_body),
                "going" to getString(R.string.ntf_going),
                "quietSince" to getString(R.string.ntf_quiet_since),
                "mutedUntil" to getString(R.string.ntf_muted_until),
                "pausedUntil" to getString(R.string.ntf_paused_until),
                "live" to getString(R.string.ntf_live),
                "watching" to getString(R.string.ntf_watching),
                "battery" to getString(R.string.nursery_battery_short),
                "batteryCharging" to getString(R.string.ntf_battery_charging),
                "batteryLow" to getString(R.string.ntf_battery_low),
                "problemMic" to getString(R.string.problem_mic),
                "problemDetection" to getString(R.string.problem_detection),
                "problemMicText" to getString(R.string.problem_mic_body),
                "problemDetectionText" to getString(R.string.problem_detection_body),
                "nurseryTitleNamed" to getString(R.string.ntf_nursery_title_named),
                "nurseryTitle" to getString(R.string.ntf_nursery_title),
                "nurseryConnecting" to getString(R.string.nursery_connecting),
                "nurseryOffline" to getString(R.string.ntf_nursery_offline),
                "nurseryOfflineText" to getString(R.string.ntf_nursery_offline_text),
                "nurseryWaiting" to getString(R.string.nursery_no_parent),
                "nurseryListenedBy" to getString(R.string.ntf_listened_by),
                "parentPhone" to getString(R.string.mode_parent),
                "nurseryWatching" to getString(R.string.ntf_nursery_watching),
                "nurseryTalking" to getString(R.string.nursery_parent_talking),
                "nurseryMic" to getString(R.string.ntf_nursery_mic),
                "nurseryDetection" to getString(R.string.ntf_nursery_detection),
                "actionGoing" to getString(R.string.alert_going),
                "actionPause" to getString(R.string.alert_snooze),
                "actionMute" to getString(R.string.ntf_mute),
                "actionUnmute" to getString(R.string.ntf_unmute),
                "actionStop" to getString(R.string.ntf_stop),
            )
            version.update { it + 1 }
        }

        /** Bumps after every load, so a notification built with the English defaults is rebuilt translated. */
        val version = kotlinx.coroutines.flow.MutableStateFlow(0)
    }
}
