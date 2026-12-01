package app.plainoss.speedometer.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** What the location permission allows. Speed needs [Precise]: approximate fixes are kilometres off. */
enum class LocationAccess { Precise, Approximate, None }

object LocationPermissions {
    /** Asked together so Android 12+ shows its Precise / Approximate choice. */
    val REQUEST: Array<String> = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun access(context: Context): LocationAccess = when {
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> LocationAccess.Precise
        granted(context, Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationAccess.Approximate
        else -> LocationAccess.None
    }

    /** Location services switched on in system settings. */
    fun isLocationEnabled(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    /** Notifications may be posted (always true before Android 13). */
    fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(context, Manifest.permission.POST_NOTIFICATIONS)

    /** This app's page in system settings, where a permanently denied permission can be granted. */
    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The system location switch. */
    fun locationSettingsIntent(): Intent =
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
