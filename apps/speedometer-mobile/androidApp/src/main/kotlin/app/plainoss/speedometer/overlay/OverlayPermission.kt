package app.plainoss.speedometer.overlay

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/** Android's "Display over other apps" permission, which Float needs. */
object OverlayPermission {
    fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** The system page with this app's switch. */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))

    /**
     * Calls [onChange] on the main thread whenever the permission is switched for this app
     * (granted in settings, or revoked while Float runs). Close the result to stop watching.
     */
    fun watch(context: Context, onChange: () -> Unit): AutoCloseable {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return AutoCloseable { }
        val main = Handler(Looper.getMainLooper())
        // canDrawOverlays can lag the app-op change by a moment; check again shortly after.
        val listener = AppOpsManager.OnOpChangedListener { _, packageName ->
            if (packageName == context.packageName) {
                main.post(onChange)
                main.postDelayed(onChange, RECHECK_MS)
            }
        }
        @Suppress("DEPRECATION") // The string-op variant is the only one on API 26.
        appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, context.packageName, listener)
        return AutoCloseable {
            appOps.stopWatchingMode(listener)
            main.removeCallbacksAndMessages(null)
        }
    }

    private const val RECHECK_MS = 400L
}
