package app.plainoss.babymonitor.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.plainoss.babymonitor.MonitorApplication
import app.plainoss.babymonitor.session.NoticeAction

/**
 * Notification buttons on the parent phone ("I'm going", "Pause alerts 5 min", "Mute 30 min", "Unmute"). They work
 * from the lock screen and call the running session directly; Stop goes through the app's confirmation instead.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.removePrefix(PREFIX)?.let { name -> NoticeAction.entries.firstOrNull { it.name == name } } ?: return
        val app = context.applicationContext as MonitorApplication
        val parent = app.controller.state.value.parent
        if (parent == null) {
            Log.i(TAG, "$action: no parent session running")
            return
        }
        // Broadcasts arrive on the main thread, where the engines run.
        when (action) {
            NoticeAction.GOING -> parent.acknowledgeAlert()
            NoticeAction.PAUSE -> parent.snooze()
            NoticeAction.MUTE -> parent.setSoundMuted(true)
            NoticeAction.UNMUTE -> parent.setSoundMuted(false)
            NoticeAction.STOP -> Unit // opens the app's confirmation, never a broadcast
        }
    }

    companion object {
        private const val TAG = "NotificationAction"
        private const val PREFIX = "app.plainoss.babymonitor.action.NOTICE_"

        fun intent(context: Context, action: NoticeAction): Intent =
            Intent(context, NotificationActionReceiver::class.java).setAction(PREFIX + action.name)
    }
}
