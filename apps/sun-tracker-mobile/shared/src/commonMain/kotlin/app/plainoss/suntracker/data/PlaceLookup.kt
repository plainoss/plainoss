package app.plainoss.suntracker.data

import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place

sealed interface LocationResult {
    data class Found(val place: Place) : LocationResult
    data object PermissionMissing : LocationResult
    data object Disabled : LocationResult
    data object Unavailable : LocationResult
}

/** Device location and address lookup, provided by the platform. */
interface PlaceLookup {
    /** False when the platform has no geocoder; map picking and coordinates still work. */
    val canSearchAddresses: Boolean

    fun hasLocationPermission(): Boolean

    /** The place where the device is, named from the geocoder when it can. */
    suspend fun currentPlace(): LocationResult

    /**
     * Addresses matching [query]; coordinates like "48.1, 11.5" are accepted directly.
     * Throws on geocoder/network failure or timeout so callers can distinguish errors from empty results.
     */
    suspend fun search(query: String): List<Place>

    /** A place for a point picked on the map, named from the geocoder when it can. */
    suspend fun placeAt(point: GeoPoint): Place
}
