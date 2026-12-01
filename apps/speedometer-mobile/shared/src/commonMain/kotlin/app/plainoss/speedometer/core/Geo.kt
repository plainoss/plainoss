package app.plainoss.speedometer.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A latitude/longitude pair in degrees. */
data class LatLon(val lat: Double, val lon: Double)

/** Spherical-earth helpers; accurate to well under 0.5 % at the distances between fixes. */
object Geo {
    const val EARTH_RADIUS_M = 6_371_008.8
    private const val RAD = PI / 180.0
    private const val DEG = 180.0 / PI

    /** Great-circle (haversine) distance in meters. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * RAD
        val dLon = (lon2 - lon1) * RAD
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1 * RAD) * cos(lat2 * RAD) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Initial great-circle bearing from the first point to the second, 0–360° from north. */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = lat1 * RAD
        val phi2 = lat2 * RAD
        val dLon = (lon2 - lon1) * RAD
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return normalizeDeg(atan2(y, x) * DEG)
    }

    /** Point reached by travelling [meters] along [bearingDeg] from ([lat], [lon]). */
    fun destination(lat: Double, lon: Double, bearingDeg: Double, meters: Double): LatLon {
        val delta = meters / EARTH_RADIUS_M
        val theta = bearingDeg * RAD
        val phi1 = lat * RAD
        val lambda1 = lon * RAD
        val phi2 = asin(sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta))
        val lambda2 = lambda1 + atan2(sin(theta) * sin(delta) * cos(phi1), cos(delta) - sin(phi1) * sin(phi2))
        return LatLon(phi2 * DEG, ((lambda2 * DEG + 540.0) % 360.0) - 180.0)
    }

    /** Wraps any angle into 0 until 360. */
    fun normalizeDeg(deg: Double): Double {
        val r = deg - 360.0 * floor(deg / 360.0)
        return if (r >= 360.0) 0.0 else r
    }

    /**
     * Index of the nearest compass point for [deg], with 0 = north, counting clockwise.
     * [points] is 4, 8 or 16; the app maps the index to localized names.
     */
    fun compassIndex(deg: Double, points: Int = 8): Int {
        require(points == 4 || points == 8 || points == 16) { "Unsupported compass: $points" }
        val step = 360.0 / points
        return (floor(normalizeDeg(deg) / step + 0.5).toInt()) % points
    }
}
