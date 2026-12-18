package app.plainoss.suntracker.ui.sky

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private const val TWO_PI = (2 * PI).toFloat()

/** A star at normalised sky coordinates; [y] is 0 at the top and 1 at the horizon. */
data class Star(val x: Float, val y: Float, val radiusDp: Float, val phase: Float, val speed: Int)

object Stars {
    private const val COUNT = 120

    /** Fixed seed so the constellation is the same on every launch and in screenshots. */
    private const val SEED = 7

    val field: List<Star> = Random(SEED).let { r ->
        List(COUNT) {
            Star(
                x = r.nextFloat(),
                // Bias towards the zenith: horizon haze hides most faint stars.
                y = r.nextFloat().pow(1.6f),
                radiusDp = 0.5f + r.nextFloat() * 0.9f,
                phase = r.nextFloat() * TWO_PI,
                // Whole-number speeds keep the twinkle loop seamless when the cycle restarts.
                speed = 1 + r.nextInt(3),
            )
        }
    }
}

/**
 * One hill layer: its ridge sits [baseFraction] of the landscape band below the horizon and
 * rises up to [amplitudeDp] above that; [darkness] mixes the horizon colour towards ink.
 */
data class HillLayer(val baseFraction: Float, val amplitudeDp: Float, val darkness: Float, val seed: Int)

/** A lit window, placed [depthDp] below the ridge of hill layer [layer]. */
data class WindowLight(val layer: Int, val x: Float, val depthDp: Float)

object LandscapeMath {
    val layers: List<HillLayer> = listOf(
        HillLayer(baseFraction = 0.08f, amplitudeDp = 14f, darkness = 0.50f, seed = 1),
        HillLayer(baseFraction = 0.45f, amplitudeDp = 20f, darkness = 0.68f, seed = 2),
        HillLayer(baseFraction = 0.85f, amplitudeDp = 26f, darkness = 0.84f, seed = 3),
    )

    val windows: List<WindowLight> = listOf(
        WindowLight(1, 0.17f, 9f), WindowLight(1, 0.21f, 15f), WindowLight(1, 0.86f, 11f),
        WindowLight(2, 0.08f, 16f), WindowLight(2, 0.60f, 12f), WindowLight(2, 0.64f, 19f), WindowLight(2, 0.69f, 13f),
    )

    /** Ridge height in 0..1 at horizontal fraction [x]; a smooth sum of three sines. */
    fun ridge(x: Float, seed: Int): Float =
        0.5f + 0.30f * sin(TWO_PI * (1.3f * x + 0.13f * seed)) +
            0.15f * sin(TWO_PI * (3.1f * x + 0.37f * seed)) +
            0.05f * sin(TWO_PI * (7.3f * x + 0.71f * seed))
}
