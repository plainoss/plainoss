package app.plainoss.speedometer.gauge

import kotlin.math.roundToInt

/**
 * Colour field for the Ambient gauge and the round Float ring: teal when comfortably
 * under, amber approaching the limit, red past it. The ramp also climbs in brightness so
 * it separates for most colour-blind drivers. Colours are packed 0xAARRGGBB ints.
 */
object AmbientPalette {
    const val TEAL: Int = 0xFF3CC8B4.toInt()
    const val AMBER: Int = 0xFFFFB547.toInt()
    const val RED: Int = 0xFFFF5A4E.toInt()
    /** No current speed. */
    const val MUTED: Int = 0xFF8A938F.toInt()

    /** Speed/limit ratio where the teal→amber ramp starts. */
    const val WARN_FROM = 0.85
    /** Speed/limit ratio where the colour is fully red. */
    const val RED_AT = 1.1
    /** Without a limit: gauge fraction where teal starts warming; full amber at full scale. */
    const val SCALE_WARN_FROM = 0.6

    /** Colour for [speedMps] against [limitMps], or against [scale] when there is no limit. */
    fun color(speedMps: Double?, limitMps: Double?, scale: GaugeScale): Int = when {
        speedMps == null -> MUTED
        limitMps != null && limitMps > 0 -> forLimit(speedMps, limitMps)
        else -> forScale(speedMps, scale)
    }

    fun forLimit(speedMps: Double, limitMps: Double): Int {
        val r = speedMps / limitMps
        return when {
            r <= WARN_FROM -> TEAL
            r <= 1.0 -> lerp(TEAL, AMBER, (r - WARN_FROM) / (1.0 - WARN_FROM))
            r < RED_AT -> lerp(AMBER, RED, (r - 1.0) / (RED_AT - 1.0))
            else -> RED
        }
    }

    /** Never red: with no limit there is nothing to be over. */
    fun forScale(speedMps: Double, scale: GaugeScale): Int {
        val f = scale.fraction(speedMps)
        return if (f <= SCALE_WARN_FROM) TEAL else lerp(TEAL, AMBER, (f - SCALE_WARN_FROM) / (1.0 - SCALE_WARN_FROM))
    }

    /** Channel-wise blend of two ARGB colours. */
    fun lerp(from: Int, to: Int, fraction: Double): Int {
        val f = fraction.coerceIn(0.0, 1.0)
        var out = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val a = (from ushr shift) and 0xFF
            val b = (to ushr shift) and 0xFF
            out = out or (((a + (b - a) * f).roundToInt() and 0xFF) shl shift)
        }
        return out
    }
}
