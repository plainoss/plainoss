package app.plainoss.suntracker.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.ui.theme.PhaseColors

private fun PointF.toOffset() = Offset(x, y)

/**
 * Side view of the pole: the sun ray at the true altitude angle grazes the pole top and
 * lands at the shadow tip. Decorative; the panel's text carries the same numbers.
 */
@Composable
fun ElevationDiagram(altitude: Double, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val shadowColor = MaterialTheme.colorScheme.secondary
    Canvas(modifier.clearAndSetSemantics { }) {
        val layout = MapGeometry.sideElevation(altitude, size.width, size.height)
        val groundY = layout?.groundY ?: (size.height * 0.92f)
        val poleX = layout?.poleBase?.x ?: (size.width * 0.34f)
        drawLine(ink.copy(alpha = 0.35f), Offset(0f, groundY), Offset(size.width, groundY), 1.dp.toPx())
        if (layout == null) {
            // Sun below the horizon: just the pole, no ray or shadow.
            drawLine(ink, Offset(poleX, groundY), Offset(poleX, groundY - size.height * 0.55f), 3.dp.toPx(), StrokeCap.Round)
            return@Canvas
        }
        val shadowEnd = Offset(layout.shadowTipX, groundY)
        if (layout.clipped) {
            drawLine(
                Brush.horizontalGradient(listOf(shadowColor, shadowColor.copy(alpha = 0f)), startX = poleX, endX = shadowEnd.x),
                layout.poleBase.toOffset(),
                shadowEnd,
                4.dp.toPx(),
                StrokeCap.Round,
            )
        } else {
            drawLine(shadowColor, layout.poleBase.toOffset(), shadowEnd, 4.dp.toPx(), StrokeCap.Round)
        }
        drawLine(
            PhaseColors.Sun,
            layout.sun.toOffset(),
            layout.rayEnd.toOffset(),
            1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
        )
        drawLine(ink, layout.poleBase.toOffset(), layout.poleTop.toOffset(), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(PhaseColors.Sun, 6.dp.toPx(), layout.sun.toOffset())
    }
}
