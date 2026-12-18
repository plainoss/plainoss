package app.plainoss.suntracker.ui.sky

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.sin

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

internal object Landscape {
    private val Ink = Color(0xFF04060D)
    private val WindowWarm = Color(0xFFFFC66E)

    /**
     * Draws the hills from [horizon] down to the bottom of the canvas, tinted from the sky's
     * [horizonColor]. [band] is the depth of the visible landscape; [nightness] in 0..1 lights
     * a few windows.
     */
    fun DrawScope.drawLandscape(horizon: Float, band: Float, horizonColor: Color, nightness: Float) {
        val step = 6f * density
        LandscapeMath.layers.forEachIndexed { index, layer ->
            val base = horizon + band * layer.baseFraction
            val amplitude = layer.amplitudeDp * density
            fun ridgeY(x: Float) = base - amplitude * LandscapeMath.ridge(x / size.width, layer.seed)
            val path = Path().apply {
                moveTo(0f, size.height)
                var x = 0f
                while (x < size.width + step) {
                    lineTo(x, ridgeY(x))
                    x += step
                }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(path, lerp(horizonColor, Ink, layer.darkness))
            if (nightness > 0f) {
                LandscapeMath.windows.filter { it.layer == index }.forEach { w ->
                    val x = w.x * size.width
                    val y = ridgeY(x) + w.depthDp * density
                    val lightSize = Size(1.6f * density, 2.2f * density)
                    drawCircle(WindowWarm.copy(alpha = 0.18f * nightness), 4f * density, Offset(x, y))
                    drawRect(WindowWarm.copy(alpha = 0.9f * nightness), Offset(x - lightSize.width / 2, y - lightSize.height / 2), lightSize)
                }
            }
        }
    }
}
