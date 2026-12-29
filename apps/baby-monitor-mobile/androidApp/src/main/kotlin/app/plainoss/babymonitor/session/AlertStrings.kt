package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.NurseryProblem

/** Notification texts; the UI layer provides translated ones. */
open class AlertStrings {
    /** An alert's title, by what it is for. */
    open fun alertTitle(mode: AlertMode, name: String): String = when (mode) {
        AlertMode.CRYING -> "${name.ifBlank { "Your baby" }} is crying"
        AlertMode.BABY_SOUNDS -> "${name.ifBlank { "Your baby" }} is making sounds"
        AlertMode.ANY_SOUND -> "Sound in the nursery"
    }
    open val alertBody: String = "Tap to listen"
    open val testTitle: String = "Test alert"
    open val lostTitle: String = "Can't reach the baby phone"
    open val lostBody: String = "Check its Wi‑Fi and power. Monitoring resumes when it's back."
    open val offlineTitle: String = "This phone is offline"
    open val offlineBody: String = "Turn on Wi‑Fi or mobile data. Alerts can't reach you until then."
    open val unpairedTitle: String = "Not monitoring"
    open val unpairedBody: String = "The baby phone was unpaired. Pair again to keep monitoring."
    /** A session ended before it monitored anything, with nobody looking: the baby phone isn't listening. */
    open val notListeningBody: String = "The baby phone isn't listening"
    /** An alert that started and ended while the phones couldn't reach each other. */
    open fun missedTitle(mode: AlertMode, name: String): String = when (mode) {
        AlertMode.CRYING -> "${name.ifBlank { "Your baby" }} cried while the phones were disconnected"
        AlertMode.BABY_SOUNDS -> "${name.ifBlank { "Your baby" }} made sounds while the phones were disconnected"
        AlertMode.ANY_SOUND -> "There was sound in the nursery while the phones were disconnected"
    }
    open val missedBody: String = "It was over before the alert could get through. It's in tonight's log."
    /** Baby phone: a parent phone asks to listen. */
    open fun pairingRequestTitle(name: String): String = "${name.ifBlank { "A phone" }} wants to listen"
    open val pairingRequestBody: String = "Open Baby Monitor to allow or deny it."
    open val lowBatteryTitle: String = "Baby phone battery low"
    open fun lowBatteryBody(percent: Int): String = "$percent% left. Plug it in to keep monitoring."
    open fun problemTitle(problem: NurseryProblem): String = when (problem) {
        NurseryProblem.MICROPHONE -> "The baby phone can't use its microphone"
        NurseryProblem.DETECTION -> "The baby phone can't detect sounds"
    }
    open fun problemBody(problem: NurseryProblem): String = when (problem) {
        NurseryProblem.MICROPHONE -> "No alerts until it can. Allow the microphone there, then start it again."
        NurseryProblem.DETECTION -> "No alerts until it can. Restart the app on the baby phone."
    }
}
