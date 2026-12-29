package app.plainoss.suntracker.ui.ar

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.SkyColors

/** Colours of the drawn sky that stands in for the camera image. */
@Immutable
data class PaintedSky(val zenith: Color, val horizon: Color, val ground: Color, val glow: Color) {
    companion object {
        private val Earth = Color(0xFF0D1018)

        fun from(colors: SkyColors) = PaintedSky(
            zenith = Color(colors.zenith),
            horizon = Color(colors.horizon),
            ground = lerp(Earth, Color(colors.horizon), 0.15f),
            glow = Color(colors.glow),
        )
    }
}

/**
 * Paints a sky gradient that runs from the horizon colour at the horizon line to the zenith
 * colour above it, and fills the ground half-plane below the horizon, following the phone's roll.
 */
internal fun DrawScope.drawPaintedSky(sky: PaintedSky, pose: CameraPose?, horizon: HorizonLine?, groundPath: Path = Path()) {
    if (pose == null) {
        drawRect(Brush.verticalGradient(listOf(sky.zenith, sky.horizon)))
        return
    }
    if (horizon == null) {
        drawRect(if (pose.forward.z > 0) sky.zenith else sky.ground)
        return
    }
    val p = Offset(center.x + horizon.pointU.toFloat(), center.y + horizon.pointV.toFloat())
    val up = Offset(horizon.skyU.toFloat(), horizon.skyV.toFloat())
    val along = Offset(-up.y, up.x)
    val reach = 2 * (size.width + size.height)
    drawRect(Brush.linearGradient(listOf(sky.horizon, sky.zenith), start = p, end = p + up * size.height))
    groundPath.rewind()
    val a = p - along * reach
    val b = p + along * reach
    groundPath.moveTo(a.x, a.y)
    groundPath.lineTo(b.x, b.y)
    (b - up * reach).let { groundPath.lineTo(it.x, it.y) }
    (a - up * reach).let { groundPath.lineTo(it.x, it.y) }
    groundPath.close()
    drawPath(groundPath, sky.ground)
}

/** Large soft halo around the sun on the drawn sky. */
internal fun DrawScope.drawSkyGlow(sky: PaintedSky, at: Offset) {
    val radius = 0.45f * minOf(size.width, size.height)
    drawCircle(Brush.radialGradient(listOf(sky.glow.copy(alpha = 0.7f), Color.Transparent), at, radius), radius, at)
}
