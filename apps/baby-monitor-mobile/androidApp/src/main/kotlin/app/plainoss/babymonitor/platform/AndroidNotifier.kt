package app.plainoss.babymonitor.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.plainoss.babymonitor.MainActivity
import app.plainoss.babymonitor.R
import app.plainoss.babymonitor.service.NotificationActionReceiver
import app.plainoss.babymonitor.session.NoticeAction
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.session.NoticeTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Notification channels and the high-priority alert notification. */
class AndroidNotifier(private val context: Context, private val strings: NoticeStrings = NoticeStrings()) : Notifier {
    private val manager = context.getSystemService(NotificationManager::class.java)

    private val _alertActive = MutableStateFlow(false)
    /** True while an alert notification is up; the activity may then show over the lock screen. */
    val alertActive: StateFlow<Boolean> = _alertActive.asStateFlow()

    /** Alarms don't pop up over the app's own alarm screen; they post once it's out of sight. */
    private val gate = AlertGate(post = ::postAlert, cancel = { manager.cancel(ID_ALERT) })
    @Volatile private var channelsReady = false

    /** The app's screen is seen (the process is started: in front, or shown over the lock screen) or not. */
    fun setAppVisible(visible: Boolean) = gate.setVisible(visible)

    fun ensureChannels() {
        if (!channelsReady) createChannels()
    }

    @Synchronized
    fun createChannels() {
        if (channelsReady) return
        val alerts = NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.channel_alerts_description)
            // The app plays the alarm itself (alarm stream, rising volume) and vibrates; the notification only
            // needs to be seen, so it doesn't add a second sound.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            // Only if the user already gave this app Do Not Disturb access; the app never asks for it.
            if (manager.isNotificationPolicyAccessGranted) setBypassDnd(true)
        }
        val status = NotificationChannel(CHANNEL_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.channel_status_description)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannels(listOf(alerts, status))
        channelsReady = true
    }

    override fun showAlert(title: String, body: String, kind: AlarmKind) {
        // A warning (low battery, a missed cry, a problem) is its own notification: it never replaces a ringing alarm's,
        // with its lock-screen buttons, nor does clearing the alarm remove it.
        if (kind == AlarmKind.WARNING) {
            postAlert(AlertGate.Alert(title, body, kind), fresh = false)
            return
        }
        _alertActive.value = true
        gate.show(AlertGate.Alert(title, body, kind))
    }

    /** [fresh]: a new alert, which may take over a locked phone's screen; else one posted again as the app went away. */
    @SuppressLint("MissingPermission") // Checked with areNotificationsEnabled.
    private fun postAlert(alert: AlertGate.Alert, fresh: Boolean) {
        ensureChannels()
        val (title, body, kind) = alert
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val open = openAppIntent(context, REQUEST_ALERT, alert = true)
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setColor(toneColor(if (kind == AlarmKind.WARNING) NoticeTone.ATTENTION else NoticeTone.ALARM))
            .setContentTitle(title)
            .setContentText(body)
            // The lock screen shows when it started.
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setCategory(if (kind == AlarmKind.WARNING) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
        // A full-screen alert wakes a locked phone. Android 14+ only allows it with the user's consent; without it
        // the alert is a heads-up notification and the alarm sound does the waking.
        if (kind != AlarmKind.WARNING && fresh && canUseFullScreenIntent()) builder.setFullScreenIntent(open, true)
        // Answer right from the lock screen, without unlocking or opening the app.
        val actions = when (kind) {
            AlarmKind.CRY -> listOf(NoticeAction.GOING, NoticeAction.PAUSE)
            AlarmKind.CONNECTION_LOST -> listOf(NoticeAction.PAUSE)
            AlarmKind.WARNING, AlarmKind.TEST, AlarmKind.CONNECTED -> emptyList()
        }
        actions.forEach { builder.addAction(action(context, it, strings)) }
        nm.notify(if (kind == AlarmKind.WARNING) ID_WARNING else ID_ALERT, builder.build())
    }

    override fun clearAlert() {
        _alertActive.value = false
        gate.clear()
    }

    /**
     * A parent phone asks to listen while this baby phone listens (its screen dark, maybe locked). Tapping opens the
     * app, which shows Allow and Deny; nothing is allowed from the notification itself.
     */
    @SuppressLint("MissingPermission") // Checked with areNotificationsEnabled.
    override fun showPairingRequest(title: String, body: String) {
        ensureChannels()
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setColor(toneColor(NoticeTone.ATTENTION))
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // Who asks isn't for a lock screen in a shared room.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openAppIntent(context, REQUEST_PAIRING))
            .setAutoCancel(true)
            .build()
        nm.notify(ID_PAIRING, notification)
    }

    override fun clearPairingRequest() = manager.cancel(ID_PAIRING)

    fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= 34) manager.canUseFullScreenIntent() else true

    /** Posted when the system restarted monitoring in the background and Android didn't let it resume. */
    @SuppressLint("MissingPermission")
    fun showStopped() {
        ensureChannels()
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setColor(ACCENT)
            .setContentTitle(context.getString(R.string.notification_stopped_title))
            .setContentText(context.getString(R.string.notification_stopped_text))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent(context, REQUEST_RESUME))
            .setAutoCancel(true)
            .build()
        nm.notify(ID_STOPPED, notification)
    }

    fun clearStopped() = manager.cancel(ID_STOPPED)

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_STATUS = "status"
        const val ID_NURSERY = 1
        const val ID_PARENT = 2
        const val ID_ALERT = 10
        const val ID_STOPPED = 11
        const val ID_PAIRING = 12
        const val ID_WARNING = 13
        const val ACCENT = 0xFFF4B968.toInt()
        private const val ATTENTION = 0xFFF28C38.toInt()
        private const val ALARM = 0xFFE5484D.toInt()

        /** Small-icon colour: calm (the app's moon), something needs a look, or an alarm. */
        fun toneColor(tone: NoticeTone): Int = when (tone) {
            NoticeTone.CALM -> ACCENT
            NoticeTone.ATTENTION -> ATTENTION
            NoticeTone.ALARM -> ALARM
        }

        /**
         * A notification button. Stop opens the app's confirmation (a stray tap must not end the night); the others
         * go straight to the session engine, also from the lock screen.
         */
        fun action(context: Context, action: NoticeAction, strings: NoticeStrings): NotificationCompat.Action {
            val intent = if (action == NoticeAction.STOP) {
                openAppIntent(context, REQUEST_STOP, confirmStop = true)
            } else {
                PendingIntent.getBroadcast(
                    context, REQUEST_ACTION + action.ordinal, NotificationActionReceiver.intent(context, action),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            return NotificationCompat.Action.Builder(0, strings.action(action), intent).build()
        }

        private const val REQUEST_OPEN = 1
        private const val REQUEST_ALERT = 2
        private const val REQUEST_RESUME = 3
        private const val REQUEST_PAIRING = 5
        const val REQUEST_STOP = 4
        private const val REQUEST_ACTION = 100

        fun openAppIntent(context: Context, request: Int = REQUEST_OPEN, alert: Boolean = false, confirmStop: Boolean = false): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(
                    when {
                        confirmStop -> MainActivity.ACTION_CONFIRM_STOP
                        alert -> MainActivity.ACTION_ALERT
                        else -> Intent.ACTION_MAIN
                    },
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
