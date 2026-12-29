package app.plainoss.suntracker.sky

import kotlin.math.roundToInt

/** Packed 0xAARRGGBB colour, so common code needs no platform colour type. */
typealias Argb = Long

/** Sky colours for one sun altitude: zenith (top), horizon (bottom) and the sun's glow. */
data class SkyColors(val zenith: Argb, val horizon: Argb, val glow: Argb, val starAlpha: Double, val isDark: Boolean)

/**
 * Sky gradient as a function of sun altitude. Keyframes are hand-tuned to real
 * twilight photography: indigo night, violet astronomical/nautical twilight, the blue
 * hour, warm golden hour and a clear daytime blue.
 */
object SkyPalette {
    private data class Key(val altitude: Double, val zenith: Argb, val horizon: Argb, val glow: Argb, val stars: Double)

    private val keys = listOf(
        Key(-90.0, 0xFF05070F, 0xFF0B1022, 0xFF1A2040, 1.0),
        Key(-18.0, 0xFF070A18, 0xFF121A38, 0xFF232B55, 1.0),
        Key(-12.0, 0xFF0B1230, 0xFF26305E, 0xFF4A4C86, 0.7),
        Key(-6.0, 0xFF142352, 0xFF4F5A9A, 0xFFB07A9C, 0.25),
        Key(-4.0, 0xFF1C3168, 0xFF7A78B0, 0xFFE59A7E, 0.08),
        Key(0.0, 0xFF2D4C8C, 0xFFE9A27A, 0xFFFFB26B, 0.0),
        Key(6.0, 0xFF3B6DB4, 0xFFF4C690, 0xFFFFD08A, 0.0),
        Key(15.0, 0xFF3F7CC8, 0xFFB7D3EE, 0xFFFFF0C8, 0.0),
        Key(90.0, 0xFF2F6FC4, 0xFFA9CDEF, 0xFFFFFFF0, 0.0),
    )

    fun forAltitude(altitude: Double): SkyColors {
        val a = altitude.coerceIn(-90.0, 90.0)
        val upper = keys.indexOfFirst { it.altitude >= a }.coerceAtLeast(1)
        val k0 = keys[upper - 1]
        val k1 = keys[upper]
        val f = ((a - k0.altitude) / (k1.altitude - k0.altitude)).coerceIn(0.0, 1.0)
        return SkyColors(
            zenith = lerp(k0.zenith, k1.zenith, f),
            horizon = lerp(k0.horizon, k1.horizon, f),
            glow = lerp(k0.glow, k1.glow, f),
            starAlpha = k0.stars + (k1.stars - k0.stars) * f,
            isDark = a < 2.0,
        )
    }

    fun lerp(from: Argb, to: Argb, fraction: Double): Argb {
        fun channel(shift: Int): Long {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return ((a + (b - a) * fraction).roundToInt().toLong() and 0xFF) shl shift
        }
        return channel(24) or channel(16) or channel(8) or channel(0)
    }
}
