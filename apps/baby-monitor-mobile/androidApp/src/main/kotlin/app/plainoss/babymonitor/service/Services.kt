package app.plainoss.babymonitor.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.plainoss.babymonitor.R
import app.plainoss.babymonitor.platform.AndroidNotifier
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.session.NurseryUi
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.session.StatusNotice
import app.plainoss.babymonitor.session.nurseryNotice
import app.plainoss.babymonitor.session.parentNotice
import app.plainoss.babymonitor.ui.LocalizedNoticeStrings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.Date

/**
 * Re-evaluates the notification now and then, so times that pass ("muted until 02:40") update without the session
 * changing. The notification is only re-posted when its content changes.
 */
private val ticker: Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(15_000)
    }
}

/**
 * The ongoing notification from a [StatusNotice]: calm and silent (low-importance channel, alerts only once), readable
 * on the lock screen, with a system-drawn timer instead of per-second updates.
 */
internal fun statusNotification(context: Context, notice: StatusNotice, strings: NoticeStrings): Notification {
    val builder = NotificationCompat.Builder(context, AndroidNotifier.CHANNEL_STATUS)
        .setSmallIcon(R.drawable.ic_stat_moon)
        .setColor(AndroidNotifier.toneColor(notice.tone))
        .setContentTitle(notice.title)
        .setContentText(notice.text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(AndroidNotifier.openAppIntent(context))
    if (notice.chronometerAt > 0) {
        builder.setWhen(notice.chronometerAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(notice.countDown)
    } else {
        builder.setShowWhen(false)
    }
    notice.actions.forEach { builder.addAction(AndroidNotifier.action(context, it, strings)) }
    return builder.build()
}

/** The nursery phone's microphone (and, while a parent watches, camera) service. */
class NurseryService : MonitorService() {
    override val mode = PhoneMode.BABY
    override val notificationId = AndroidNotifier.ID_NURSERY
    private var notice: StatusNotice? = null
    private var everConnected = false

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        instance = this
        scope.launch {
            val ui = app.controller.state.flatMapLatest { it.nursery?.ui ?: flowOf(NurseryUi()) }
            combine(ui, LocalizedNoticeStrings.version) { u, _ ->
                everConnected = everConnected || u.connected
                nurseryNotice(u, app.sessionHost.babyName, app.noticeStrings, everConnected)
            }
                .distinctUntilChanged()
                .collect {
                    notice = it
                    refresh()
                }
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Microphone always; camera too when the permission is granted. Declaring the camera type up front (from the
     * foreground) is what lets the camera open later with the screen off: Android 14+ doesn't allow adding a
     * while-in-use type from the background.
     */
    @SuppressLint("InlinedApi") // ServiceCompat ignores types on versions without them.
    override fun foregroundTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return types
    }

    override fun buildNotification(): Notification {
        // Stopping asks for confirmation in the app, so a stray tap can't end the night's monitoring.
        val n = notice ?: nurseryNotice(NurseryUi(), app.sessionHost.babyName, app.noticeStrings, everConnected = false)
        return statusNotification(this, n, app.noticeStrings)
    }

    companion object {
        @Volatile var instance: NurseryService? = null
            private set
    }
}

/** The parent phone's service: keeps the signalling socket, the alarm and live sound running in the background. */
class ParentService : MonitorService() {
    override val mode = PhoneMode.PARENT
    override val notificationId = AndroidNotifier.ID_PARENT
    private var notice: StatusNotice? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        instance = this
        scope.launch {
            val ui = app.controller.state.flatMapLatest { it.parent?.ui ?: flowOf(ParentUi()) }
            combine(ui, ticker, LocalizedNoticeStrings.version) { u, _, _ -> notice(u) }
                .distinctUntilChanged()
                .collect {
                    notice = it
                    refresh()
                }
        }
    }

    private fun notice(u: ParentUi): StatusNotice {
        val format = DateFormat.getTimeFormat(this)
        return parentNotice(u, app.sessionHost.babyName, System.currentTimeMillis(), app.noticeStrings) { format.format(Date(it)) }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    @SuppressLint("InlinedApi")
    override fun foregroundTypes(): Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK

    override fun buildNotification(): Notification = statusNotification(this, notice ?: notice(ParentUi()), app.noticeStrings)

    companion object {
        @Volatile var instance: ParentService? = null
            private set
    }
}
