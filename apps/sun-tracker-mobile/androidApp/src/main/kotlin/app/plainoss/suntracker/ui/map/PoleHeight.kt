package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.state.SunState
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong

/** Result of reading the pole height text field. */
sealed interface HeightInput {
    data class Valid(val meters: Double) : HeightInput
    data object Empty : HeightInput
    data object NotANumber : HeightInput
    data object OutOfRange : HeightInput
}

/** A one-tap pole height. */
data class HeightPreset(val label: String, val meters: Double)

/**
 * Pole height conversions for the shadow panel. The slider is logarithmic so that both a
 * 0.5 m stake and a 300 m tower are easy to reach.
 */
object PoleHeight {
    private const val MIN = SunState.MIN_POLE_HEIGHT_M
    private const val MAX = SunState.MAX_POLE_HEIGHT_M

    /** Slider position 0..1 for a height in metres. */
    fun toSlider(meters: Double): Float = (ln(meters.coerceIn(MIN, MAX) / MIN) / ln(MAX / MIN)).toFloat()

    /** Height in metres for slider position [fraction], rounded to a tidy step in [unit]. */
    fun fromSlider(fraction: Float, unit: LengthUnit): Double {
        val meters = MIN * (MAX / MIN).pow(fraction.coerceIn(0f, 1f).toDouble())
        return unit.toMeters(tidy(unit.fromMeters(meters))).coerceIn(MIN, MAX)
    }

    /** Rounds to steps that feel natural at each magnitude: 0.05, 0.1, 1 or 5. */
    fun tidy(value: Double): Double {
        val step = when {
            value < 1 -> 0.05
            value < 10 -> 0.1
            value < 100 -> 1.0
            else -> 5.0
        }
        return (value / step).roundToLong() * step
    }

    /** Editable text for [meters] in [unit]: at most two decimals, no trailing zeros. */
    fun format(meters: Double, unit: LengthUnit): String {
        val hundredths = (unit.fromMeters(meters) * 100).roundToLong()
        val whole = hundredths / 100
        val fraction = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
        return if (fraction.isEmpty()) whole.toString() else "$whole.$fraction"
    }

    /** Reads user input in [unit]; accepts a comma as decimal separator. */
    fun parse(text: String, unit: LengthUnit): HeightInput {
        val trimmed = text.trim().replace(',', '.')
        if (trimmed.isEmpty()) return HeightInput.Empty
        val value = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return HeightInput.NotANumber
        val meters = unit.toMeters(value)
        // Allow tiny rounding slack so the formatted bounds themselves are accepted.
        if (meters < MIN - 0.005 || meters > MAX + 0.005) return HeightInput.OutOfRange
        return HeightInput.Valid(meters.coerceIn(MIN, MAX))
    }

    /** "0.1–500 m" or "0.33–1640.42 ft". */
    fun rangeText(unit: LengthUnit): String = "${format(MIN, unit)}–${format(MAX, unit)} ${unit.symbol}"

    /** Unit name for screen readers. */
    fun spokenUnit(unit: LengthUnit): String = when (unit) {
        LengthUnit.Meters -> "metres"
        LengthUnit.Feet -> "feet"
    }

    fun presets(unit: LengthUnit): List<HeightPreset> = when (unit) {
        LengthUnit.Meters -> listOf(
            HeightPreset("1 m", 1.0),
            HeightPreset("Person 1.8 m", 1.8),
            HeightPreset("3 m", 3.0),
            HeightPreset("10 m", 10.0),
        )
        LengthUnit.Feet -> listOf(
            HeightPreset("3 ft", unit.toMeters(3.0)),
            HeightPreset("Person 6 ft", unit.toMeters(6.0)),
            HeightPreset("10 ft", unit.toMeters(10.0)),
            HeightPreset("30 ft", unit.toMeters(30.0)),
        )
    }

    fun isSame(a: Double, b: Double): Boolean = abs(a - b) < 0.005
}
