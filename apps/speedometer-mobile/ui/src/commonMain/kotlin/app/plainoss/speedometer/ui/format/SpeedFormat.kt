package app.plainoss.speedometer.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import app.plainoss.speedometer.core.DistanceUnit
import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LengthUnit
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.compass_points_8
import app.plainoss.speedometer.resources.format_heading
import app.plainoss.speedometer.resources.format_value_unit
import app.plainoss.speedometer.resources.speak_speed_kmh
import app.plainoss.speedometer.resources.speak_speed_knots
import app.plainoss.speedometer.resources.speak_speed_mph
import app.plainoss.speedometer.resources.unit_ft
import app.plainoss.speedometer.resources.unit_km
import app.plainoss.speedometer.resources.unit_kmh
import app.plainoss.speedometer.resources.unit_knots
import app.plainoss.speedometer.resources.unit_m
import app.plainoss.speedometer.resources.unit_mi
import app.plainoss.speedometer.resources.unit_mph
import app.plainoss.speedometer.resources.unit_nmi
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.getStringArray
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/**
 * The unit symbols and patterns [SpeedFormat] needs, in one language. Read in composition
 * with [rememberFormatStrings], or with [load] outside it (the Android notification).
 */
@Immutable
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
) {
    companion object {
        /** The strings in the current system language, outside composition. */
        suspend fun load(): FormatStrings = FormatStrings(
            kmh = getString(Res.string.unit_kmh),
            mph = getString(Res.string.unit_mph),
            knots = getString(Res.string.unit_knots),
            km = getString(Res.string.unit_km),
            mi = getString(Res.string.unit_mi),
            nmi = getString(Res.string.unit_nmi),
            m = getString(Res.string.unit_m),
            ft = getString(Res.string.unit_ft),
            valueUnit = getString(Res.string.format_value_unit),
            heading = getString(Res.string.format_heading),
            compass = getStringArray(Res.array.compass_points_8),
        )
    }
}

@Composable
fun rememberFormatStrings(): FormatStrings = FormatStrings(
    kmh = stringResource(Res.string.unit_kmh),
    mph = stringResource(Res.string.unit_mph),
    knots = stringResource(Res.string.unit_knots),
    km = stringResource(Res.string.unit_km),
    mi = stringResource(Res.string.unit_mi),
    nmi = stringResource(Res.string.unit_nmi),
    m = stringResource(Res.string.unit_m),
    ft = stringResource(Res.string.unit_ft),
    valueUnit = stringResource(Res.string.format_value_unit),
    heading = stringResource(Res.string.format_heading),
    compass = stringArrayResource(Res.array.compass_points_8),
)

/**
 * Turns engine values into display text in the device language: localized unit symbols and
 * digits from [languageTag] (e.g. Arabic-Indic digits in Arabic). Usable from Compose
 * ([rememberSpeedFormat]) and from the Android notification. Not thread-safe: use on one thread.
 */
class SpeedFormat(private val strings: FormatStrings, val languageTag: String) {
    private val numbers = LocaleNumbers(languageTag)

    /** The language, e.g. for upper-casing labels. */
    val locale: Locale = Locale(languageTag)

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
        return fill(strings.heading, int(Geo.normalizeDeg(degrees).roundToInt() % 360), name)
    }

    /** "72 kilometres per hour" for screen readers. */
    @Composable
    fun spokenSpeed(value: Int, unit: SpeedUnit): String = pluralStringResource(
        when (unit) {
            SpeedUnit.KMH -> Res.plurals.speak_speed_kmh
            SpeedUnit.MPH -> Res.plurals.speak_speed_mph
            SpeedUnit.KNOTS -> Res.plurals.speak_speed_knots
        },
        value,
        int(value),
    )

    fun withUnit(number: String, symbol: String): String = fill(strings.valueUnit, number, symbol)

    companion object {
        /** Shown instead of digits when there is no speed. */
        const val BLANK = "–"
    }
}

/** [SpeedFormat] for the current language. */
@Composable
fun rememberSpeedFormat(): SpeedFormat {
    val strings = rememberFormatStrings()
    val tag = Locale.current.toLanguageTag()
    return remember(strings, tag) { SpeedFormat(strings, tag) }
}

/** Upper case by [locale]'s rules (a dotted İ in Turkish, ...). */
fun String.uppercase(locale: Locale): String = toUpperCase(locale)

/** Fills Android-style positional arguments (%1$s, %2$d) into [template]; %% stays a percent sign. */
fun fill(template: String, vararg args: String): String =
    PLACEHOLDER.replace(template) { m ->
        if (m.value == "%%") "%" else args.getOrElse(m.groupValues[1].toInt() - 1) { m.value }
    }

private val PLACEHOLDER = Regex("""%(\d+)\$[sd]|%%""")

/** Whole numbers and decimals in a language's digits and separators. */
expect class LocaleNumbers(languageTag: String) {
    /** [value] without grouping, padded with zeros to [minDigits]. */
    fun integer(value: Long, minDigits: Int): String

    /** [value] with exactly [places] decimals and grouping. */
    fun decimal(value: Double, places: Int): String
}
