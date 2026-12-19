package app.plainoss.speedometer.ui.float

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.theme.SpeedTheme

/** What the Float window shows: the widget, or the mini card after a tap. */
enum class FloatMode { Widget, Card }

/** UI state of the Float windows, driven by the overlay controller (touch, timers). */
@Stable
class FloatUiState {
    var mode by mutableStateOf(FloatMode.Widget)
    var dragging by mutableStateOf(false)

    /** The dragged widget is over the close target. */
    var hot by mutableStateOf(false)

    /** Dropped on the close target: shrink away. */
    var closing by mutableStateOf(false)

    /** The widget rests on the right edge (the card pops from that side). */
    var anchorEnd by mutableStateOf(true)
    var closeTargetVisible by mutableStateOf(false)
}

/** Callbacks of the Float window content. */
interface FloatOverlayActions {
    fun expand()
    fun openStyle()
    fun close()
    fun openApp()
}

/**
 * Content of the Float window: the widget (with a springy entrance and a shrink-away when
 * dropped on the close target) or the mini card.
 */
@Composable
fun FloatOverlay(state: SpeedState, settings: AppSettings, ui: FloatUiState, actions: FloatOverlayActions) {
    SpeedTheme(trueBlack = true) {
        val model = GaugeModel.from(state)
        when (ui.mode) {
            FloatMode.Widget -> {
                val appear = remember { Animatable(0f) }
                LaunchedEffect(ui.closing) {
                    if (ui.closing) {
                        appear.animateTo(0f, tween(170))
                    } else {
                        appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow))
                    }
                }
                Box(
                    Modifier.graphicsLayer {
                        val p = appear.value
                        alpha = p.coerceIn(0f, 1f)
                        val s = 0.55f + 0.45f * p
                        scaleX = s
                        scaleY = s
                    },
                ) {
                    FloatWidget(
                        model = model,
                        shape = settings.floatShape,
                        size = settings.floatSize,
                        opacity = if (ui.dragging) maxOf(settings.floatOpacity, 0.95f) else settings.floatOpacity,
                        lifted = ui.dragging,
                        onExpand = actions::expand,
                        onStyle = actions::openStyle,
                        onClose = actions::close,
                    )
                }
            }
            FloatMode.Card -> {
                val format = rememberSpeedFormat()
                FloatCard(
                    model = model,
                    tripDistance = format.distance(state.tripStats.distanceM, state.settings.unit.distanceUnit),
                    onOpen = actions::openApp,
                    onClose = actions::close,
                    anchorEnd = ui.anchorEnd,
                )
            }
        }
    }
}

/** Content of the close-target window. */
@Composable
fun FloatCloseOverlay(ui: FloatUiState) {
    SpeedTheme(trueBlack = true) { FloatCloseTarget(visible = ui.closeTargetVisible, hot = ui.hot) }
}
