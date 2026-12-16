package app.plainoss.speedometer.ui.gauge

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.gauge.GaugeMath
import app.plainoss.speedometer.gauge.GaugeModel
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt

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
    val range = if (limit != null) limit / GaugeMath.LIMIT_MARK_FRACTION.toDouble() else model.scale.fullScale.toDouble()
    val blank = model.speedMps == null || model.dimmed
    val fillTarget = if (blank) 0f else (minOf(value, limit?.toDouble() ?: value) / range).toFloat().coerceIn(0f, 1f)
    val overTarget = if (blank || limit == null) 0f else ((value.coerceAtMost(range) - limit) / range).toFloat().coerceAtLeast(0f)
    val reduced = rememberReducedMotion()
    val fill by animateFloatAsState(fillTarget, if (reduced) snap() else tween(SPEED_TWEEN_MS), label = "bar-fill")
    val over by animateFloatAsState(overTarget, if (reduced) snap() else tween(SPEED_TWEEN_MS), label = "bar-over")

    Column(modifier) {
        // The label sits over the limit mark; the "+N over" tag at the end. When both are shown
        // and would collide (high limits, narrow screens), the label slides toward the start.
        val gap = 8.dp
        Layout(
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            content = {
                Box(Modifier.layoutId(LABEL_ID)) {
                    if (limit != null) {
                        Text(
                            text = stringResource(R.string.limit_label, format.int(limit)),
                            modifier = Modifier.padding(bottom = 4.dp),
                            style = LabelStyle.copy(fontSize = 12.sp, letterSpacing = 0.8.sp),
                            color = colors.muted,
                            maxLines = 1,
                        )
                    }
                }
                Box(Modifier.layoutId(TAG_ID)) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = model.over && !blank,
                        enter = if (reduced) EnterTransition.None else fadeIn() + slideInVertically { it / 4 },
                        exit = if (reduced) ExitTransition.None else fadeOut() + slideOutVertically { it / 4 },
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
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val label = measurables.first { it.layoutId == LABEL_ID }.measure(loose)
            val tag = measurables.first { it.layoutId == TAG_ID }.measure(loose)
            val width = constraints.maxWidth
            val height = maxOf(label.height, tag.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            val centre = (width * GaugeMath.LIMIT_MARK_FRACTION).roundToInt()
            val tagStart = width - tag.width
            val labelEnd = if (tag.width > 0) tagStart - gap.roundToPx() else width
            val x = (centre - label.width / 2).coerceAtMost(labelEnd - label.width).coerceIn(0, (width - label.width).coerceAtLeast(0))
            layout(width, height) {
                label.placeRelative(x, height - label.height)
                tag.placeRelative(tagStart, 0)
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
                span(GaugeMath.LIMIT_MARK_FRACTION, GaugeMath.LIMIT_MARK_FRACTION + over, colors.red)
                val x = size.width * (if (rtl) 1 - GaugeMath.LIMIT_MARK_FRACTION else GaugeMath.LIMIT_MARK_FRACTION)
                val w = 2.dp.toPx()
                drawRoundRect(colors.ink, Offset(x - w / 2, 0f), Size(w, size.height), CornerRadius(w / 2))
            }
        }
    }
}

private const val LABEL_ID = "limit_label"
private const val TAG_ID = "over_tag"

/** Test tag of the "+N over" tag. */
const val OVER_TAG = "over_tag"
