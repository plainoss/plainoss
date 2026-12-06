package app.plainoss.speedometer.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import app.plainoss.speedometer.core.LocationSample
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * GNSS fixes straight from the GPS provider at 1 Hz (no Play services). The flow registers
 * on collection and unregisters when the collector stops; it ends quietly if the
 * permission is missing.
 */
class GpsLocationSource(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(LocationManager::class.java)

    // Callers check LocationPermissions first; a SecurityException just ends the flow.
    @SuppressLint("MissingPermission")
    fun fixes(): Flow<LocationSample> = callbackFlow {
        val listener = LocationListenerCompat { location -> trySend(location.toSample()) }
        val request = LocationRequestCompat.Builder(INTERVAL_MS)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(INTERVAL_MS)
            .build()
        val registered = manager != null && try {
            LocationManagerCompat.requestLocationUpdates(
                manager, LocationManager.GPS_PROVIDER, request, ContextCompat.getMainExecutor(app), listener,
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            // No GPS provider on this device.
            false
        }
        if (!registered) {
            close()
            return@callbackFlow
        }
        awaitClose { LocationManagerCompat.removeUpdates(manager, listener) }
    }

    companion object {
        const val INTERVAL_MS = 1_000L
    }
}

/** Converts a platform fix for the engine; absent optional values become null. */
internal fun Location.toSample(): LocationSample {
    val msl = LocationCompat.hasMslAltitude(this)
    return LocationSample(
        elapsedMs = elapsedRealtimeNanos / 1_000_000,
        lat = latitude,
        lon = longitude,
        hAccM = if (hasAccuracy()) accuracy.toDouble() else UNKNOWN_ACCURACY,
        speedMps = if (hasSpeed()) speed.toDouble() else null,
        speedAccMps = if (LocationCompat.hasSpeedAccuracy(this)) LocationCompat.getSpeedAccuracyMetersPerSecond(this).toDouble() else null,
        bearingDeg = if (hasBearing()) bearing.toDouble() else null,
        bearingAccDeg = if (LocationCompat.hasBearingAccuracy(this)) LocationCompat.getBearingAccuracyDegrees(this).toDouble() else null,
        // Older devices only report height above the WGS84 ellipsoid; close enough for a trip readout.
        altMslM = when {
            msl -> LocationCompat.getMslAltitudeMeters(this)
            hasAltitude() -> altitude
            else -> null
        },
        vAccM = when {
            msl && LocationCompat.hasMslAltitudeAccuracy(this) -> LocationCompat.getMslAltitudeAccuracyMeters(this).toDouble()
            LocationCompat.hasVerticalAccuracy(this) -> LocationCompat.getVerticalAccuracyMeters(this).toDouble()
            else -> null
        },
    )
}

/** Used when a fix carries no accuracy: too coarse for position-based speed. */
private const val UNKNOWN_ACCURACY = 50.0
