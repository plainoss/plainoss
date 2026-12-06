package app.plainoss.babymonitor.platform

/**
 * When the alert notification is posted. An alarm (crying, connection lost, a test) never pops up over the app's own
 * screen while it shows: there the in-app alarm has the Stop and pause buttons, and a heads-up would sit on them, so
 * taps land on the notification. It is posted (heads-up, full-screen on a locked phone) as soon as the app isn't
 * seen, if the alarm is still on. Warnings (low battery, a missed cry) don't come here: they are their own notification.
 * The ongoing status notification, updated quietly, says the same meanwhile.
 *
 * [post]'s `fresh`: the alert is new, not one already presented (posted, or seen in the app) and posted again because
 * the app went out of sight. Only a fresh one may take over the screen (full-screen intent): turning the screen off
 * while the alarm rings mustn't turn it straight back on.
 */
internal class AlertGate(private val post: (alert: Alert, fresh: Boolean) -> Unit, private val cancel: () -> Unit) {
    data class Alert(val title: String, val body: String, val kind: AlarmKind)

    private var visible = false
    private var current: Alert? = null
    private var posted = false
    /** The current alert was posted or seen in the app already. */
    private var presented = false

    /** A new alert: replaces the one before. */
    @Synchronized
    fun show(alert: Alert) {
        current = alert
        presented = false
        if (visible && alert.isAlarm) {
            withdraw()
            presented = true
        } else {
            publish(alert)
        }
    }

    @Synchronized
    fun clear() {
        current = null
        withdraw()
    }

    /** The app's screen is seen (started, also over the lock screen) or not. */
    @Synchronized
    fun setVisible(visible: Boolean) {
        if (visible == this.visible) return
        this.visible = visible
        val alert = current ?: return
        if (visible && alert.isAlarm) withdraw()
        else if (!visible && !posted) publish(alert)
    }

    private fun publish(alert: Alert) {
        post(alert, !presented)
        posted = true
        presented = true
    }

    private fun withdraw() {
        if (posted) cancel()
        posted = false
    }

    private val Alert.isAlarm get() = kind != AlarmKind.WARNING
}
