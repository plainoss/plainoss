package app.plainoss.babymonitor.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Runtime permissions through the Activity Result API. The activity calls [attach] in onCreate; requests made
 * while no activity is attached (or while another prompt is showing) wait their turn.
 */
class AndroidPermissions(private val context: Context, private val activities: ActivityTracker) : Permissions {
    private val main = Handler(Looper.getMainLooper())
    private var launcher: ActivityResultLauncher<String>? = null
    private val queue = ArrayDeque<Pair<String, (Boolean) -> Unit>>()
    private var inFlight: Pair<String, (Boolean) -> Unit>? = null

    /** Registers the prompt launcher; must run before the activity is started. */
    fun attach(activity: ComponentActivity) {
        launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val done = inFlight
            inFlight = null
            done?.second?.invoke(granted || isGranted(done.first))
            next()
        }
        activity.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = next()
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                launcher = null
                // After a configuration change the recreated activity's launcher receives the prompt's result.
                // Otherwise answer with the current state so callers never hang.
                if (!activity.isChangingConfigurations) {
                    inFlight?.let { (p, cb) -> cb(isGranted(p)) }
                    inFlight = null
                }
            }
        })
    }

    override fun has(permission: Permission): Boolean = when (permission) {
        Permission.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= 33) isGranted(Manifest.permission.POST_NOTIFICATIONS)
            else NotificationManagerCompat.from(context).areNotificationsEnabled()
        else -> isGranted(manifestName(permission)!!)
    }

    override fun request(permission: Permission, callback: (Boolean) -> Unit) {
        main.post {
            if (has(permission)) return@post callback(true)
            val name = manifestName(permission)
            if (name == null) {
                // Notifications before Android 13 have no prompt: the user switches them on in settings.
                callback(false)
                return@post
            }
            queue.addLast(name to callback)
            next()
        }
    }

    private fun next() {
        if (inFlight != null) return
        val l = launcher ?: return
        val item = queue.removeFirstOrNull() ?: return
        inFlight = item
        try {
            l.launch(item.first)
        } catch (e: IllegalStateException) {
            inFlight = null
            item.second(isGranted(item.first))
        }
    }

    override fun canAskAgain(permission: Permission): Boolean {
        val name = manifestName(permission) ?: return false
        val activity = activities.current ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(activity, name)
    }

    override fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        start(intent)
    }

    override fun batteryOptimized(): Boolean =
        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    // Monitoring must survive Doze overnight; Play allows the direct prompt for apps whose core function needs it.
    @SuppressLint("BatteryLife")
    override fun requestBatteryExemption() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
        if (!start(direct)) start(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    override fun fullScreenAlertsAllowed(): Boolean? {
        if (Build.VERSION.SDK_INT < 34) return null
        return context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent()
    }

    override fun requestFullScreenAlerts() {
        if (Build.VERSION.SDK_INT < 34) return
        val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null))
        if (!start(intent)) openAppSettings()
    }

    private fun start(intent: Intent): Boolean {
        val activity = activities.current
        return try {
            if (activity != null) activity.startActivity(intent)
            else context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun isGranted(name: String) = ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED

    private fun manifestName(permission: Permission): String? = when (permission) {
        Permission.MICROPHONE -> Manifest.permission.RECORD_AUDIO
        Permission.CAMERA -> Manifest.permission.CAMERA
        Permission.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
    }
}
