package app.plainoss.babymonitor.service

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import app.plainoss.babymonitor.MonitorApplication
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.PhoneMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps a monitoring session alive with the screen off: foreground notification, a partial wake lock (audio and
 * the signalling socket keep running in Doze's maintenance-free periods) and a Wi‑Fi lock (no power-save latency).
 *
 * The session itself lives in [app.plainoss.babymonitor.session.AppController]; this service only holds the
 * process in the foreground. START_STICKY: when Android ends the process to free memory while a session runs, it
 * restarts the service with a null intent a moment later, and only then does the session continue by itself
 * ([app.plainoss.babymonitor.session.AppController.resumeAfterSystemRestart]: the same session, recently alive).
 * Opening the app never resumes anything. Microphone services can't be started from the background on Android 14+;
 * then the user gets a notification instead of a crash, and the app's mode screen says the session stopped.
 */
abstract class MonitorService : Service() {
    protected val app get() = application as MonitorApplication
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var inForeground = false

    /** True while [onStartCommand] resumes a session after a system restart. */
    @Volatile var resuming = false
        private set

    protected abstract val mode: PhoneMode
    protected abstract val notificationId: Int
    protected abstract fun foregroundTypes(): Int
    protected abstract fun buildNotification(): Notification

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "babymonitor:${mode.name.lowercase()}").apply {
            setReferenceCounted(false)
        }
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        val wifiMode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wifi.createWifiLock(wifiMode, "babymonitor:${mode.name.lowercase()}").apply {
            setReferenceCounted(false)
            acquire()
        }
        // The wake lock is renewed while the service runs, so it can't leak past a crash for long.
        scope.launch {
            while (isActive) {
                wakeLock?.acquire(WAKE_LOCK_MS)
                delay(WAKE_LOCK_MS / 2)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val restarted = intent == null
        if (!enterForeground()) {
            // Not allowed to run in the foreground from here (system restart in the background on Android 14+,
            // or a permission was revoked). Tell the user instead of crashing; tapping resumes the session.
            if (restarted) tellStopped()
            stopSelf()
            return START_NOT_STICKY
        }
        if (restarted) {
            Log.i(TAG, "restarted by the system; resuming the ${mode.name.lowercase()} session if it was just running")
            resuming = true
            val resumed = try {
                app.controller.resumeAfterSystemRestart(mode)
            } finally {
                resuming = false
            }
            when (resumed) {
                AppController.Resume.RESUMED -> Unit
                AppController.Resume.NOTHING -> {
                    stopSelf()
                    return START_NOT_STICKY
                }
                // A session ran and can't go on: monitoring stopped by itself, which nobody may sleep through.
                AppController.Resume.STOPPED -> {
                    tellStopped()
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    /** "Monitoring stopped": the notification, with a warning sound and vibration so it gets noticed. */
    private fun tellStopped() {
        app.notifier.showStopped()
        runCatching { app.platform.sound.chime(AlarmKind.WARNING) }
        runCatching { app.platform.device.vibrate(longArrayOf(0, 400, 200, 400)) }
    }

    /** Re-posts the notification (and the foreground types) after the session state changed. */
    fun refresh() {
        if (inForeground) enterForeground()
    }

    private fun enterForeground(): Boolean = try {
        app.notifier.ensureChannels()
        ServiceCompat.startForeground(this, notificationId, buildNotification(), foregroundTypes())
        inForeground = true
        true
    } catch (e: Exception) {
        // ForegroundServiceStartNotAllowedException, SecurityException (missing while-in-use permission), …
        Log.w(TAG, "can't enter the foreground", e)
        false
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        inForeground = false
        super.onDestroy()
    }

    private companion object {
        const val TAG = "MonitorService"
        const val WAKE_LOCK_MS = 60 * 60 * 1000L
    }
}
