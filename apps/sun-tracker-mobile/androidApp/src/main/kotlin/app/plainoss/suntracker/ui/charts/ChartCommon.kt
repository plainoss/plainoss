package app.plainoss.suntracker.ui.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.ui.theme.LocalSunExtras

internal val CardShape = RoundedCornerShape(24.dp)

/** Card colour that lifts off the background in both themes. */
internal val cardColor: Color
    @Composable @ReadOnlyComposable
    get() = if (LocalSunExtras.current.isDark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest

@Composable
internal fun ChartCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, shape = CardShape, color = cardColor) {
        Column(Modifier.padding(20.dp), content = content)
    }
}

@Composable
internal fun CardTitle(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Text that cross-fades when its value changes, e.g. event times when the date moves. */
@Composable
internal fun FadingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) },
        modifier = modifier,
        label = "fadingText",
    ) { Text(it, style = style, color = color) }
}

private const val SNAP_WINDOW_MILLIS = 4 * 60_000L

/**
 * Shared scrubbing behaviour of the dial and the altitude chart: gently snaps to sunrise, solar noon
 * and sunset within a few minutes and gives a haptic tick for every event passed. Reads the latest
 * day and callback, so it can live in a long-running pointer handler.
 */
internal class Scrubber(
    private val haptics: HapticFeedback,
    private val model: State<DayModel>,
    private val onScrub: State<(Long) -> Unit>,
) {
    val day: DayModel get() = model.value

    /** Scrubs from [from] towards [candidate] and returns the time it settled on. */
    fun scrub(candidate: Long, from: Long): Long {
        val m = model.value
        val to = ScrubMath.snap(candidate, m.snapTargets, SNAP_WINDOW_MILLIS)
        if (ScrubMath.crossesAny(from, to, m.eventTimes)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        if (to != from) onScrub.value(to)
        return to
    }
}

@Composable
internal fun rememberScrubber(model: DayModel, onScrub: (Long) -> Unit): Scrubber {
    val haptics = LocalHapticFeedback.current
    val currentModel = rememberUpdatedState(model)
    val currentOnScrub = rememberUpdatedState(onScrub)
    return remember(haptics) { Scrubber(haptics, currentModel, currentOnScrub) }
}
