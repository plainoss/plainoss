package app.plainoss.speedometer.ui.gauge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.gauge.GaugeModel
import app.plainoss.speedometer.ui.float.FloatStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

/**
 * Thin speed bar: amber up to the limit, red past it, an ink mark at the limit. Same scale as
 * the app's limit bar. Empty while there is no fresh speed.
 */
@Composable
fun SpeedBar(
    model: GaugeModel,
    modifier: Modifier = Modifier,
    barHeight: Dp = 4.dp,
    track: Color = SpeedTheme.colors.track,
    squareEnds: Boolean = false,
) {
    val colors = SpeedTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val blank = model.speedMps == null || model.dimmed
    val value = model.speedMps?.let { model.unit.fromMps(it) }
    val target = FloatStyle.bar(value, model.limit, model.scale.fullScale, blank)
    val reduced = rememberReducedMotion()
    val fill by animateFloatAsState(target.fill, if (reduced) snap() else tween(SPEED_TWEEN_MS), label = "speedbar-fill")
    val over by animateFloatAsState(target.over, if (reduced) snap() else tween(SPEED_TWEEN_MS), label = "speedbar-over")
    Canvas(modifier) {
        val barH = barHeight.toPx()
        val top = size.height - barH
        val radius = if (squareEnds) CornerRadius.Zero else CornerRadius(barH / 2)
        fun span(from: Float, to: Float, color: Color) {
            if (to <= from) return
            val start = if (rtl) size.width * (1 - to) else size.width * from
            drawRoundRect(color, Offset(start, top), Size(size.width * (to - from), barH), radius)
        }
        span(0f, 1f, track)
        span(0f, fill, colors.amber)
        val mark = target.mark
        if (mark != null) {
            span(mark, mark + over, colors.red)
            val x = size.width * (if (rtl) 1 - mark else mark)
            val w = 1.5.dp.toPx()
            drawRect(colors.ink, Offset(x - w / 2, 0f), Size(w, size.height))
        }
    }
}
