package app.plainoss.speedometer.ui.format

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.DistanceUnit
import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LengthUnit
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.Units
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Turns engine values into display text in the device language: localized unit symbols and
 * digits from [locale] (e.g. Arabic-Indic digits in Arabic). Usable from Compose
 * ([rememberSpeedFormat]) and from the service notification. Not thread-safe: use on one thread.
 */
class SpeedFormat(private val resources: Resources, val locale: Locale) {
    private val integer = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }
    private val decimals = HashMap<Int, NumberFormat>()

    /** A whole number without grouping, e.g. the speed digits. */
    fun int(value: Int): String = integer.format(value.toLong())

    /** [value] with exactly [places] decimals and grouping, e.g. "12,483.6". */
    fun decimal(value: Double, places: Int): String =
        decimals.getOrPut(places) {
            NumberFormat.getNumberInstance(locale).apply {
                minimumFractionDigits = places
                maximumFractionDigits = places
            }
        }.format(value)

    /** The speed digits, or "–" when there is no speed. */
    fun speedDigits(value: Int?): String = value?.let(::int) ?: BLANK

    fun speedSymbol(unit: SpeedUnit): String = resources.getString(
        when (unit) {
            SpeedUnit.KMH -> R.string.unit_kmh
            SpeedUnit.MPH -> R.string.unit_mph
            SpeedUnit.KNOTS -> R.string.unit_knots
        },
    )

    fun distanceSymbol(unit: DistanceUnit): String = resources.getString(
        when (unit) {
            DistanceUnit.Kilometers -> R.string.unit_km
            DistanceUnit.Miles -> R.string.unit_mi
            DistanceUnit.NauticalMiles -> R.string.unit_nmi
        },
    )

    fun lengthSymbol(unit: LengthUnit): String = resources.getString(
        when (unit) {
            LengthUnit.Meters -> R.string.unit_m
            LengthUnit.Feet -> R.string.unit_ft
        },
    )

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
        return if (t.hours > 0) {
            String.format(locale, "%d:%02d:%02d", t.hours, t.minutes, t.seconds)
        } else {
            String.format(locale, "%d:%02d", t.minutes, t.seconds)
        }
    }

    /** "284° W". */
    fun heading(degrees: Double): String {
        val points = resources.getStringArray(R.array.compass_points_8)
        val name = points.getOrElse(Geo.compassIndex(degrees, 8)) { "" }
        return resources.getString(R.string.format_heading, int(Geo.normalizeDeg(degrees).roundToInt() % 360), name)
    }

    /** "72 kilometres per hour" for screen readers. */
    fun spokenSpeed(value: Int, unit: SpeedUnit): String = resources.getQuantityString(
        when (unit) {
            SpeedUnit.KMH -> R.plurals.speak_speed_kmh
            SpeedUnit.MPH -> R.plurals.speak_speed_mph
            SpeedUnit.KNOTS -> R.plurals.speak_speed_knots
        },
        value,
        int(value),
    )

    fun withUnit(number: String, symbol: String): String = resources.getString(R.string.format_value_unit, number, symbol)

    companion object {
        /** Shown instead of digits when there is no speed. */
        const val BLANK = "–"
    }
}

/** [SpeedFormat] for the current configuration's language. */
@Composable
fun rememberSpeedFormat(): SpeedFormat {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    return remember(resources, locale) { SpeedFormat(resources, locale) }
}
