package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.i18n.weekdayDayLabel
import app.plainoss.suntracker.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val reducedMotion = rememberReducedMotion()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val ribbonHeight = (42.dp + 22.dp * fontScale).coerceAtLeast(64.dp)
    val currentState by rememberUpdatedState(state)
    val currentOnScrub by rememberUpdatedState(onScrub)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val millisPerPx = VISIBLE_HOURS * HOUR / widthPx

    // Snap targets for the selected day and its neighbours, so a fling across midnight still snaps.
    val snapTargets = remember(state.place.key, state.date) {
        listOf(-1, 0, 1)
            .map { SunCalendar.sunDay(state.date.plus(DatePeriod(days = it)), state.latitude, state.longitude, state.zoneId) }
            .flatMap { d -> listOfNotNull(d.sunrise, d.sunset, d.solarNoonMillis) }
            .sorted()
    }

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
                if (!reducedMotion) {
                    var last = 0f
                    AnimationState(0f, velocity).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
                        move(value - last)
                        last = value
                    }
                }
                val now = gesture.millis ?: return@launch
                val target = currentSnapTargets.minByOrNull { abs(it - now) }
                if (target != null && abs(target - now) <= SNAP_MINUTES * 60_000L) {
                    if (!reducedMotion) {
                        // Animate a 0..1 fraction: epoch millis do not fit a Float without losing a minute.
                        Animatable(0f).animateTo(1f, tween(220)) {
                            val at = now + ((target - now) * value).roundToLong()
                            gesture.millis = at
                            currentOnScrub(at)
                        }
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

    fun seekTo(targetMillis: Long) {
        gesture.fling?.cancel()
        gesture.fling = null
        gesture.millis = null
        val snap = currentSnapTargets.minByOrNull { abs(it - targetMillis) }
        if (snap != null && abs(snap - targetMillis) <= SNAP_MINUTES * 60_000L) {
            currentOnScrub(snap)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        } else {
            currentOnScrub(targetMillis)
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    val draggableState = rememberDraggableState { move(it) }
    val time = state.timeText()
    val description = stringResource(R.string.ribbon_description, time, Names.phase(state.phase))
    val backHour = stringResource(R.string.ribbon_back_hour)
    val forwardHour = stringResource(R.string.ribbon_forward_hour)
    val backTenMinutes = stringResource(R.string.ribbon_back_ten_minutes)
    val forwardTenMinutes = stringResource(R.string.ribbon_forward_ten_minutes)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            IconButton(
                onClick = { seekTo(currentState.epochMillis - 10 * 60_000L) },
                modifier = Modifier.size(48.dp).testTag("ribbon_step_back"),
            ) {
                Icon(AppIcons.ChevronLeft, contentDescription = backTenMinutes, tint = contentColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(ribbonHeight)
                    .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val deltaPx = offset.x - widthPx / 2f
                            seekTo(currentState.epochMillis + (deltaPx * currentMillisPerPx).roundToLong())
                        }
                    }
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
        val bandTop = 6.dp.toPx()
        val bandHeight = 26.dp.toPx()
        val radius = bandHeight / 2
        val center = size.width / 2
        val startMillis = state.epochMillis - (center * millisPerPx).toLong()
        fun xOf(t: Long) = center + (t - state.epochMillis) / millisPerPx

        // Phase-coloured band, sampled every 3 px.
        val band = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, bandTop, size.width, bandTop + bandHeight, CornerRadius(radius)))
        }
        clipPath(band) {
            val step = 3f
            var x = 0f
            while (x < size.width) {
                val t = startMillis + (x * millisPerPx).toLong()
                val phase = SunPhase.of(SolarCalculator.position(t, state.latitude, state.longitude).geometricAltitude)
                drawRect(PhaseColors.of(phase), Offset(x, bandTop), Size(step + 0.6f, bandHeight))
                x += step
            }
        }

        // Hour ticks and labels in local time; midnight gets the date.
        val offsetMin = SunCalendar.offsetMinutes(startMillis, state.zoneId)
        val localStart = startMillis + offsetMin * 60_000L
        var tick = startMillis - localStart.mod(HOUR) + HOUR
        val labelStyle = TextStyle(color = contentColor.copy(alpha = 0.75f), fontSize = 11.sp, fontFeatureSettings = "tnum")
        while (tick < startMillis + (size.width * millisPerPx).toLong()) {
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
                val style = if (local.hour == 0) labelStyle.copy(fontWeight = FontWeight.SemiBold, color = contentColor) else labelStyle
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
        drawCircle(Color.White, 8.dp.toPx(), Offset(center, knobY), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
            IconButton(
                onClick = { seekTo(currentState.epochMillis + 10 * 60_000L) },
                modifier = Modifier.size(48.dp).testTag("ribbon_step_forward"),
            ) {
                Icon(AppIcons.ChevronRight, contentDescription = forwardTenMinutes, tint = contentColor)
            }
        }
    }
}

/** The ribbon's own position during a drag or fling, and the running fling. */
private class RibbonGesture {
    var millis: Long? = null
    var fling: Job? = null
}
