package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.R

import app.plainoss.suntracker.ui.i18n.weekdayDayLabel
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.PhaseSpan
import app.plainoss.suntracker.core.PhaseTimeline
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

private const val VISIBLE_HOURS = 10f
private const val SNAP_MINUTES = 5L
private const val HOUR = 3_600_000L

/**
 * The app's single time control: a tape painted with the real light phases that slides
 * under a fixed centre line. Drag or fling it to move through time; it rolls on into the
 * previous or next day and snaps to sunrise, solar noon and sunset with a haptic tick.
 */
@Composable
fun TimeRibbon(
    state: SunState,
    onScrub: (Long) -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val currentState by rememberUpdatedState(state)
    val currentOnScrub by rememberUpdatedState(onScrub)
    var widthPx by remember { mutableFloatStateOf(0f) }
    val millisPerPx = TimeRibbonMath.millisPerPx(widthPx, VISIBLE_HOURS, HOUR)

    // Snap targets and phase spans for the selected day and its neighbours, so a fling across
    // midnight still snaps and dragging draws cached spans instead of calling SolarCalculator per px.
    val ribbonDays = remember(state.place.key, state.date) {
        val days = listOf(-1, 0, 1).map {
            SunCalendar.sunDay(state.date.plus(DatePeriod(days = it)), state.latitude, state.longitude, state.zoneId)
        }
        val targets = days.flatMap { d -> listOfNotNull(d.sunrise, d.sunset, d.solarNoonMillis) }.sorted()
        val spans = days.flatMap { d -> PhaseTimeline.spans(d, state.latitude, state.longitude) }
        RibbonDayCache(targets, spans)
    }
    val snapTargets = ribbonDays.snapTargets
    val phaseSpans = ribbonDays.phaseSpans
    val bandPath = remember { Path() }
    val labelStyle = remember(contentColor) { TextStyle(color = contentColor.copy(alpha = 0.75f), fontSize = 11.sp, fontFeatureSettings = "tnum") }
    val midnightStyle = remember(contentColor) { labelStyle.copy(fontWeight = FontWeight.SemiBold, color = contentColor) }

    // While a gesture or fling runs, the ribbon owns the time: every step builds on the previous
    // one instead of on the last drawn state, which lags fast drags by a frame or more.
    val gesture = remember { RibbonGesture() }
    val currentSnapTargets by rememberUpdatedState(snapTargets)
    val currentMillisPerPx by rememberUpdatedState(millisPerPx)

    fun move(deltaPx: Float) {
        val from = gesture.millis ?: currentState.epochMillis
        val next = from - (deltaPx * currentMillisPerPx).roundToLong()
        gesture.millis = next
        if (currentSnapTargets.any { (it - from) * (it - next) < 0 }) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        currentOnScrub(next)
    }

    fun start() {
        // A new touch stops a running fling or snap so two writers never fight over the time.
        gesture.fling?.cancel()
        gesture.fling = null
        gesture.millis = gesture.millis ?: currentState.epochMillis
    }

    fun settle(velocity: Float) {
        gesture.fling = scope.launch {
            try {
                var last = 0f
                AnimationState(0f, velocity).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
                    move(value - last)
                    last = value
                }
                val now = gesture.millis ?: return@launch
                val target = currentSnapTargets.minByOrNull { abs(it - now) }
                if (target != null && abs(target - now) <= SNAP_MINUTES * 60_000L) {
                    // Animate a 0..1 fraction: epoch millis do not fit a Float without losing a minute.
                    Animatable(0f).animateTo(1f, tween(220)) {
                        val at = now + ((target - now) * value).roundToLong()
                        gesture.millis = at
                        currentOnScrub(at)
                    }
                    currentOnScrub(target)
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
            } finally {
                // Only the latest gesture hands the time back to the shared state.
                if (gesture.fling == coroutineContext[Job]) {
                    gesture.millis = null
                    gesture.fling = null
                }
            }
        }
    }

    val draggableState = rememberDraggableState { move(it) }
    val time = state.timeText()
    val description = stringResource(R.string.ribbon_description, time, Names.phase(state.phase))
    val backHour = stringResource(R.string.ribbon_back_hour)
    val forwardHour = stringResource(R.string.ribbon_forward_hour)
    val backTenMinutes = stringResource(R.string.ribbon_back_ten_minutes)
    val forwardTenMinutes = stringResource(R.string.ribbon_forward_ten_minutes)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .draggable(
                draggableState,
                Orientation.Horizontal,
                onDragStarted = { start() },
                onDragStopped = { settle(it) },
            )
            .semantics {
                contentDescription = description
                stateDescription = time
                customActions = listOf(
                    CustomAccessibilityAction(backHour) { onScrub(state.epochMillis - HOUR); true },
                    CustomAccessibilityAction(forwardHour) { onScrub(state.epochMillis + HOUR); true },
                    CustomAccessibilityAction(backTenMinutes) { onScrub(state.epochMillis - 10 * 60_000L); true },
                    CustomAccessibilityAction(forwardTenMinutes) { onScrub(state.epochMillis + 10 * 60_000L); true },
                )
            },
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val millisPerPx = TimeRibbonMath.millisPerPx(size.width, VISIBLE_HOURS, HOUR)
        if (millisPerPx <= 0f) return@Canvas
        val bandTop = 6.dp.toPx()
        val bandHeight = 26.dp.toPx()
        val radius = bandHeight / 2
        val center = size.width / 2
        val startMillis = state.epochMillis - (center * millisPerPx).toLong()
        fun xOf(t: Long) = center + (t - state.epochMillis) / millisPerPx

        val endMillis = startMillis + (size.width * millisPerPx).toLong()

        // Phase-coloured band painted from cached spans (with SolarCalculator fallback only outside the 3-day window).
        bandPath.reset()
        bandPath.addRoundRect(RoundRect(0f, bandTop, size.width, bandTop + bandHeight, CornerRadius(radius)))
        clipPath(bandPath) {
            drawRect(PhaseColors.of(SunPhase.Night), Offset(0f, bandTop), Size(size.width, bandHeight))
            for (span in phaseSpans) {
                if (span.endMillis <= startMillis) continue
                if (span.startMillis >= endMillis) break
                val left = xOf(span.startMillis).coerceAtLeast(0f)
                val right = xOf(span.endMillis).coerceAtMost(size.width)
                if (right > left) {
                    drawRect(PhaseColors.of(span.phase), Offset(left, bandTop), Size(right - left + 0.6f, bandHeight))
                }
            }
            val firstSpanStart = phaseSpans.firstOrNull()?.startMillis ?: endMillis
            val lastSpanEnd = phaseSpans.lastOrNull()?.endMillis ?: startMillis
            if (startMillis < firstSpanStart || endMillis > lastSpanEnd) {
                val step = 6f
                var x = 0f
                while (x < size.width) {
                    val t = startMillis + (x * millisPerPx).toLong()
                    if (t < firstSpanStart || t >= lastSpanEnd) {
                        val phase = SunPhase.of(SolarCalculator.position(t, state.latitude, state.longitude).geometricAltitude)
                        drawRect(PhaseColors.of(phase), Offset(x, bandTop), Size(step + 0.6f, bandHeight))
                    }
                    x += step
                }
            }
        }

        // Hour ticks and labels in local time; midnight gets the date.
        val offsetMin = SunCalendar.offsetMinutes(startMillis, state.zoneId)
        val localStart = startMillis + offsetMin * 60_000L
        var tick = startMillis - localStart.mod(HOUR) + HOUR
        var tickCount = 0
        while (tick < endMillis && tickCount < TimeRibbonMath.MAX_TICKS) {
            tickCount++
            val local = SunCalendar.localDateTime(tick, state.zoneId)
            val x = xOf(tick)
            val major = local.hour % 3 == 0
            drawLine(
                contentColor.copy(alpha = if (major) 0.55f else 0.25f),
                Offset(x, bandTop + bandHeight + 3.dp.toPx()),
                Offset(x, bandTop + bandHeight + if (major) 9.dp.toPx() else 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            if (major) {
                val text = if (local.hour == 0) {
                    // Midnight ticks show the weekday and day, e.g. "Sat 28", in the device language.
                    local.date.weekdayDayLabel()
                } else {
                    local.hour.toString().padStart(2, '0')
                }
                val style = if (local.hour == 0) midnightStyle else labelStyle
                val layout = measurer.measure(text, style)
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, bandTop + bandHeight + 11.dp.toPx()))
            }
            tick += HOUR
        }

        // Sunrise, noon and sunset markers on the band.
        snapTargets.forEach { t ->
            val x = xOf(t)
            if (x in 0f..size.width) drawCircle(Color.White.copy(alpha = 0.9f), 2.5.dp.toPx(), Offset(x, bandTop + bandHeight / 2))
        }

        // Fixed centre line with a sun knob.
        val knobY = bandTop + bandHeight / 2
        drawLine(contentColor, Offset(center, 0f), Offset(center, bandTop + bandHeight + 10.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.Black.copy(alpha = 0.25f), 9.dp.toPx(), Offset(center, knobY + 1.dp.toPx()))
        drawCircle(PhaseColors.Sun, 8.dp.toPx(), Offset(center, knobY))
        drawCircle(Color.White, 8.dp.toPx(), Offset(center, knobY), style = Stroke(2.dp.toPx()))
    }
}

private data class RibbonDayCache(val snapTargets: List<Long>, val phaseSpans: List<PhaseSpan>)

/** The ribbon's own position during a drag or fling, and the running fling. */
private class RibbonGesture {
    var millis: Long? = null
    var fling: Job? = null
}
