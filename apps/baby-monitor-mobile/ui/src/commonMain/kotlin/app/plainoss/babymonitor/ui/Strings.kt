package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.session.AlertStrings
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import org.jetbrains.compose.resources.getString

/**
 * Notification texts from the app's translations. The engines need them outside composition, so the UI loads
 * them once at start (and again if the language changes); until then the English defaults apply.
 */
class LocalizedAlertStrings : AlertStrings() {
    override fun alertTitle(mode: AlertMode, name: String): String =
        loaded[mode.key]?.replace("%1\$s", name.ifBlank { loaded["baby"] ?: "" }) ?: super.alertTitle(mode, name)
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
    override fun missedTitle(mode: AlertMode, name: String): String =
        loaded["missed_" + mode.key]?.replace("%1\$s", name.ifBlank { loaded["baby"] ?: "" }) ?: super.missedTitle(mode, name)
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
        private var loaded: Map<String, String> = emptyMap()

        suspend fun load() {
            loaded = mapOf(
                "baby" to getString(Res.string.baby_default),
                "crying" to getString(Res.string.alert_crying),
                "babySounds" to getString(Res.string.alert_baby),
                "anySound" to getString(Res.string.alert_sound),
                "body" to getString(Res.string.alert_body),
                "test" to getString(Res.string.alert_test),
                "lostTitle" to getString(Res.string.lost_title),
                "lostBody" to getString(Res.string.lost_body),
                "offlineTitle" to getString(Res.string.conn_offline_title),
                "offlineBody" to getString(Res.string.conn_offline_body),
                "lowTitle" to getString(Res.string.low_battery_title),
                "lowBody" to getString(Res.string.low_battery_body),
                "micTitle" to getString(Res.string.problem_mic),
                "micBody" to getString(Res.string.problem_mic_body),
                "detectionTitle" to getString(Res.string.problem_detection),
                "detectionBody" to getString(Res.string.problem_detection_body),
                "unpairedTitle" to getString(Res.string.st_not_monitoring),
                "unpairedBody" to getString(Res.string.unpaired_body),
                "missed_crying" to getString(Res.string.cry_missed_title),
                "missed_babySounds" to getString(Res.string.baby_missed_title),
                "missed_anySound" to getString(Res.string.sound_missed_title),
                "missedBody" to getString(Res.string.cry_missed_body),
                "requestTitle" to getString(Res.string.approve_title),
                "someone" to getString(Res.string.approve_someone),
                "requestBody" to getString(Res.string.pairing_request_body),
            )
            LocalizedNoticeStrings.load()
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
    override val off get() = t("off", super.off)
    override val offSince get() = t("offSince", super.offSince)
    override val offText get() = t("offText", super.offText)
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
        private var loaded: Map<String, String> = emptyMap()

        /** Loads the current language's texts; called with [LocalizedAlertStrings.load]. */
        suspend fun load() {
            loaded = mapOf(
                "baby" to getString(Res.string.baby_default),
                "quietNamed" to getString(Res.string.ntf_quiet_named),
                "quiet" to getString(Res.string.ntf_quiet),
                "stirring" to getString(Res.string.ntf_stirring),
                "crying" to getString(Res.string.alert_crying),
                "babySounds" to getString(Res.string.alert_baby),
                "anySound" to getString(Res.string.alert_sound),
                "test" to getString(Res.string.alert_test),
                "checking" to getString(Res.string.st_checking_title),
                "checkingText" to getString(Res.string.st_checking_body),
                "off" to getString(Res.string.st_off_title),
                "offSince" to getString(Res.string.bp_not_listening_since),
                "offText" to getString(Res.string.bp_not_listening),
                "stopped" to getString(Res.string.st_stopped_title),
                "stoppedAt" to getString(Res.string.st_stopped_body),
                "offline" to getString(Res.string.conn_offline_title),
                "offlineText" to getString(Res.string.conn_offline_body),
                "dropped" to getString(Res.string.st_dropped_title),
                "reconnectingText" to getString(Res.string.ntf_reconnecting_text),
                "lost" to getString(Res.string.lost_title),
                "lostSince" to getString(Res.string.ntf_lost_since),
                "notMonitoring" to getString(Res.string.st_not_monitoring),
                "unpaired" to getString(Res.string.unpaired_body),
                "alertHearing" to getString(Res.string.ntf_alert_hearing),
                "alertTap" to getString(Res.string.alert_body),
                "going" to getString(Res.string.ntf_going),
                "quietSince" to getString(Res.string.ntf_quiet_since),
                "mutedUntil" to getString(Res.string.ntf_muted_until),
                "pausedUntil" to getString(Res.string.ntf_paused_until),
                "live" to getString(Res.string.ntf_live),
                "watching" to getString(Res.string.ntf_watching),
                "battery" to getString(Res.string.nursery_battery_short),
                "batteryCharging" to getString(Res.string.ntf_battery_charging),
                "batteryLow" to getString(Res.string.ntf_battery_low),
                "problemMic" to getString(Res.string.problem_mic),
                "problemDetection" to getString(Res.string.problem_detection),
                "problemMicText" to getString(Res.string.problem_mic_body),
                "problemDetectionText" to getString(Res.string.problem_detection_body),
                "nurseryTitleNamed" to getString(Res.string.ntf_nursery_title_named),
                "nurseryTitle" to getString(Res.string.ntf_nursery_title),
                "nurseryConnecting" to getString(Res.string.nursery_connecting),
                "nurseryOffline" to getString(Res.string.ntf_nursery_offline),
                "nurseryOfflineText" to getString(Res.string.ntf_nursery_offline_text),
                "nurseryWaiting" to getString(Res.string.nursery_no_parent),
                "nurseryListenedBy" to getString(Res.string.ntf_listened_by),
                "parentPhone" to getString(Res.string.mode_parent),
                "nurseryWatching" to getString(Res.string.ntf_nursery_watching),
                "nurseryTalking" to getString(Res.string.nursery_parent_talking),
                "nurseryMic" to getString(Res.string.ntf_nursery_mic),
                "nurseryDetection" to getString(Res.string.ntf_nursery_detection),
                "actionGoing" to getString(Res.string.alert_going),
                "actionPause" to getString(Res.string.alert_snooze),
                "actionMute" to getString(Res.string.ntf_mute),
                "actionUnmute" to getString(Res.string.ntf_unmute),
                "actionStop" to getString(Res.string.ntf_stop),
            )
            version.value++
        }

        /** Bumps after every load, so a notification built with the English defaults is rebuilt translated. */
        val version = kotlinx.coroutines.flow.MutableStateFlow(0)
    }
}
