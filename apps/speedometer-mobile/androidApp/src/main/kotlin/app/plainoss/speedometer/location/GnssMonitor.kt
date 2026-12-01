package app.plainoss.speedometer.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.GnssStatusCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Satellites used in the current fix and in view, for "Searching · 4 of 11". */
data class Satellites(val used: Int, val visible: Int)

/** GNSS status callbacks as a flow; ends quietly when unsupported or not permitted. */
class GnssMonitor(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(LocationManager::class.java)

    // Callers check LocationPermissions first; a SecurityException just ends the flow.
    @SuppressLint("MissingPermission")
    fun satellites(): Flow<Satellites> = callbackFlow {
        val callback = object : GnssStatusCompat.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatusCompat) {
                var used = 0
                for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
                trySend(Satellites(used, status.satelliteCount))
            }
        }
        val registered = manager != null && try {
            LocationManagerCompat.registerGnssStatusCallback(manager, ContextCompat.getMainExecutor(app), callback)
        } catch (_: SecurityException) {
            false
        }
        if (!registered) {
            close()
            return@callbackFlow
        }
        awaitClose { LocationManagerCompat.unregisterGnssStatusCallback(manager, callback) }
    }
}
