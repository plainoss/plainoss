package app.plainoss.suntracker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

internal const val RAD = PI / 180.0
internal const val DEG = 180.0 / PI

internal fun norm360(x: Double): Double = ((x % 360.0) + 360.0) % 360.0

/**
 * Sun position as seen by an observer on the ground.
 *
 * @property azimuth degrees clockwise from true north, 0 until 360.
 * @property altitude apparent degrees above the horizon, corrected for atmospheric refraction.
 * @property geometricAltitude degrees above the horizon without refraction; event and phase
 *   thresholds (−0.833° sunrise, −6/−12/−18° twilight) are defined on this value.
 */
data class SunPosition(
    val azimuth: Double,
    val altitude: Double,
    val geometricAltitude: Double,
    val declination: Double,
    val equationOfTimeMinutes: Double,
) {
    val isUp: Boolean get() = geometricAltitude > SunEvent.Sunrise.altitude
}

/**
 * NOAA solar position algorithm (Meeus-based). Accurate to well under 0.1° for
 * dates between 1800 and 2200, which is far below what a phone sensor resolves.
 */
object SolarCalculator {
    fun position(epochMillis: Long, latitude: Double, longitude: Double): SunPosition {
        val julianDay = epochMillis / 86_400_000.0 + 2_440_587.5
        val t = (julianDay - 2_451_545.0) / 36_525.0
        val meanLongitude = norm360(280.46646 + t * (36_000.76983 + 0.0003032 * t))
        val meanAnomaly = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val center = sin(meanAnomaly * RAD) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * meanAnomaly * RAD) * (0.019993 - 0.000101 * t) +
            sin(3 * meanAnomaly * RAD) * 0.000289
        val omega = 125.04 - 1_934.136 * t
        val apparentLongitude = meanLongitude + center - 0.00569 - 0.00478 * sin(omega * RAD)
        val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val obliquity = meanObliquity + 0.00256 * cos(omega * RAD)
        val declination = asin(sin(obliquity * RAD) * sin(apparentLongitude * RAD)) * DEG
        val y = tan(obliquity / 2 * RAD).pow(2)
        val equationOfTime = 4 * DEG * (
            y * sin(2 * meanLongitude * RAD) -
                2 * eccentricity * sin(meanAnomaly * RAD) +
                4 * eccentricity * y * sin(meanAnomaly * RAD) * cos(2 * meanLongitude * RAD) -
                0.5 * y * y * sin(4 * meanLongitude * RAD) -
                1.25 * eccentricity * eccentricity * sin(2 * meanAnomaly * RAD)
            )
        val utcMinutes = ((epochMillis % 86_400_000L + 86_400_000L) % 86_400_000L) / 60_000.0
        val trueSolarTime = norm360((utcMinutes + equationOfTime + 4 * longitude) / 4.0) * 4.0
        val hourAngle = trueSolarTime / 4.0 - 180.0
        val cosZenith = (
            sin(latitude * RAD) * sin(declination * RAD) +
                cos(latitude * RAD) * cos(declination * RAD) * cos(hourAngle * RAD)
            ).coerceIn(-1.0, 1.0)
        val zenith = acos(cosZenith) * DEG
        val azimuth = atan2(
            sin(hourAngle * RAD),
            cos(hourAngle * RAD) * sin(latitude * RAD) - tan(declination * RAD) * cos(latitude * RAD),
        ) * DEG + 180.0
        val geometricAltitude = 90.0 - zenith
        return SunPosition(
            azimuth = norm360(azimuth),
            altitude = geometricAltitude + refractionDegrees(geometricAltitude),
            geometricAltitude = geometricAltitude,
            declination = declination,
            equationOfTimeMinutes = equationOfTime,
        )
    }

    /** NOAA atmospheric refraction approximation, in degrees. */
    internal fun refractionDegrees(altitude: Double): Double {
        val arcSeconds = when {
            altitude > 85.0 -> 0.0
            altitude > 5.0 -> {
                val te = tan(altitude * RAD)
                58.1 / te - 0.07 / te.pow(3) + 0.000086 / te.pow(5)
            }
            altitude > -0.575 -> 1_735.0 + altitude * (-518.2 + altitude * (103.4 + altitude * (-12.79 + altitude * 0.711)))
            else -> -20.774 / tan(altitude * RAD)
        }
        return if (abs(arcSeconds) > 3_600.0) 0.0 else arcSeconds / 3_600.0
    }
}
