package app.plainoss.suntracker.ui.sky

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private const val TWO_PI = (2 * PI).toFloat()

/** A star at normalised sky coordinates; [y] is 0 at the top and 1 at the horizon. */
internal data class Star(val x: Float, val y: Float, val radiusDp: Float, val phase: Float, val speed: Int)

internal object Stars {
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
 * Draws the stars above [horizon]. [twinkle] is a phase in 0 until 2π, or null for still stars
 * (reduced motion). Stars fade towards the horizon where the sky is brightest.
 */
internal fun DrawScope.drawStars(horizon: Float, alpha: Float, twinkle: Float?) {
    if (alpha <= 0.01f) return
    Stars.field.forEach { s ->
        val sparkle = twinkle?.let { 0.7f + 0.3f * sin(s.phase + it * s.speed) } ?: 0.85f
        val fade = 1f - s.y * 0.6f
        drawCircle(
            Color.White.copy(alpha = (alpha * sparkle * fade).coerceIn(0f, 1f)),
            radius = s.radiusDp * density,
            center = Offset(s.x * size.width, s.y * horizon),
        )
    }
}

/**
 * One hill layer: its ridge sits [baseFraction] of the landscape band below the horizon and
 * rises up to [amplitudeDp] above that; [darkness] mixes the horizon colour towards ink.
 */
private data class HillLayer(val baseFraction: Float, val amplitudeDp: Float, val darkness: Float, val seed: Int)

/** A lit window, placed [depthDp] below the ridge of hill layer [layer]. */
private data class WindowLight(val layer: Int, val x: Float, val depthDp: Float)

internal object Landscape {
    /** Back to front; each layer is darker so the scene reads with atmospheric depth. */
    private val layers = listOf(
        HillLayer(baseFraction = 0.08f, amplitudeDp = 14f, darkness = 0.50f, seed = 1),
        HillLayer(baseFraction = 0.45f, amplitudeDp = 20f, darkness = 0.68f, seed = 2),
        HillLayer(baseFraction = 0.85f, amplitudeDp = 26f, darkness = 0.84f, seed = 3),
    )

    private val windows = listOf(
        WindowLight(1, 0.17f, 9f), WindowLight(1, 0.21f, 15f), WindowLight(1, 0.86f, 11f),
        WindowLight(2, 0.08f, 16f), WindowLight(2, 0.60f, 12f), WindowLight(2, 0.64f, 19f), WindowLight(2, 0.69f, 13f),
    )

    private val Ink = Color(0xFF04060D)
    private val WindowWarm = Color(0xFFFFC66E)

    /** Ridge height in 0..1 at horizontal fraction [x]; a smooth sum of three sines. */
    fun ridge(x: Float, seed: Int): Float =
        0.5f + 0.30f * sin(TWO_PI * (1.3f * x + 0.13f * seed)) +
            0.15f * sin(TWO_PI * (3.1f * x + 0.37f * seed)) +
            0.05f * sin(TWO_PI * (7.3f * x + 0.71f * seed))

    /** Cached geometry for the hill silhouettes and window positions at a fixed canvas size. */
    class Cached(
        val width: Float,
        val height: Float,
        val horizon: Float,
        val band: Float,
        val density: Float,
        val paths: List<Path>,
        val windows: List<List<Offset>>,
    )

    fun build(width: Float, height: Float, horizon: Float, band: Float, density: Float): Cached {
        val step = 6f * density
        val paths = ArrayList<Path>(layers.size)
        val windowOffsets = ArrayList<List<Offset>>(layers.size)
        layers.forEachIndexed { index, layer ->
            val base = horizon + band * layer.baseFraction
            val amplitude = layer.amplitudeDp * density
            fun ridgeY(x: Float) = base - amplitude * ridge(x / width, layer.seed)
            val path = Path().apply {
                moveTo(0f, height)
                var x = 0f
                while (x < width + step) {
                    lineTo(x, ridgeY(x))
                    x += step
                }
                lineTo(width, height)
                close()
            }
            paths += path
            windowOffsets += windows.filter { it.layer == index }.map { w ->
                val wx = w.x * width
                Offset(wx, ridgeY(wx) + w.depthDp * density)
            }
        }
        return Cached(width, height, horizon, band, density, paths, windowOffsets)
    }

    /**
     * Draws prebuilt hills tinted from the sky's [horizonColor]; [nightness] in 0..1 lights windows.
     */
    fun DrawScope.drawCached(cached: Cached, horizonColor: Color, nightness: Float) {
        layers.forEachIndexed { index, layer ->
            drawPath(cached.paths[index], lerp(horizonColor, Ink, layer.darkness))
            if (nightness > 0f) {
                val lightSize = Size(1.6f * density, 2.2f * density)
                cached.windows[index].forEach { pos ->
                    drawCircle(WindowWarm.copy(alpha = 0.18f * nightness), 4f * density, pos)
                    drawRect(WindowWarm.copy(alpha = 0.9f * nightness), Offset(pos.x - lightSize.width / 2, pos.y - lightSize.height / 2), lightSize)
                }
            }
        }
    }

    /**
     * Draws the hills from [horizon] down to the bottom of the canvas, tinted from the sky's
     * [horizonColor]. [band] is the depth of the visible landscape; [nightness] in 0..1 lights
     * a few windows.
     */
    fun DrawScope.drawLandscape(horizon: Float, band: Float, horizonColor: Color, nightness: Float) {
        drawCached(build(size.width, size.height, horizon, band, density), horizonColor, nightness)
    }
}
