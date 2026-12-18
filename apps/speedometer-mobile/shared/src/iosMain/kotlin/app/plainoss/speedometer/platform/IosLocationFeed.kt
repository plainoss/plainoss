package app.plainoss.speedometer.platform

import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationFeed
import app.plainoss.speedometer.location.Satellites
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withTimeoutOrNull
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
import platform.Foundation.timeIntervalSince1970
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.clock_gettime_nsec_np

/**
 * Monotonic milliseconds since boot including sleep time (`CLOCK_MONOTONIC_RAW` / `mach_continuous_time`),
 * matching Android's `SystemClock.elapsedRealtime()` so trip durations stay accurate across screen-off.
 */
fun uptimeMs(): Long = (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.toUInt()) / 1_000_000uL).toLong()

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
    private var temporaryAccuracyAsked = false
    private val servicesReady = CompletableDeferred<Unit>()
    private var refreshInFlight = false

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

    /** True when the user granted Approximate access and we haven't requested temporary full accuracy this launch. */
    val canRequestTemporaryFullAccuracy: Boolean
        get() = access() == LocationAccess.Approximate && !temporaryAccuracyAsked

    /** Shows the system prompt (once per install; later only the Settings app can change it). */
    fun requestPermission() {
        asked = true
        manager.requestWhenInUseAuthorization()
    }

    /** Asks Core Location for temporary full accuracy using `NSLocationTemporaryUsageDescriptionDictionary`. */
    fun requestTemporaryFullAccuracy(
        purposeKey: String = ACCURACY_PURPOSE_KEY,
        onComplete: () -> Unit = {},
    ) {
        temporaryAccuracyAsked = true
        if (manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy) {
            onComplete()
            return
        }
        manager.requestTemporaryFullAccuracyAuthorizationWithPurposeKey(purposeKey) { _ ->
            dispatch_async(dispatch_get_main_queue()) {
                onAuthorizationChanged?.invoke(true)
                onComplete()
            }
        }
    }

    override fun access(): LocationAccess = accessOf(manager.authorizationStatus, manager.accuracyAuthorization)

    /** The last known state of the system switch; refreshed off the main thread without blocking. */
    override fun isLocationEnabled(): Boolean {
        refreshServicesEnabled()
        return servicesEnabled
    }

    override suspend fun awaitReady() {
        withTimeoutOrNull(SERVICES_PROBE_TIMEOUT_MS) {
            servicesReady.await()
        }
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
        if (refreshInFlight) return
        refreshInFlight = true
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            val enabled = CLLocationManager.locationServicesEnabled()
            dispatch_async(dispatch_get_main_queue()) {
                refreshInFlight = false
                val changed = enabled != servicesEnabled
                servicesEnabled = enabled
                val firstProbe = !servicesReady.isCompleted
                if (firstProbe) {
                    servicesReady.complete(Unit)
                }
                if (changed && !firstProbe) {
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
        const val ACCURACY_PURPOSE_KEY = "SpeedMeasurement"
        private const val SERVICES_PROBE_TIMEOUT_MS = 250L

        fun accessOf(status: CLAuthorizationStatus, accuracy: CLAccuracyAuthorization): LocationAccess = when (status) {
            kCLAuthorizationStatusAuthorizedWhenInUse, kCLAuthorizationStatusAuthorizedAlways ->
                if (accuracy == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy) LocationAccess.Precise else LocationAccess.Approximate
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
