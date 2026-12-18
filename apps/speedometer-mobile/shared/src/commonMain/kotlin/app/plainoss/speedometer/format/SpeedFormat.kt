package app.plainoss.speedometer.format

import app.plainoss.speedometer.core.DistanceUnit
import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LengthUnit
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.Units
import kotlin.math.roundToInt

/**
 * The unit symbols and patterns [SpeedFormat] needs, in one language.
 */
data class FormatStrings(
    val kmh: String,
    val mph: String,
    val knots: String,
    val km: String,
    val mi: String,
    val nmi: String,
    val m: String,
    val ft: String,
    /** "%1$s %2$s": number, unit. */
    val valueUnit: String,
    /** "%1$s° %2$s": degrees, compass point. */
    val heading: String,
    /** The 8 compass points clockwise from north. */
    val compass: List<String>,
)

/**
 * Turns engine values into display text in the device language: localized unit symbols and
 * digits from [languageTag] (e.g. Arabic-Indic digits in Arabic). Not thread-safe: use on one thread.
 */
class SpeedFormat(private val strings: FormatStrings, val languageTag: String, val rtl: Boolean = false) {
    private val numbers = LocaleNumbers(languageTag)

    /** A whole number without grouping, e.g. the speed digits. */
    fun int(value: Int): String = numbers.integer(value.toLong(), 1)

    /** [value] with exactly [places] decimals and grouping, e.g. "12,483.6". */
    fun decimal(value: Double, places: Int): String = numbers.decimal(value, places)

    /** The speed digits, or "–" when there is no speed. */
    fun speedDigits(value: Int?): String = value?.let(::int) ?: BLANK

    fun speedSymbol(unit: SpeedUnit): String = when (unit) {
        SpeedUnit.KMH -> strings.kmh
        SpeedUnit.MPH -> strings.mph
        SpeedUnit.KNOTS -> strings.knots
    }

    fun distanceSymbol(unit: DistanceUnit): String = when (unit) {
        DistanceUnit.Kilometers -> strings.km
        DistanceUnit.Miles -> strings.mi
        DistanceUnit.NauticalMiles -> strings.nmi
    }

    fun lengthSymbol(unit: LengthUnit): String = when (unit) {
        LengthUnit.Meters -> strings.m
        LengthUnit.Feet -> strings.ft
    }

    /** "72 km/h", or "– km/h" without a speed. */
    fun speed(value: Int?, unit: SpeedUnit): String = withUnit(speedDigits(value), speedSymbol(unit))

    /** A speed in m/s as whole [unit]s with the unit, e.g. a trip max. */
    fun speedMps(mps: Double?, unit: SpeedUnit): String = speed(mps?.let(unit::display), unit)

    /** Odometer-style distance number, e.g. "3.42" or "128.4" (truncated, never rounds up). */
    fun distanceNumber(meters: Double, unit: DistanceUnit): String {
        val v = Units.distance(meters, unit)
        return decimal(v.value, v.decimals)
    }

    /** "3.42 km". */
    fun distance(meters: Double, unit: DistanceUnit): String = withUnit(distanceNumber(meters, unit), distanceSymbol(unit))

    /** "412 m" / "1,352 ft". */
    fun altitude(meters: Double, unit: LengthUnit): String =
        withUnit(decimal(Units.altitude(meters, unit).toDouble(), 0), lengthSymbol(unit))

    /** Clock-style duration: "12:05" under an hour, "1:02:03" above. */
    fun duration(millis: Long): String {
        val t = Units.hms(millis)
        val minutes = numbers.integer(t.minutes.toLong(), 2)
        val seconds = numbers.integer(t.seconds.toLong(), 2)
        return if (t.hours > 0) {
            "${numbers.integer(t.hours, 1)}:$minutes:$seconds"
        } else {
            "${numbers.integer(t.minutes.toLong(), 1)}:$seconds"
        }
    }

    /** A number padded with zeros to [digits], e.g. "05". */
    fun padded(value: Int, digits: Int): String = numbers.integer(value.toLong(), digits)

    /** "284° W". */
    fun heading(degrees: Double): String {
        val name = strings.compass.getOrElse(Geo.compassIndex(degrees, 8)) { "" }
        val formatted = fill(strings.heading, int(Geo.normalizeDeg(degrees).roundToInt() % 360), name)
        return if (rtl && name.hasLatin()) "\u2066$formatted\u2069" else formatted
    }

    fun withUnit(number: String, symbol: String): String {
        val formatted = fill(strings.valueUnit, number, symbol)
        return if (rtl && symbol.hasLatin()) "\u2066$formatted\u2069" else formatted
    }

    private fun String.hasLatin(): Boolean = any { it in 'A'..'Z' || it in 'a'..'z' }

    companion object {
        /** Shown instead of digits when there is no speed. */
        const val BLANK = "–"
    }
}

/** Fills Android-style (%1$s, %2$d) and Apple-style (%1$@) positional arguments into [template]; %% stays a percent sign. */
fun fill(template: String, vararg args: String): String =
    PLACEHOLDER.replace(template) { m ->
        if (m.value == "%%") "%" else args.getOrElse(m.groupValues[1].toInt() - 1) { m.value }
    }

private val PLACEHOLDER = Regex("""%(\d+)\$[sd@]|%%""")

/** Whole numbers and decimals in a language's digits and separators. */
expect class LocaleNumbers(languageTag: String) {
    /** [value] without grouping, padded with zeros to [minDigits]. */
    fun integer(value: Long, minDigits: Int): String

    /** [value] with exactly [places] decimals and grouping. */
    fun decimal(value: Double, places: Int): String
}
