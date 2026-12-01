package app.plainoss.speedometer.ui.gauge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt

/** Where the limit mark sits on the bar: the bar spans 0 to limit × 1.25. */
const val LIMIT_MARK_FRACTION = 0.8f

/**
 * The thin bar under the Numeral digits: amber fills toward the limit mark, red past it,
 * with "LIMIT 80" above the mark and a red "+N over" tag at the end while over. Without an
 * alert it is a plain amber fill over the gauge scale. Empty while there is no speed.
 * The caller labels the control around it and merges these texts into it.
 */
@Composable
fun LimitBar(model: GaugeModel, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val value = model.speedMps?.let { model.unit.fromMps(it) } ?: 0.0
    val limit = model.limit
    val range = if (limit != null) limit / LIMIT_MARK_FRACTION.toDouble() else model.scale.fullScale.toDouble()
    val blank = model.speedMps == null || model.dimmed
    val fillTarget = if (blank) 0f else (minOf(value, limit?.toDouble() ?: value) / range).toFloat().coerceIn(0f, 1f)
    val overTarget = if (blank || limit == null) 0f else ((value.coerceAtMost(range) - limit) / range).toFloat().coerceAtLeast(0f)
    val fill by animateFloatAsState(fillTarget, tween(SPEED_TWEEN_MS), label = "bar-fill")
    val over by animateFloatAsState(overTarget, tween(SPEED_TWEEN_MS), label = "bar-over")

    Column(modifier) {
        Box(Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
            if (limit != null) {
                Text(
                    text = stringResource(R.string.limit_label, format.int(limit)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = 4.dp)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints.copy(minWidth = 0))
                            val width = constraints.maxWidth
                            val centre = (width * LIMIT_MARK_FRACTION).roundToInt()
                            val x = (centre - placeable.width / 2).coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                            layout(width, placeable.height) { placeable.placeRelative(x, 0) }
                        },
                    style = LabelStyle.copy(fontSize = 12.sp, letterSpacing = 0.8.sp),
                    color = colors.muted,
                    maxLines = 1,
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = model.over && !blank,
                modifier = Modifier.align(Alignment.TopEnd),
                enter = fadeIn() + slideInVertically { it / 4 },
                exit = fadeOut() + slideOutVertically { it / 4 },
            ) {
                Text(
                    text = stringResource(R.string.over_by, format.int(model.overBy)),
                    modifier = Modifier
                        .testTag(OVER_TAG)
                        .background(colors.red, RoundedCornerShape(12.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    style = LabelStyle.copy(fontSize = 13.sp),
                    color = colors.onRed,
                    maxLines = 1,
                )
            }
        }
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val barH = 4.dp.toPx()
            val top = (size.height - barH) / 2
            val radius = CornerRadius(barH / 2)
            fun span(from: Float, to: Float, color: androidx.compose.ui.graphics.Color) {
                if (to <= from) return
                val start = if (rtl) size.width * (1 - to) else size.width * from
                drawRoundRect(color, Offset(start, top), Size(size.width * (to - from), barH), radius)
            }
            span(0f, 1f, colors.track)
            span(0f, fill, colors.amber)
            if (limit != null) {
                span(LIMIT_MARK_FRACTION, LIMIT_MARK_FRACTION + over, colors.red)
                val x = size.width * (if (rtl) 1 - LIMIT_MARK_FRACTION else LIMIT_MARK_FRACTION)
                val w = 2.dp.toPx()
                drawRoundRect(colors.ink, Offset(x - w / 2, 0f), Size(w, size.height), CornerRadius(w / 2))
            }
        }
    }
}

/** Test tag of the "+N over" tag. */
const val OVER_TAG = "over_tag"
