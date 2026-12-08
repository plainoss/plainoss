package app.plainoss.suntracker.platform

import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.TimeZoneMap
import app.plainoss.suntracker.geo.TimeZoneResolver
import app.plainoss.suntracker.resources.Res
import app.plainoss.suntracker.resources.place_current_location
import app.plainoss.suntracker.resources.place_dropped_pin
import app.plainoss.suntracker.resources.place_unnamed
import app.plainoss.suntracker.state.Place
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.getString
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.CLPlacemark
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyHundredMeters
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSTimeZone
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSinceDate
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import kotlin.coroutines.resume

/**
 * Device location and address lookup with Core Location: [CLLocationManager] for the fix and
 * [CLGeocoder] for names and search. Mirrors the Android app's `AndroidPlaceLookup`, including
 * the offline time zone map (`tzmap.bin`, bundled into the app from the Android assets).
 * Create and use it on the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class IosPlaceLookup : PlaceLookup {
    private val delegate = LocationDelegate()
    private val manager = CLLocationManager().apply {
        delegate = this@IosPlaceLookup.delegate
        desiredAccuracy = kCLLocationAccuracyHundredMeters
    }

    override val canSearchAddresses: Boolean = true

    override fun hasLocationPermission(): Boolean = when (manager.authorizationStatus) {
        kCLAuthorizationStatusAuthorizedWhenInUse, kCLAuthorizationStatusAuthorizedAlways -> true
        else -> false
    }

    /**
     * Shows the system location prompt if it was never shown, then calls [onDecided]. iOS asks
     * only once; after a denial only the Settings app can grant access, so [onDecided] runs at once.
     */
    fun requestPermission(onDecided: () -> Unit) {
        if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) {
            onDecided()
            return
        }
        delegate.onAuthorizationDecided = onDecided
        manager.requestWhenInUseAuthorization()
    }

    override suspend fun currentPlace(): LocationResult = withContext(Dispatchers.Main) {
        if (!hasLocationPermission()) {
            val denied = manager.authorizationStatus == kCLAuthorizationStatusDenied
            val servicesEnabled = if (denied) {
                withContext(Dispatchers.Default) { CLLocationManager.locationServicesEnabled() }
            } else {
                true
            }
            return@withContext if (denied && !servicesEnabled) LocationResult.Disabled else LocationResult.PermissionMissing
        }
        val cached = manager.location
        val recent = cached?.takeIf { NSDate().timeIntervalSinceDate(it.timestamp) < RECENT_FIX_SECONDS }
        val location = recent ?: withTimeoutOrNull(FIX_TIMEOUT_MILLIS) { requestFix() } ?: cached
            ?: return@withContext LocationResult.Unavailable
        val point = location.coordinate.useContents { GeoPoint(latitude, longitude) }
        val placemark = reverse(point)
        LocationResult.Found(
            Place(
                name = placemark?.let { shortName(it) } ?: getString(Res.string.place_current_location),
                detail = placemark?.let(::detailLine) ?: formatCoordinates(point),
                point = point,
                // The device clock already knows the right zone for where the phone is.
                zoneId = NSTimeZone.localTimeZone.name,
            ),
        )
    }

    private suspend fun requestFix(): CLLocation? = suspendCancellableCoroutine { cont ->
        val waiter: (CLLocation?) -> Unit = { location -> if (cont.isActive) cont.resume(location) }
        delegate.fixWaiters += waiter
        cont.invokeOnCancellation {
            dispatch_async(dispatch_get_main_queue()) { delegate.fixWaiters.remove(waiter) }
        }
        manager.requestLocation()
    }

    override suspend fun search(query: String): List<Place> {
        val text = query.trim()
        if (text.length < 2) return emptyList()
        GeoPoint.parse(text)?.let { point -> return listOf(placeFor(point, reverse(point))) }
        val placemarks = geocode { geocoder, done -> geocoder.geocodeAddressString(text) { marks, _ -> done(marks) } }
        return placemarks.take(MAX_RESULTS)
            .mapNotNull { mark -> mark.location?.coordinate?.useContents { GeoPoint(latitude, longitude) }?.let { it to mark } }
            .map { (point, mark) -> placeFor(point, mark) }
            .distinctBy { it.key }
    }

    override suspend fun placeAt(point: GeoPoint): Place = placeFor(point, reverse(point))

    private suspend fun placeFor(point: GeoPoint, placemark: CLPlacemark?): Place = Place(
        name = placemark?.let { shortName(it) } ?: getString(Res.string.place_dropped_pin),
        detail = placemark?.let(::detailLine) ?: formatCoordinates(point),
        point = point,
        // The first lookup reads the map file; keep it off the main thread.
        zoneId = withContext(Dispatchers.IO) { zoneFor(point, placemark?.ISOcountryCode) },
    )

    private fun zoneFor(point: GeoPoint, countryCode: String?): String {
        val mapped = zoneMap?.zoneAt(point)
        // A zone newer than the system's time zone database would silently fall back to UTC.
        if (mapped != null && runCatching { kotlinx.datetime.TimeZone.of(mapped) }.isSuccess) return mapped
        return TimeZoneResolver.resolve(point, countryCode)
    }

    private suspend fun reverse(point: GeoPoint): CLPlacemark? =
        geocode { geocoder, done -> geocoder.reverseGeocodeLocation(CLLocation(point.latitude, point.longitude)) { marks, _ -> done(marks) } }
            .firstOrNull()

    /** Runs one geocoder request on the main thread; a fresh [CLGeocoder] each time, as each handles one request at a time. */
    private suspend fun geocode(block: (CLGeocoder, (List<*>?) -> Unit) -> Unit): List<CLPlacemark> = withContext(Dispatchers.Main) {
        withTimeoutOrNull(GEOCODE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { cont ->
                val geocoder = CLGeocoder()
                cont.invokeOnCancellation { geocoder.cancelGeocode() }
                block(geocoder) { marks -> if (cont.isActive) cont.resume(marks.orEmpty().filterIsInstance<CLPlacemark>()) }
            }
        }.orEmpty()
    }

    private suspend fun shortName(p: CLPlacemark): String =
        listOfNotNull(p.name?.takeUnless { it == p.subThoroughfare }, p.locality, p.subAdministrativeArea, p.administrativeArea, p.country)
            .firstOrNull { it.isNotBlank() && !it.all { c -> c.isDigit() } } ?: getString(Res.string.place_unnamed)

    private fun detailLine(p: CLPlacemark): String =
        listOfNotNull(p.name, p.locality, p.administrativeArea, p.country).filter { it.isNotBlank() }.distinct().joinToString(", ")

    private fun formatCoordinates(p: GeoPoint) = Format.coordinates(p.latitude, p.longitude)

    private companion object {
        const val MAX_RESULTS = 8
        const val RECENT_FIX_SECONDS = 10 * 60.0
        const val FIX_TIMEOUT_MILLIS = 8_000L
        const val GEOCODE_TIMEOUT_MILLIS = 6_000L

        /** The offline boundary map, shared with the Android app; null if the bundle lacks it. */
        val zoneMap: TimeZoneMap? by lazy {
            runCatching {
                val path = NSBundle.mainBundle.pathForResource("tzmap", "bin") ?: return@runCatching null
                NSData.dataWithContentsOfFile(path)?.toByteArray()?.let(::TimeZoneMap)
            }.getOrNull()
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}

private class LocationDelegate : NSObject(), CLLocationManagerDelegateProtocol {
    var onAuthorizationDecided: (() -> Unit)? = null
    val fixWaiters = mutableListOf<(CLLocation?) -> Unit>()

    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
        if (manager.authorizationStatus == kCLAuthorizationStatusNotDetermined) return
        val callback = onAuthorizationDecided ?: return
        onAuthorizationDecided = null
        callback()
    }

    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
        deliver(didUpdateLocations.lastOrNull() as? CLLocation)
    }

    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
        deliver(null)
    }

    private fun deliver(location: CLLocation?) {
        val waiters = fixWaiters.toList()
        fixWaiters.clear()
        waiters.forEach { it(location) }
    }
}
