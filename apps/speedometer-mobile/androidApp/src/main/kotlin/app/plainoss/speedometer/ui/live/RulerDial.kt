package app.plainoss.speedometer.ui.live

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.NumeralFamily
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

const val RULER_TAG = "alert_ruler"

/** Within this many units of a multiple of 5, a released ruler settles on it. */
private const val DETENT_UNITS = 1.2f

/** Where a released ruler settles: the nearby multiple of 5, else the nearest whole unit. */
fun rulerDetent(value: Float): Int {
    val five = (value / 5f).roundToInt() * 5
    return if (abs(value - five) <= DETENT_UNITS) five else value.roundToInt()
}

/**
 * Horizontal ruler for the speed limit: drag to move by whole units (a tick under the
 * amber centre line), release to settle with soft detents at multiples of 5. Screen readers
 * get a slider with set-progress.
 */
@Composable
fun RulerDial(
    value: Int,
    range: IntRange,
    enabled: Boolean,
    description: String,
    stateText: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val haptic = LocalHapticFeedback.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val paths = remember { RulerPaths() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var position by remember { mutableFloatStateOf(value.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var emitted by remember { mutableIntStateOf(value) }
    val pxPerUnit = with(androidx.compose.ui.platform.LocalDensity.current) { 7.dp.toPx() }

    LaunchedEffect(value, reduced) {
        emitted = value
        if (!dragging && position.roundToInt() != value) {
            if (reduced) {
                position = value.toFloat()
            } else {
                animate(position, value.toFloat(), animationSpec = spring(dampingRatio = 0.8f)) { v, _ -> position = v }
            }
        }
    }

    fun emit(v: Int) {
        val clamped = v.coerceIn(range)
        if (clamped == emitted) return
        emitted = clamped
        if (clamped % 5 == 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onValueChange(clamped)
    }

    val dragState = rememberDraggableState { delta ->
        val units = delta / pxPerUnit * (if (rtl) 1f else -1f)
        position = (position + units).coerceIn(range.first.toFloat(), range.last.toFloat())
        emit(position.roundToInt())
    }

    Canvas(
        modifier
            .testTag(RULER_TAG)
            .alpha(if (enabled) 1f else 0.35f)
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { dragging = true },
                onDragStopped = {
                    val target = rulerDetent(position).coerceIn(range)
                    emit(target)
                    if (reduced) {
                        position = target.toFloat()
                        dragging = false
                    } else {
                        scope.launch {
                            animate(position, target.toFloat(), animationSpec = spring(dampingRatio = 0.7f)) { v, _ -> position = v }
                            dragging = false
                        }
                    }
                },
            )
            .semantics {
                contentDescription = description
                stateDescription = stateText
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
                if (enabled) {
                    setProgress { target ->
                        onValueChange(target.roundToInt().coerceIn(range))
                        true
                    }
                } else {
                    disabled()
                }
            },
    ) {
        val radius = CornerRadius(14.dp.toPx())
        drawRoundRect(colors.surface1, cornerRadius = radius)
        val centre = size.width / 2
        val baseline = size.height - 22.dp.toPx()
        val halfUnits = centre / pxPerUnit + 1
        val from = maxOf(0, floor(position - halfUnits).toInt())
        val to = ceil(position + halfUnits).toInt()
        val labelStyle = TextStyle(fontFamily = NumeralFamily, fontSize = 13.sp, color = colors.muted, fontFeatureSettings = "tnum")
        paths.majorTicks.rewind()
        paths.midTicks.rewind()
        paths.minorTicks.rewind()
        for (v in from..to) {
            val dx = (v - position) * pxPerUnit
            val x = if (rtl) centre - dx else centre + dx
            val (height, targetPath) = when {
                v % 10 == 0 -> 28.dp.toPx() to paths.majorTicks
                v % 5 == 0 -> 20.dp.toPx() to paths.midTicks
                else -> 12.dp.toPx() to paths.minorTicks
            }
            targetPath.moveTo(x, baseline - height)
            targetPath.lineTo(x, baseline)
            if (v % 10 == 0) {
                val layout = measurer.measure(format.int(v), labelStyle)
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, size.height - 4.dp.toPx() - layout.size.height))
            }
        }
        val tickStroke = Stroke(width = 1.5.dp.toPx())
        if (!paths.minorTicks.isEmpty) drawPath(paths.minorTicks, Color(0xFF4A5258), style = tickStroke)
        if (!paths.midTicks.isEmpty) drawPath(paths.midTicks, Color(0xFF6C767C), style = tickStroke)
        if (!paths.majorTicks.isEmpty) drawPath(paths.majorTicks, Color(0xFF9AA4A8), style = tickStroke)
        // Soft fade at both ends, like a drum.
        val fade = size.width * 0.18f
        drawRect(Brush.horizontalGradient(listOf(colors.surface1, colors.surface1.copy(alpha = 0f)), 0f, fade), size = Size(fade, size.height))
        drawRect(
            Brush.horizontalGradient(listOf(colors.surface1.copy(alpha = 0f), colors.surface1), size.width - fade, size.width),
            topLeft = Offset(size.width - fade, 0f),
            size = Size(fade, size.height),
        )
        // Amber centre line with a small pointer.
        val w = 3.dp.toPx()
        drawRoundRect(colors.amber, Offset(centre - w / 2, 8.dp.toPx()), Size(w, baseline - 8.dp.toPx() + 4.dp.toPx()), CornerRadius(w / 2))
        paths.pointer.rewind()
        paths.pointer.moveTo(centre - 6.5.dp.toPx(), 6.dp.toPx())
        paths.pointer.lineTo(centre + 6.5.dp.toPx(), 6.dp.toPx())
        paths.pointer.lineTo(centre, 13.dp.toPx())
        paths.pointer.close()
        drawPath(paths.pointer, colors.amber)
    }
}

private class RulerPaths {
    val majorTicks = Path()
    val midTicks = Path()
    val minorTicks = Path()
    val pointer = Path()
}
