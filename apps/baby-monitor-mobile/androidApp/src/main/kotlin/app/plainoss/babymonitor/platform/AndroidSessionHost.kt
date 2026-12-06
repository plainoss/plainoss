package app.plainoss.babymonitor.platform

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import app.plainoss.babymonitor.service.MonitorService
import app.plainoss.babymonitor.service.NurseryService
import app.plainoss.babymonitor.service.ParentService

/**
 * Starts and stops the foreground services. The engines call [startNursery] / [startParent] from a user tap
 * (app in the foreground), as Android 14+ requires for microphone services and Android 17 for background audio.
 */
class AndroidSessionHost(private val context: Context, private val notifier: AndroidNotifier) : SessionHost {
    private val main = Handler(Looper.getMainLooper())

    @Volatile var babyName: String = ""
        private set
    @Volatile var cameraOn: Boolean = false
        private set

    override fun startNursery(babyName: String) {
        this.babyName = babyName
        cameraOn = false
        start(NurseryService::class.java, NurseryService.instance)
    }

    override fun updateNursery(cameraOn: Boolean) {
        this.cameraOn = cameraOn
        main.post { NurseryService.instance?.refresh() }
    }

    override fun startParent(babyName: String) {
        this.babyName = babyName
        start(ParentService::class.java, ParentService.instance)
    }

    override fun stop() {
        main.post {
            context.stopService(Intent(context, NurseryService::class.java))
            context.stopService(Intent(context, ParentService::class.java))
            cameraOn = false
        }
    }

    private fun start(service: Class<out MonitorService>, running: MonitorService?) {
        notifier.clearStopped()
        // The system restarted the service and it is resuming the session from its onStartCommand (possibly in
        // the background, where starting it again isn't allowed): it is already in the foreground.
        if (running != null && running.resuming) {
            main.post { running.refresh() }
            return
        }
        main.post {
            try {
                ContextCompat.startForegroundService(context, Intent(context, service))
            } catch (e: Exception) {
                // ForegroundServiceStartNotAllowedException when not started from the foreground. The session still
                // runs while the app is visible; the parent's connection-lost alarm covers the rest.
                Log.w("SessionHost", "can't start ${service.simpleName}", e)
            }
        }
    }
}
