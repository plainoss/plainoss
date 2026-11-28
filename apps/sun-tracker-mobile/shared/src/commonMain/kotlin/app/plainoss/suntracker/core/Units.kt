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

/**
 * The words [Format] puts into text. English by default; the app replaces them with the
 * device language's words at start-up.
 */
data class FormatLabels(
    /** The 16 compass points clockwise from north. */
    val compass16: List<String> = listOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
    ),
    val hours: String = "h",
    val minutes: String = "min",
    val seconds: String = "s",
) {
    init {
        require(compass16.size == 16) { "Need 16 compass points" }
    }

    val north get() = compass16[0]
    val east get() = compass16[4]
    val south get() = compass16[8]
    val west get() = compass16[12]
}

object Format {
    /** Replaced by the app with the device language's words. */
    var labels: FormatLabels = FormatLabels()

    fun compass(azimuth: Double): String = labels.compass16[((norm360(azimuth) / 22.5).roundToInt()) % 16]

    /** "8 h 49 min" style duration. */
    fun duration(millis: Long): String {
        val totalMinutes = (abs(millis) / 60_000.0).roundToLong()
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        val l = labels
        return when {
            h == 0L -> "$m ${l.minutes}"
            m == 0L -> "$h ${l.hours}"
            else -> "$h ${l.hours} $m ${l.minutes}"
        }
    }

    /** Signed short difference, e.g. "+2 min 3 s" or "−1 min 58 s". */
    fun signedDelta(millis: Long): String {
        val sign = if (millis < 0) "−" else "+"
        val totalSeconds = (abs(millis) / 1_000.0).roundToLong()
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        val l = labels
        return if (m == 0L) "$sign$s ${l.seconds}" else "$sign$m ${l.minutes} $s ${l.seconds}"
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
        val l = labels
        fun part(v: Double, pos: String, neg: String) = "${degrees(abs(v), 4)} ${if (v >= 0) pos else neg}"
        return "${part(latitude, l.north, l.south)}, ${part(longitude, l.east, l.west)}"
    }
}
