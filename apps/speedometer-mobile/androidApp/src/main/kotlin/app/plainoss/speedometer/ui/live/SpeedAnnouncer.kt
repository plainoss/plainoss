package app.plainoss.speedometer.ui.live

import app.plainoss.speedometer.R

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.SpeedTheme
import androidx.compose.ui.res.stringResource

const val ANNOUNCER_TAG = "speed_announcer"

/** Screen readers hear the speed at most this often. */
const val ANNOUNCE_INTERVAL_MS = 10_000L

/**
 * An invisible live region: speaks the speed at most every 10 s (only when it changed) and
 * immediately when the speed alert triggers.
 */
@Composable
fun SpeedAnnouncer(state: SpeedState, modifier: Modifier = Modifier) {
    val format = rememberSpeedFormat()
    var text by remember { mutableStateOf("") }
    var urgent by remember { mutableStateOf(false) }
    var lastAt by remember { mutableLongStateOf(Long.MIN_VALUE / 2) }
    var crossings by remember { mutableIntStateOf(state.alert.crossings) }
    val unit = state.settings.unit
    val speed = state.displaySpeed
    val limit = state.settings.limitInUnit
    // Resolved in composition: plurals need it. The effect below decides what to announce.
    val spoken = speed?.let { format.spokenSpeed(it, unit) } ?: stringResource(R.string.speak_no_speed)
    val overLimit = limit?.let { stringResource(R.string.speak_over_limit, spoken, format.spokenSpeed(it, unit)) }
    LaunchedEffect(state.nowMs, state.alert.crossings, speed, unit) {
        if (state.alert.crossings > crossings && overLimit != null) {
            crossings = state.alert.crossings
            text = overLimit
            urgent = true
            lastAt = state.nowMs
        } else if (state.nowMs - lastAt >= ANNOUNCE_INTERVAL_MS && spoken != text) {
            crossings = state.alert.crossings
            text = spoken
            urgent = false
            lastAt = state.nowMs
        }
    }
    Box(
        modifier
            .size(1.dp)
            .testTag(ANNOUNCER_TAG)
            .clearAndSetSemantics {
                liveRegion = if (urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite
                contentDescription = text
            },
    )
}

/** A red glow pulsing in from the screen edges while over the limit. Draw-only, no input. */
@Composable
fun OverLimitEdge(active: Boolean, modifier: Modifier = Modifier) {
    if (!active) return
    val red = SpeedTheme.colors.red
    val reduced = rememberReducedMotion()
    val alpha = if (reduced) {
        0.28f
    } else {
        val transition = rememberInfiniteTransition(label = "edge")
        val value by transition.animateFloat(0.18f, 0.42f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "edge-alpha")
        value
    }
    Canvas(modifier.fillMaxSize()) {
        val depth = 40.dp.toPx()
        val glow = red.copy(alpha = alpha)
        val clear = Color.Transparent
        drawRect(Brush.horizontalGradient(listOf(glow, clear), 0f, depth), size = Size(depth, size.height))
        drawRect(
            Brush.horizontalGradient(listOf(clear, glow), size.width - depth, size.width),
            topLeft = Offset(size.width - depth, 0f),
            size = Size(depth, size.height),
        )
        drawRect(Brush.verticalGradient(listOf(glow, clear), 0f, depth), size = Size(size.width, depth))
        drawRect(
            Brush.verticalGradient(listOf(clear, glow), size.height - depth, size.height),
            topLeft = Offset(0f, size.height - depth),
            size = Size(size.width, depth),
        )
    }
}
