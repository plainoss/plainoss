package app.plainoss.speedometer.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import app.plainoss.speedometer.speedometerApp
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Location foreground service that keeps the session measuring while Float is shown or a
 * trip records with the app in the background. Start it only from the visible app
 * ([start], [startFloat]): Android does not allow starting a location service from the
 * background, and the app never asks for background location.
 *
 * It is a LifecycleOwner and SavedStateRegistryOwner so the Float widget (a ComposeView in
 * a WindowManager overlay) can attach to it; see [app.plainoss.speedometer.surface.FloatHost].
 *
 * It stops itself when neither Float nor a trip needs it, and ends a trip that has been
 * stopped for 30 minutes without Float (the trip is saved, a notification says so).
 */
class TripService : LifecycleService(), SavedStateRegistryOwner {
    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val app get() = speedometerApp
    private lateinit var notification: TripNotification
    private var commandSeen = false
    private var stopping = false
    private var idleSinceMs: Long? = null
    private var lastNotifyMs = 0L

    override fun onCreate() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        super.onCreate()
        notification = TripNotification(this)
        app.session.hold(this)
        lifecycleScope.launch {
            combine(app.session.state, app.surfaces.float.showing) { state, showing -> state to showing }
                .collect { (state, showing) -> onState(state, showing) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            // The notification's Stop arrives with the app in the background: no need (and on
            // Android 12+ often no right) to enter the foreground again just to stop.
            commandSeen = true
            stopping = true
            app.surfaces.float.detach()
            lifecycleScope.launch {
                app.session.endTripUnattended()
                finish()
            }
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            finish()
            return START_NOT_STICKY
        }
        commandSeen = true
        stopping = false
        if (intent?.action == ACTION_FLOAT) app.surfaces.float.attach(this)
        onState(app.session.state.value, app.surfaces.float.showing.value)
        // Not sticky: a location service cannot be restarted from the background anyway.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        app.surfaces.float.detach()
        app.session.checkpoint()
        app.session.release(this)
        super.onDestroy()
    }

    private fun onState(state: SpeedState, floatShowing: Boolean) {
        if (!commandSeen || stopping) return
        if (state.trip.status == TripStatus.Idle && !floatShowing) {
            finish()
            return
        }
        if (stoppedTooLong(state, floatShowing)) {
            stopping = true
            lifecycleScope.launch {
                val finished = app.session.endTripUnattended()
                notification.showTripEnded(finished, app.session.state.value)
                finish()
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotifyMs >= NOTIFY_INTERVAL_MS) {
            lastNotifyMs = now
            notification.update(state, floatShowing)
        }
    }

    /** A recorded trip that has not moved for 30 minutes, with no Float on screen. */
    private fun stoppedTooLong(state: SpeedState, floatShowing: Boolean): Boolean {
        val idle = !floatShowing && when (state.trip.status) {
            TripStatus.Paused -> true
            TripStatus.Recording -> !state.moving
            TripStatus.Idle -> false
        }
        if (!idle) {
            idleSinceMs = null
            return false
        }
        val since = idleSinceMs ?: state.nowMs.also { idleSinceMs = it }
        return state.nowMs - since >= IDLE_STOP_MS
    }

    private fun enterForeground(): Boolean {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        return try {
            ServiceCompat.startForeground(
                this,
                TripNotification.ID_LIVE,
                notification.build(app.session.state.value, app.surfaces.float.showing.value),
                type,
            )
            true
        } catch (_: SecurityException) {
            // Location permission was revoked.
            false
        } catch (e: IllegalStateException) {
            // Started from the background (ForegroundServiceStartNotAllowedException on 12+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e !is ForegroundServiceStartNotAllowedException) throw e
            false
        }
    }

    private fun finish() {
        stopping = true
        app.surfaces.float.detach()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        /** A trip stopped this long without Float ends on its own. */
        const val IDLE_STOP_MS = 30 * 60 * 1000L
        private const val NOTIFY_INTERVAL_MS = 1_000L
        private const val ACTION_FLOAT = "app.plainoss.speedometer.action.FLOAT"
        private const val ACTION_STOP = "app.plainoss.speedometer.action.STOP"
        private const val REQUEST_STOP = 2

        /**
         * Keeps measuring in the background while a trip records. Call from the visible app only;
         * false when Android refused (started from the background, permission missing).
         */
        fun start(context: Context): Boolean = startForeground(context, Intent(context, TripService::class.java))

        /** Starts the service and asks the Float host to show its widget. Call from the visible app only. */
        fun startFloat(context: Context): Boolean =
            startForeground(context, Intent(context, TripService::class.java).setAction(ACTION_FLOAT))

        private fun startForeground(context: Context, intent: Intent): Boolean = try {
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (_: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (Android 12+) or background start limits.
            false
        } catch (_: SecurityException) {
            false
        }

        /** The notification's Stop: removes Float and ends the trip (saved when history is on). */
        fun stopIntent(context: Context): PendingIntent = PendingIntent.getService(
            context,
            REQUEST_STOP,
            Intent(context, TripService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
