package app.plainoss.speedometer.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong

/** Units for lengths shown with altitude. */
enum class LengthUnit(val metersPerUnit: Double, val symbol: String) {
    Meters(1.0, "m"),
    Feet(0.3048, "ft"),
    ;

    fun fromMeters(meters: Double): Double = meters / metersPerUnit
    fun toMeters(value: Double): Double = value * metersPerUnit
}

/** Units for trip distance and the odometer. */
enum class DistanceUnit(val metersPerUnit: Double, val symbol: String) {
    Kilometers(1000.0, "km"),
    Miles(1609.344, "mi"),
    NauticalMiles(1852.0, "nmi"),
    ;

    fun fromMeters(meters: Double): Double = meters / metersPerUnit
    fun toMeters(value: Double): Double = value * metersPerUnit
}

/**
 * Display units for speed. The engine works in m/s; a unit only converts at the edges and
 * carries the matching distance and altitude units plus the speed-alert parameters.
 */
enum class SpeedUnit(
    val mpsPerUnit: Double,
    val symbol: String,
    val distanceUnit: DistanceUnit,
    val altitudeUnit: LengthUnit,
    /** Alert clears this many units below the limit: the unit-equivalent of 3 km/h. */
    val alertHysteresis: Int,
    /** Range the speed-alert dial allows, in whole units. */
    val limitRange: IntRange,
    /** Limit proposed when the alert is first switched on. */
    val defaultLimit: Int,
) {
    KMH(1.0 / 3.6, "km/h", DistanceUnit.Kilometers, LengthUnit.Meters, 3, 5..300, 50),
    MPH(0.44704, "mph", DistanceUnit.Miles, LengthUnit.Feet, 2, 5..200, 30),
    KNOTS(1852.0 / 3600.0, "kn", DistanceUnit.NauticalMiles, LengthUnit.Meters, 2, 5..160, 20),
    ;

    fun fromMps(mps: Double): Double = mps / mpsPerUnit
    fun toMps(value: Double): Double = value * mpsPerUnit

    /** Whole-number speed as the big digits show it: rounded half up, never negative. */
    fun display(mps: Double): Int = floor(fromMps(mps.coerceAtLeast(0.0)) + 0.5 + EPS).toInt()

    /** The alert hysteresis in m/s. */
    val alertHysteresisMps: Double get() = toMps(alertHysteresis.toDouble())

    /** Next unit for the unit chip: km/h → mph → kn → km/h. */
    fun next(): SpeedUnit = entries[(ordinal + 1) % entries.size]

    private companion object {
        const val EPS = 1e-9
    }
}

/** Countries that post road speeds in mph (ISO 3166-1 alpha-2). */
private val MPH_COUNTRIES = setOf(
    "US", "GB", "LR", "MM",
    // US territories and UK Crown dependencies sign in mph too.
    "PR", "GU", "VI", "AS", "MP", "IM", "JE", "GG",
)

/** mph where roads are signed in mph, km/h everywhere else (also for null/unknown). */
fun defaultSpeedUnit(countryCode: String?): SpeedUnit =
    if (countryCode?.trim()?.uppercase() in MPH_COUNTRIES) SpeedUnit.MPH else SpeedUnit.KMH

/** A number to show plus how many decimals to show it with; the app applies the locale. */
data class DisplayValue(val value: Double, val decimals: Int) {
    /** Locale-free text with a '.' separator, for tests and logs. */
    val text: String get() = Units.fixed(value, decimals)
}

/** A duration split for "1:02:03" style display. */
data class Hms(val hours: Long, val minutes: Int, val seconds: Int)

object Units {
    /**
     * Trip/odometer distance in [unit]: two decimals below 10, one below 1000, none above.
     * Truncated rather than rounded, like a mechanical odometer, so the value never runs ahead.
     */
    fun distance(meters: Double, unit: DistanceUnit): DisplayValue {
        val v = unit.fromMeters(meters.coerceAtLeast(0.0))
        val decimals = when {
            v < 10.0 -> 2
            v < 1000.0 -> 1
            else -> 0
        }
        val factor = 10.0.pow(decimals)
        return DisplayValue(floor(v * factor + 1e-6) / factor, decimals)
    }

    /** Altitude in whole [unit]s, rounded. */
    fun altitude(meters: Double, unit: LengthUnit): Int = unit.fromMeters(meters).roundToLong().toInt()

    /** The limit as the alert dial shows it, in whole units. */
    fun limitInUnit(limitMps: Double, unit: SpeedUnit): Int = unit.display(limitMps)

    /** Snaps a dial value to a whole unit inside the unit's limit range; returns m/s. */
    fun snapLimit(valueInUnit: Double, unit: SpeedUnit): Double {
        val whole = floor(valueInUnit + 0.5).toInt().coerceIn(unit.limitRange)
        return unit.toMps(whole.toDouble())
    }

    /**
     * Moves the limit [steps] whole units (the ± buttons). From "off" it starts at the
     * unit's default limit.
     */
    fun stepLimit(limitMps: Double?, unit: SpeedUnit, steps: Int): Double {
        val current = limitMps?.let { limitInUnit(it, unit) } ?: return snapLimit(unit.defaultLimit.toDouble(), unit)
        return snapLimit((current + steps).toDouble(), unit)
    }

    fun hms(millis: Long): Hms {
        val total = abs(millis) / 1000
        return Hms(total / 3600, ((total / 60) % 60).toInt(), (total % 60).toInt())
    }

    /** [value] rounded to [decimals] places, always showing exactly that many digits. */
    fun fixed(value: Double, decimals: Int): String {
        require(decimals in 0..6) { "Unsupported precision: $decimals" }
        val factor = 10.0.pow(decimals)
        val scaled = (abs(value) * factor).roundToLong()
        val sign = if (value < 0 && scaled != 0L) "-" else ""
        if (decimals == 0) return "$sign$scaled"
        val whole = scaled / factor.toLong()
        val fraction = (scaled % factor.toLong()).toString().padStart(decimals, '0')
        return "$sign$whole.$fraction"
    }
}
