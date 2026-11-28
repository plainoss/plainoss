package app.plainoss.suntracker.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class LengthUnit(val metersPerUnit: Double, val symbol: String) {
    Meters(1.0, "m"),
    Feet(0.3048, "ft"),
    ;

    fun fromMeters(meters: Double): Double = meters / metersPerUnit
    fun toMeters(value: Double): Double = value * metersPerUnit
}

object Format {
    private val compass16 = listOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
    )

    fun compass(azimuth: Double): String = compass16[((norm360(azimuth) / 22.5).roundToInt()) % 16]

    /** "8 h 49 min" style duration. */
    fun duration(millis: Long): String {
        val totalMinutes = (abs(millis) / 60_000.0).roundToLong()
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    /** Signed short difference, e.g. "+2 min 3 s" or "−1 min 58 s". */
    fun signedDelta(millis: Long): String {
        val sign = if (millis < 0) "−" else "+"
        val totalSeconds = (abs(millis) / 1_000.0).roundToLong()
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return if (m == 0L) "$sign$s s" else "$sign$m min $s s"
    }

    fun degrees(value: Double, decimals: Int = 1): String = "${fixed(value, decimals)}°"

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

    fun length(meters: Double, unit: LengthUnit): String {
        val value = unit.fromMeters(meters)
        val decimals = if (value < 10) 2 else if (value < 100) 1 else 0
        return "${fixed(value, decimals)} ${unit.symbol}"
    }

    fun coordinates(latitude: Double, longitude: Double): String {
        fun part(v: Double, pos: Char, neg: Char) = "${degrees(abs(v), 4)} ${if (v >= 0) pos else neg}"
        return "${part(latitude, 'N', 'S')}, ${part(longitude, 'E', 'W')}"
    }
}
