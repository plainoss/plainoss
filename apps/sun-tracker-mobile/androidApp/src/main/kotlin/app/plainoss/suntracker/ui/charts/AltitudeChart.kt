package app.plainoss.suntracker.ui.charts

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.sky.dayLengthText
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlin.math.abs

/** Plot area of the altitude chart inside its canvas, with axis gutters. */
private class AltitudeFrame(size: Size, density: Density, private val top: Double) {
    private val bottom = DayModel.ALTITUDE_BOTTOM
    val left = with(density) { 34.dp.toPx() }
    val right = size.width
    val plotTop = with(density) { 10.dp.toPx() }
    val plotBottom = size.height - with(density) { 20.dp.toPx() }

    fun x(minute: Float) = left + (right - left) * minute / MINUTES_PER_DAY
    fun y(altitude: Double) = (plotTop + (plotBottom - plotTop) * ((top - altitude) / (top - bottom))).toFloat()
    fun minuteAt(x: Float) = ((x - left) / (right - left) * MINUTES_PER_DAY).coerceIn(0f, MINUTES_PER_DAY - 0.5f)
}

/** The day's altitude curve against the light-phase bands; drag or tap to scrub along the day. */
@Composable
internal fun AltitudeCard(model: DayModel, sun: SunState, onScrub: (Long) -> Unit, modifier: Modifier = Modifier) {
    val zone = model.place.zoneId
    val subtitle = stringResource(
        R.string.chart_altitude_subtitle,
        signedDegrees(model.day.noonAltitude, 1),
        SunCalendar.formatTime(model.day.solarNoonMillis, zone),
    )
    ChartCard(modifier) {
        CardTitle(stringResource(R.string.chart_altitude_title), subtitle)
        Spacer(Modifier.height(16.dp))
        AltitudeChart(model, sun, onScrub, Modifier.fillMaxWidth().height(200.dp))
    }
}

@Composable
private fun AltitudeChart(model: DayModel, sun: SunState, onScrub: (Long) -> Unit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val scrubber = rememberScrubber(model, onScrub)
    val currentEpoch by rememberUpdatedState(sun.epochMillis)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val curveColor = MaterialTheme.colorScheme.onSurface
    val altitudeNow = sun.sun.geometricAltitude
    val description = stringResource(
        R.string.chart_altitude_description,
        dayLengthText(LocalResources.current, model.day),
        signedDegrees(model.day.noonAltitude, 0),
        SunCalendar.formatTime(model.day.solarNoonMillis, model.place.zoneId),
        sun.timeText(),
        signedDegrees(altitudeNow, 0),
    )

    fun scrubAt(x: Float, width: Float, height: Float, density: Density) {
        val frame = AltitudeFrame(Size(width, height), density, scrubber.day.altitudeTop)
        scrubber.scrub(scrubber.day.clock.epochAt(frame.minuteAt(x)), currentEpoch)
    }

    Box(
        modifier
            .semantics {
                testTag = "chart_altitude"
                contentDescription = description
            }
            .pointerInput(Unit) { detectTapGestures { scrubAt(it.x, size.width.toFloat(), size.height.toFloat(), this) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    scrubAt(change.position.x, size.width.toFloat(), size.height.toFloat(), this)
                }
            },
    ) {
        Crossfade(model, animationSpec = tween(350), label = "altitudeCurve") { m ->
            Canvas(Modifier.fillMaxSize()) { drawAltitudeChart(m, measurer, labelColor, curveColor) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val frame = AltitudeFrame(size, this, model.altitudeTop)
            val x = frame.x(model.clock.minuteOf(sun.epochMillis))
            val y = frame.y(altitudeNow.coerceIn(DayModel.ALTITUDE_BOTTOM, model.altitudeTop))
            drawLine(curveColor.copy(alpha = 0.45f), Offset(x, frame.plotTop), Offset(x, frame.plotBottom), 1.5.dp.toPx())
            drawCircle(Color.Black.copy(alpha = 0.2f), 8.dp.toPx(), Offset(x, y + 1.5.dp.toPx()))
            drawCircle(PhaseColors.Sun, 7.dp.toPx(), Offset(x, y))
            drawCircle(Color.White, 7.dp.toPx(), Offset(x, y), style = Stroke(2.5.dp.toPx()))
        }
    }
}

private fun DrawScope.drawAltitudeChart(model: DayModel, measurer: TextMeasurer, labelColor: Color, curveColor: Color) {
    val top = model.altitudeTop
    val frame = AltitudeFrame(size, this, top)
    val labelStyle = TextStyle(color = labelColor, fontSize = 11.sp, fontFeatureSettings = "tnum")

    // Faint horizontal light-phase bands.
    val phases = SunPhase.entries
    phases.forEachIndexed { i, phase ->
        val low = phase.minAltitude.coerceAtLeast(DayModel.ALTITUDE_BOTTOM)
        val high = phases.getOrNull(i + 1)?.minAltitude?.coerceAtMost(top) ?: top
        if (high > low) {
            val y0 = frame.y(high)
            drawRect(PhaseColors.of(phase).copy(alpha = 0.16f), Offset(frame.left, y0), Size(frame.right - frame.left, frame.y(low) - y0))
        }
    }

    // Six-hourly grid and hour labels.
    for (hour in 0..24 step 6) {
        val x = frame.x(hour * 60f)
        drawLine(labelColor.copy(alpha = 0.18f), Offset(x, frame.plotTop), Offset(x, frame.plotBottom), 1.dp.toPx())
        val layout = measurer.measure(hour.toString().padStart(2, '0'), labelStyle)
        val lx = (x - layout.size.width / 2f).coerceIn(frame.left, size.width - layout.size.width)
        drawText(layout, topLeft = Offset(lx, frame.plotBottom + 4.dp.toPx()))
    }
    val axis = buildList {
        add(top)
        if (top >= 40) add((top / 20).toInt() * 10.0)
        add(0.0)
        add(DayModel.ALTITUDE_BOTTOM)
    }
    axis.forEach { altitude ->
        val layout = measurer.measure(signedDegrees(altitude, 0), if (altitude == 0.0) labelStyle.copy(fontWeight = FontWeight.SemiBold) else labelStyle)
        drawText(layout, topLeft = Offset(frame.left - layout.size.width - 6.dp.toPx(), frame.y(altitude) - layout.size.height / 2f))
    }

    // Horizon, emphasised.
    val horizon = frame.y(0.0)
    drawLine(curveColor.copy(alpha = 0.6f), Offset(frame.left, horizon), Offset(frame.right, horizon), 1.5.dp.toPx())

    // The curve, broken where the clock jumps on DST days; sunlit part filled.
    val segments = curveSegments(model.altitude)
    val line = Path()
    val fill = Path()
    segments.forEach { segment ->
        segment.forEachIndexed { i, s ->
            val p = Offset(frame.x(s.minute), frame.y(s.altitude))
            if (i == 0) {
                line.moveTo(p.x, p.y)
                fill.moveTo(p.x, horizon)
            }
            if (i > 0) line.lineTo(p.x, p.y)
            fill.lineTo(p.x, p.y)
        }
        fill.lineTo(frame.x(segment.last().minute), horizon)
        fill.close()
    }
    clipRect(frame.left, frame.plotTop, frame.right, frame.plotBottom) {
        clipRect(bottom = horizon) { drawPath(fill, PhaseColors.Sun.copy(alpha = 0.3f)) }
        drawPath(line, curveColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(
            labelColor.copy(alpha = 0.5f),
            Offset(frame.x(model.clock.minuteOf(model.day.solarNoonMillis)), frame.y(model.day.noonAltitude)),
            Offset(frame.x(model.clock.minuteOf(model.day.solarNoonMillis)), horizon),
            1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
    }

    // Noon altitude label above the peak.
    val peak = Offset(frame.x(model.clock.minuteOf(model.day.solarNoonMillis)), frame.y(model.day.noonAltitude.coerceAtMost(top)))
    val noonLabel = measurer.measure(signedDegrees(model.day.noonAltitude, 1), labelStyle.copy(color = curveColor, fontWeight = FontWeight.SemiBold))
    drawText(
        noonLabel,
        topLeft = Offset(
            (peak.x - noonLabel.size.width / 2f).coerceIn(frame.left, size.width - noonLabel.size.width),
            (peak.y - noonLabel.size.height - 4.dp.toPx()).coerceAtLeast(0f),
        ),
    )
}

/** Splits samples wherever the local clock jumps (DST), so the curve never draws backwards. */
internal fun curveSegments(samples: List<AltitudeSample>): List<List<AltitudeSample>> {
    val maxStep = DayModel.ALTITUDE_STEP_MILLIS / 60_000f * 1.5f
    val segments = mutableListOf<MutableList<AltitudeSample>>()
    samples.forEach { s ->
        val current = segments.lastOrNull()
        val previous = current?.last()
        if (previous == null || s.minute < previous.minute || abs(s.minute - previous.minute) > maxStep) {
            segments += mutableListOf(s)
        } else {
            current += s
        }
    }
    return segments
}
