package app.plainoss.suntracker.geo

import app.plainoss.suntracker.core.SunCalendar

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_M = 6_371_008.8
private const val RAD = PI / 180.0
private const val DEG = 180.0 / PI

data class GeoPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0) { "Latitude out of range: $latitude" }
        require(longitude in -180.0..180.0) { "Longitude out of range: $longitude" }
    }

    /** Great-circle distance in meters. */
    fun distanceTo(other: GeoPoint): Double {
        val dLat = (other.latitude - latitude) * RAD
        val dLon = (other.longitude - longitude) * RAD
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(latitude * RAD) * cos(other.latitude * RAD) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Point reached by travelling [meters] along [bearing] (degrees from north). */
    fun destination(bearing: Double, meters: Double): GeoPoint {
        val delta = meters / EARTH_RADIUS_M
        val theta = bearing * RAD
        val phi1 = latitude * RAD
        val lambda1 = longitude * RAD
        val phi2 = asin(sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta))
        val lambda2 = lambda1 + atan2(sin(theta) * sin(delta) * cos(phi1), cos(delta) - sin(phi1) * sin(phi2))
        val lon = ((lambda2 * DEG + 540.0) % 360.0) - 180.0
        return GeoPoint((phi2 * DEG).coerceIn(-90.0, 90.0), lon)
    }

    companion object {
        /** Parses "48.137, 11.575" or "48.137 11.575"; returns null for anything else. */
        fun parse(text: String): GeoPoint? {
            val parts = text.trim().split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }
            if (parts.size != 2) return null
            val lat = parts[0].toDoubleOrNull() ?: return null
            val lon = parts[1].toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            return GeoPoint(lat, lon)
        }
    }
}

/**
 * Picks an IANA time zone for a coordinate without network access. When the country is
 * known (from the geocoder), only that country's zones are considered, which makes
 * single-zone countries exact; otherwise the nearest zone representative wins.
 */
object TimeZoneResolver {
    private data class Entry(val country: String, val point: GeoPoint, val zoneId: String)

    private val entries: List<Entry> by lazy {
        ZONE_TABLE.map { row ->
            val (cc, lat, lon, zone) = row.split(',')
            Entry(cc, GeoPoint(lat.toDouble(), lon.toDouble()), zone)
        }
    }

    fun resolve(point: GeoPoint, countryCode: String? = null): String {
        val inCountry = countryCode?.uppercase()?.let { cc -> entries.filter { it.country == cc } }.orEmpty()
        if (inCountry.isNotEmpty() && sameClock(inCountry.map { it.zoneId })) return inCountry.first().zoneId
        val candidates = inCountry.ifEmpty { entries }
        val nearest = candidates.minBy { it.point.distanceTo(point) }
        // Prefer the country's primary zone over an exclave that keeps the same clock.
        val primary = entries.first { it.country == nearest.country }
        return if (sameClock(listOf(primary.zoneId, nearest.zoneId))) primary.zoneId else nearest.zoneId
    }

    /** True when all zones show the same local time in both January and July this decade. */
    private fun sameClock(zoneIds: List<String>): Boolean {
        val probes = listOf(1_768_478_400_000L, 1_784_116_800_000L) // 2026-01-15, 2026-07-15 12:00 UTC
        return probes.all { t -> zoneIds.map { SunCalendar.offsetMinutes(t, it) }.distinct().size == 1 }
    }

    fun zonesFor(countryCode: String): List<String> =
        entries.filter { it.country == countryCode.uppercase() }.map { it.zoneId }
}
