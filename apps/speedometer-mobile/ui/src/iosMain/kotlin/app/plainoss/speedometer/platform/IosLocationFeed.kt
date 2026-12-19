package app.plainoss.speedometer.platform

import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationFeed
import app.plainoss.speedometer.location.Satellites
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLActivityTypeAutomotiveNavigation
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLDistanceFilterNone
import platform.CoreLocation.kCLLocationAccuracyBestForNavigation
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSProcessInfo
import platform.Foundation.timeIntervalSince1970
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

/** Monotonic milliseconds since boot (sleep excluded), the clock the speed engine runs on. */
fun uptimeMs(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()

/** Epoch milliseconds. */
fun epochMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

/**
 * Core Location fixes for the speed engine: best-for-navigation accuracy, every update (about
 * 1 Hz from GPS), only while collected and only in the foreground (no background mode). iOS
 * reports no satellite counts. All calls on the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class IosLocationFeed : LocationFeed {
    private val manager = CLLocationManager()
    private val delegate = Delegate()
    private var fixChannel: SendChannel<LocationSample>? = null
    private var asked = false

    @Volatile
    private var servicesEnabled = true

    /** Called on the main thread when the permission changed, with true after our own request. */
    var onAuthorizationChanged: ((afterRequest: Boolean) -> Unit)? = null

    /** Called on the main thread when the system-wide Location Services toggle changes. */
    var onServicesEnabledChanged: ((Boolean) -> Unit)? = null

    init {
        manager.delegate = delegate
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = CLActivityTypeAutomotiveNavigation
        manager.pausesLocationUpdatesAutomatically = false
        refreshServicesEnabled()
    }

    /** True until the user answered the system prompt once. */
    val canAsk: Boolean get() = manager.authorizationStatus == kCLAuthorizationStatusNotDetermined

    /** Shows the system prompt (once per install; later only the Settings app can change it). */
    fun requestPermission() {
        asked = true
        manager.requestWhenInUseAuthorization()
    }

    override fun access(): LocationAccess = accessOf(manager.authorizationStatus, manager.accuracyAuthorization)

    /** The last known state of the system switch; refreshed off the main thread, as Apple asks. */
    override fun isLocationEnabled(): Boolean {
        refreshServicesEnabled()
        return servicesEnabled
    }

    override fun fixes(): Flow<LocationSample> = callbackFlow {
        fixChannel = channel
        manager.startUpdatingLocation()
        awaitClose {
            manager.stopUpdatingLocation()
            if (fixChannel === channel) fixChannel = null
        }
    }

    override fun satellites(): Flow<Satellites> = emptyFlow()

    private fun refreshServicesEnabled() {
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            val enabled = CLLocationManager.locationServicesEnabled()
            dispatch_async(dispatch_get_main_queue()) {
                if (enabled != servicesEnabled) {
                    servicesEnabled = enabled
                    onServicesEnabledChanged?.invoke(enabled)
                }
            }
        }
    }

    private inner class Delegate : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            val channel = fixChannel ?: return
            didUpdateLocations.filterIsInstance<CLLocation>().forEach { location ->
                location.toSample()?.let { channel.trySend(it) }
            }
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            // kCLErrorLocationUnknown is transient; denial arrives as an authorization change.
        }

        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            refreshServicesEnabled()
            onAuthorizationChanged?.invoke(asked)
        }
    }

    companion object {
        fun accessOf(status: CLAuthorizationStatus, accuracy: CLAccuracyAuthorization): LocationAccess = when (status) {
            kCLAuthorizationStatusAuthorizedWhenInUse, kCLAuthorizationStatusAuthorizedAlways ->
                if (accuracy == platform.CoreLocation.CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy) LocationAccess.Precise else LocationAccess.Approximate
            else -> LocationAccess.None
        }
    }
}

/** Converts a Core Location fix for the engine; negative accuracies mean "not available". */
@OptIn(ExperimentalForeignApi::class)
internal fun CLLocation.toSample(): LocationSample? {
    if (horizontalAccuracy < 0) return null
    val ageMs = ((NSDate().timeIntervalSince1970 - timestamp.timeIntervalSince1970) * 1000).toLong()
    val (lat, lon) = coordinate.useContents { latitude to longitude }
    return LocationSample(
        elapsedMs = uptimeMs() - ageMs.coerceAtLeast(0),
        lat = lat,
        lon = lon,
        hAccM = horizontalAccuracy,
        speedMps = speed.takeIf { it >= 0 },
        speedAccMps = speedAccuracy.takeIf { it >= 0 && speed >= 0 },
        bearingDeg = course.takeIf { it >= 0 },
        bearingAccDeg = courseAccuracy.takeIf { it >= 0 && course >= 0 },
        // Core Location's altitude is above mean sea level.
        altMslM = altitude.takeIf { verticalAccuracy > 0 },
        vAccM = verticalAccuracy.takeIf { it > 0 },
    )
}
