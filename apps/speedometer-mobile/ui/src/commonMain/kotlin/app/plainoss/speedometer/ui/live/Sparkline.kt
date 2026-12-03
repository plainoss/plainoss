package app.plainoss.speedometer.ui.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.sparkline_description
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.trip.SpeedSeries
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The last 90 seconds as a line with an amber fill; the part above the alert limit is red
 * and the limit is a dashed line.
 */
@Composable
fun Sparkline(state: SpeedState, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val unit = state.settings.unit
    val limit = state.settings.limitMps
    val series = state.recent
    val description = stringResource(Res.string.sparkline_description, format.speedMps(series.peakMps, unit))
    val shape = RoundedCornerShape(14.dp)
    Canvas(
        modifier
            .clip(shape)
            .background(colors.surface1, shape)
            .semantics { contentDescription = description },
    ) {
        val points = series.points
        val window = SpeedSeries.RECENT_WINDOW_MS.toFloat()
        val start = state.nowMs - SpeedSeries.RECENT_WINDOW_MS
        val top = maxOf(limit?.times(1.3) ?: 0.0, series.peakMps + unit.toMps(5.0), unit.toMps(10.0)).toFloat()
        val pad = 4.dp.toPx()
        val h = size.height - 2 * pad
        fun y(mps: Double) = pad + h * (1f - (mps.toFloat() / top).coerceIn(0f, 1f))
        fun x(offsetMs: Long) = size.width * ((offsetMs + series.bucketMs / 2 - start) / window).coerceIn(0f, 1f)

        val limitY = limit?.let(::y)
        if (limitY != null) {
            drawLine(
                colors.muted,
                Offset(0f, limitY),
                Offset(size.width, limitY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())),
            )
        }
        if (points.size < 2) return@Canvas

        val line = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) line.moveTo(x(p.offsetMs), y(p.meanMps)) else line.lineTo(x(p.offsetMs), y(p.meanMps))
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(points.last().offsetMs), size.height)
            lineTo(x(points.first().offsetMs), size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(colors.amber.copy(alpha = 0.28f), colors.amber.copy(alpha = 0f))))
        val stroke = Stroke(width = 2.dp.toPx())
        drawPath(line, colors.amber, style = stroke)
        if (limitY != null) clipRect(bottom = limitY) { drawPath(line, colors.red, style = Stroke(width = 2.4.dp.toPx())) }
    }
}
