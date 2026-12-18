package app.plainoss.suntracker.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.TimeZoneMap
import app.plainoss.suntracker.geo.TimeZoneResolver
import app.plainoss.suntracker.state.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Device location and address lookup using only platform APIs: [LocationManager] and
 * [Geocoder]. No Play Services, no API keys. Address search needs the platform's geocoder
 * backend; when it is missing the app still works with map picking and coordinates.
 */
class AndroidPlaceLookup(private val context: Context) : PlaceLookup {
    private val locationManager = context.getSystemService(LocationManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    override val canSearchAddresses: Boolean get() = Geocoder.isPresent()

    override fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // Checked by hasLocationPermission().
    override suspend fun currentPlace(): LocationResult {
        if (!hasLocationPermission()) return LocationResult.PermissionMissing
        val manager = locationManager ?: return LocationResult.Unavailable
        if (!LocationManagerCompat.isLocationEnabled(manager)) return LocationResult.Disabled
        val providers = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < RECENT_FIX_MILLIS }
            .minByOrNull { it.accuracy }
        val location = recent ?: providers.firstNotNullOfOrNull { provider ->
            withTimeoutOrNull(FIX_TIMEOUT_MILLIS) { currentLocation(manager, provider) }
        } ?: providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        location ?: return LocationResult.Unavailable
        val point = GeoPoint(location.latitude, location.longitude)
        val address = reverse(point)
        // The device clock already knows the right zone for where the phone is.
        val zone = TimeZone.getDefault().id
        return LocationResult.Found(
            Place(
                name = address?.let { shortName(it) } ?: context.getString(R.string.place_current_location),
                detail = address?.let(::detailLine) ?: formatCoordinates(point),
                point = point,
                zoneId = zone,
            ),
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, executor) { cont.resume(it) }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }

    /** Addresses matching [query]; coordinates like "48.1, 11.5" are accepted directly. */
    override suspend fun search(query: String): List<Place> {
        val text = query.trim()
        if (text.length < 2) return emptyList()
        GeoPoint.parse(text)?.let { point -> return listOf(placeFor(point, reverse(point))) }
        if (!canSearchAddresses) return emptyList()
        val addresses = geocodeOrThrow { geocoder, done, onError ->
            if (Build.VERSION.SDK_INT >= 33) {
                geocoder.getFromLocationName(text, MAX_RESULTS, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) = done(addresses)
                    override fun onError(errorMessage: String?) = onError(IOException(errorMessage ?: "Geocode failed"))
                })
            } else {
                @Suppress("DEPRECATION")
                done(geocoder.getFromLocationName(text, MAX_RESULTS).orEmpty())
            }
        }
        return addresses.filter { it.hasLatitude() && it.hasLongitude() }
            .map { placeFor(GeoPoint(it.latitude, it.longitude), it) }
            .distinctBy { it.key }
    }

    /** A place for a point picked on the map, named from the geocoder when it can. */
    override suspend fun placeAt(point: GeoPoint): Place = placeFor(point, reverse(point))

    private suspend fun placeFor(point: GeoPoint, address: Address?): Place = Place(
        name = address?.let { shortName(it) } ?: context.getString(R.string.place_dropped_pin),
        detail = address?.let(::detailLine) ?: formatCoordinates(point),
        point = point,
        // The first lookup reads the map asset; keep it off the main thread.
        zoneId = withContext(Dispatchers.IO) { zoneFor(point, address?.countryCode) },
    )

    /** Offline boundary map first; the coarse country-based guess only if the map is unusable. */
    private val zoneMap: TimeZoneMap? by lazy {
        runCatching { context.assets.open(ZONE_MAP_ASSET).use { TimeZoneMap(it.readBytes()) } }.getOrNull()
    }

    internal fun zoneFor(point: GeoPoint, countryCode: String?): String {
        val mapped = zoneMap?.zoneAt(point)
        // A zone newer than the phone's time zone database would silently fall back to UTC.
        if (mapped != null && runCatching { kotlinx.datetime.TimeZone.of(mapped) }.isSuccess) return mapped
        return TimeZoneResolver.resolve(point, countryCode)
    }

    private suspend fun reverse(point: GeoPoint): Address? {
        if (!canSearchAddresses) return null
        return runCatching {
            geocodeOrThrow { geocoder, done, onError ->
                if (Build.VERSION.SDK_INT >= 33) {
                    geocoder.getFromLocation(point.latitude, point.longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) = done(addresses)
                        override fun onError(errorMessage: String?) = onError(IOException(errorMessage ?: "Reverse geocode failed"))
                    })
                } else {
                    @Suppress("DEPRECATION")
                    done(geocoder.getFromLocation(point.latitude, point.longitude, 1).orEmpty())
                }
            }
        }.getOrNull()?.firstOrNull()
    }

    private suspend fun geocodeOrThrow(
        block: (Geocoder, (List<Address>) -> Unit, (Throwable) -> Unit) -> Unit,
    ): List<Address> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(GEOCODE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { cont ->
                val geocoder = Geocoder(context, Locale.getDefault())
                runCatching {
                    block(
                        geocoder,
                        { if (cont.isActive) cont.resume(it) },
                        { err -> if (cont.isActive) cont.resumeWithException(err) },
                    )
                }.onFailure { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
            }
        } ?: throw IOException("Geocoder timed out")
    }

    private fun shortName(a: Address): String =
        listOfNotNull(a.featureName?.takeUnless { it == a.subThoroughfare || it.isBlank() }, a.locality, a.subAdminArea, a.adminArea, a.countryName)
            .firstOrNull { it.isNotBlank() && !it.all { c -> c.isDigit() } } ?: context.getString(R.string.place_unnamed)

    private fun detailLine(a: Address): String {
        val line = (0..a.maxAddressLineIndex).mapNotNull { a.getAddressLine(it) }.joinToString(", ")
        return line.ifBlank { listOfNotNull(a.locality, a.adminArea, a.countryName).joinToString(", ") }
    }

    private fun formatCoordinates(p: GeoPoint) = Format.coordinates(p.latitude, p.longitude)

    private companion object {
        const val MAX_RESULTS = 8
        const val RECENT_FIX_MILLIS = 10 * 60_000L
        const val FIX_TIMEOUT_MILLIS = 8_000L
        const val GEOCODE_TIMEOUT_MILLIS = 6_000L
        const val ZONE_MAP_ASSET = "tzmap.bin"
    }
}
