package app.plainoss.speedometer.ui.trip

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.chart_description
import app.plainoss.speedometer.resources.chart_description_over
import app.plainoss.speedometer.resources.chart_empty
import app.plainoss.speedometer.resources.chart_limit
import app.plainoss.speedometer.resources.chart_max
import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedColors
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

const val SPEED_CHART_TAG = "speed_chart"

/**
 * Speed over the trip: the mean speed as an amber line over a soft area, the min..max of each
 * moment as a faint band, red shading where the alert was exceeded (with the line turning
 * red there), the limit as a dashed line, and the top speed marked. Axis labels use the
 * device's digits. The line draws in from the left once (not with reduced motion).
 */
@Composable
fun SpeedChart(trip: TripSummary, unit: SpeedUnit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val reduced = rememberReducedMotion()
    val reveal = remember(trip) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(trip) { if (!reduced) reveal.animateTo(1f, tween(REVEAL_MS, easing = FastOutSlowInEasing)) }

    val spanMs = ChartScale.spanMs(trip)
    val limit = trip.limitMps?.let { unit.fromMps(it) }
    val maxValue = unit.fromMps(trip.maxMps)
    val axis = ChartScale.speedAxis(maxOf(maxValue, trip.series.maxOfOrNull { unit.fromMps(it.maxMps) } ?: 0.0), limit)
    val maxOver = limit != null && trip.maxMps > (trip.limitMps ?: Double.MAX_VALUE)
    val maxLabel = stringResource(Res.string.chart_max, format.int(unit.display(trip.maxMps)))
    val limitLabel = trip.limitMps?.let { stringResource(Res.string.chart_limit, format.int(unit.display(it))) }
    val description = buildString {
        append(stringResource(Res.string.chart_description, format.speedMps(trip.maxMps, unit), format.duration(trip.maxAtOffsetMs ?: 0L)))
        if (trip.overLimitMs > 0) append(' ').append(stringResource(Res.string.chart_description_over, format.duration(trip.overLimitMs)))
    }
    val yLabels = axis.lines.associateWith { format.int(it.roundToInt()) }
    val xLabels = ChartScale.timeTicks(spanMs).associateWith { format.duration(it) }
    val empty = trip.series.isEmpty()
    val emptyText = stringResource(Res.string.chart_empty)
    val small = with(density) { 10.5.dp.toSp() }
    val labelStyle = TextStyle(fontFamily = NumeralStyle.fontFamily, fontFeatureSettings = "tnum", fontSize = small, color = colors.muted)
    val maxStyle = TextStyle(fontFamily = NumeralStyle.fontFamily, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold, fontSize = with(density) { 13.dp.toSp() }, color = colors.ink)

    Box(modifier.clearAndSetSemantics { contentDescription = if (empty) emptyText else description }) {
        if (empty) {
            Text(emptyText, Modifier.align(Alignment.Center), color = colors.muted, fontSize = 13.sp)
            return@Box
        }
        Canvas(Modifier.matchParentSize()) {
            val plot = Plot(
                left = 34.dp.toPx(),
                top = 24.dp.toPx(),
                right = size.width - 10.dp.toPx(),
                bottom = size.height - 22.dp.toPx(),
                spanMs = spanMs,
                maxValue = axis.max,
            )
            drawGrid(plot, yLabels, xLabels, measurer, labelStyle, colors)
            for (segment in trip.overLimit) {
                val x0 = plot.x(segment.startOffsetMs)
                val x1 = maxOf(plot.x(segment.endOffsetMs), x0 + 1.dp.toPx())
                drawRect(colors.red.copy(alpha = 0.16f), Offset(x0, plot.top), Size(x1 - x0, plot.bottom - plot.top))
            }
            clipRect(right = plot.left + (plot.right - plot.left) * reveal.value + 8.dp.toPx()) {
                drawSeries(plot, trip.series, unit, colors, trip, mini = false)
            }
            val at = trip.maxAtOffsetMs
            val showMax = at != null && trip.maxMps > 0
            val maxLayout = measurer.measure(maxLabel, maxStyle)
            val mx = at?.let { plot.x(it) } ?: 0f
            val my = plot.y(maxValue)
            val maxW = maxLayout.size.width.toFloat()
            val maxLeft = (mx - maxW / 2).coerceIn(plot.left, plot.right - maxW)
            val maxBottom = my - 8.dp.toPx()
            val maxRect = LabelRect(maxLeft, maxBottom - maxLayout.size.height, maxLeft + maxW, maxBottom)
            if (limit != null && limitLabel != null) {
                val y = plot.y(limit)
                drawLine(
                    colors.muted,
                    Offset(plot.left, y),
                    Offset(plot.right, y),
                    1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())),
                )
                val layout = measurer.measure(limitLabel, labelStyle)
                val marker = 6.dp.toPx()
                val avoid = if (showMax) listOf(maxRect, LabelRect(mx - marker, my - marker, mx + marker, my + marker)) else emptyList()
                val ink = trip.series.map { InkColumn(plot.x(it.offsetMs), plot.y(unit.fromMps(it.maxMps)), plot.y(unit.fromMps(it.minMps))) }
                val spot = LabelPlacement.limitLabel(
                    lineY = y,
                    width = layout.size.width.toFloat(),
                    height = layout.size.height.toFloat(),
                    plot = LabelRect(plot.left + 4.dp.toPx(), plot.top, plot.right, plot.bottom),
                    gap = 3.dp.toPx(),
                    margin = 3.dp.toPx(),
                    ink = ink,
                    avoid = avoid,
                )
                if (!spot.clear) {
                    // Nowhere free of the line: back the label with a chip in the card colour so it stays legible.
                    val padX = 4.dp.toPx()
                    val padY = 1.dp.toPx()
                    drawRoundRect(
                        colors.surface1.copy(alpha = 0.9f),
                        Offset(spot.rect.left - padX, spot.rect.top - padY),
                        Size(spot.rect.width + 2 * padX, spot.rect.height + 2 * padY),
                        CornerRadius(4.dp.toPx()),
                    )
                }
                drawText(layout, topLeft = Offset(spot.rect.left, spot.rect.top))
            }
            if (showMax && reveal.value >= 0.98f) {
                drawCircle(colors.background, 4.5.dp.toPx(), Offset(mx, my))
                drawCircle(if (maxOver) colors.red else colors.amber, 4.5.dp.toPx(), Offset(mx, my), style = Stroke(2.dp.toPx()))
                drawText(maxLayout, topLeft = Offset(maxRect.left, maxRect.top))
            }
        }
    }
}

/** Small sparkline of a trip for history rows: mean line and fill, red where over the limit. */
@Composable
fun MiniSpeedChart(trip: TripSummary, unit: SpeedUnit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Canvas(modifier.clearAndSetSemantics { }) {
        if (trip.series.isEmpty()) {
            drawLine(colors.line, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 1.5.dp.toPx())
            return@Canvas
        }
        val plot = Plot(
            left = 0f,
            top = 2.dp.toPx(),
            right = size.width,
            bottom = size.height - 2.dp.toPx(),
            spanMs = ChartScale.spanMs(trip),
            maxValue = maxOf(unit.fromMps(trip.maxMps), trip.limitMps?.let { unit.fromMps(it) } ?: 0.0, 1.0) * 1.08,
        )
        drawSeries(plot, trip.series, unit, colors, trip, mini = true)
    }
}

/** Maps trip offsets and speeds (display units) into the plot rectangle. */
private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float, val spanMs: Long, val maxValue: Double) {
    fun x(offsetMs: Long): Float = left + (right - left) * (offsetMs.toFloat() / spanMs).coerceIn(0f, 1f)
    fun y(value: Double): Float = bottom - (bottom - top) * (value / maxValue).toFloat().coerceIn(0f, 1f)
}

private fun DrawScope.drawGrid(
    plot: Plot,
    yLabels: Map<Double, String>,
    xLabels: Map<Long, String>,
    measurer: TextMeasurer,
    style: TextStyle,
    colors: SpeedColors,
) {
    drawLine(colors.line, Offset(plot.left, plot.bottom), Offset(plot.right, plot.bottom), 1.dp.toPx())
    for ((value, label) in yLabels) {
        val y = plot.y(value)
        drawLine(colors.line.copy(alpha = 0.6f), Offset(plot.left, y), Offset(plot.right, y), 1.dp.toPx())
        val layout = measurer.measure(label, style)
        drawText(layout, topLeft = Offset(plot.left - 6.dp.toPx() - layout.size.width, y - layout.size.height / 2f))
    }
    val entries = xLabels.entries.toList()
    entries.forEachIndexed { i, (offset, label) ->
        val layout = measurer.measure(label, style)
        val x = plot.x(offset)
        val left = when (i) {
            0 -> x
            else -> (x - layout.size.width / 2f).coerceAtMost(plot.right - layout.size.width)
        }
        drawText(layout, topLeft = Offset(left, plot.bottom + 5.dp.toPx()))
    }
}

private fun DrawScope.drawSeries(plot: Plot, points: List<SeriesPoint>, unit: SpeedUnit, colors: SpeedColors, trip: TripSummary, mini: Boolean) {
    if (points.isEmpty()) return
    fun px(p: SeriesPoint) = plot.x(p.offsetMs)
    val mean = Path()
    points.forEachIndexed { i, p ->
        val x = px(p)
        val y = plot.y(unit.fromMps(p.meanMps))
        if (i == 0) mean.moveTo(x, y) else mean.lineTo(x, y)
    }
    if (points.size == 1) mean.lineTo(px(points[0]) + 1f, plot.y(unit.fromMps(points[0].meanMps)))
    val firstX = px(points.first())
    val lastX = maxOf(px(points.last()), firstX + 1f)

    if (!mini) {
        // The min..max band of each bucket.
        val band = Path()
        points.forEachIndexed { i, p ->
            val y = plot.y(unit.fromMps(p.maxMps))
            if (i == 0) band.moveTo(px(p), y) else band.lineTo(px(p), y)
        }
        for (p in points.asReversed()) band.lineTo(px(p), plot.y(unit.fromMps(p.minMps)))
        band.close()
        drawPath(band, colors.amber.copy(alpha = 0.16f))
    }

    val area = Path().apply {
        addPath(mean)
        lineTo(lastX, plot.bottom)
        lineTo(firstX, plot.bottom)
        close()
    }
    drawPath(area, Brush.verticalGradient(listOf(colors.amber.copy(alpha = if (mini) 0.26f else 0.30f), colors.amber.copy(alpha = 0.02f)), plot.top, plot.bottom))
    val stroke = Stroke((if (mini) 1.5f else 2f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(mean, colors.amber, style = stroke)
    for (segment in trip.overLimit) {
        val x0 = plot.x(segment.startOffsetMs)
        val x1 = maxOf(plot.x(segment.endOffsetMs), x0 + 1f)
        clipRect(left = x0, right = x1) {
            if (mini) drawPath(area, colors.red.copy(alpha = 0.22f))
            drawPath(mean, colors.red, style = Stroke(stroke.width * 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private const val REVEAL_MS = 700
