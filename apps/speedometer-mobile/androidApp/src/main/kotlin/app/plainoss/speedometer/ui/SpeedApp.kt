package app.plainoss.speedometer.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.ui.live.LiveCallbacks
import app.plainoss.speedometer.ui.live.LiveScreen
import app.plainoss.speedometer.ui.pip.PipContent
import app.plainoss.speedometer.ui.settings.SettingsScreen
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.trip.HistoryScreen
import app.plainoss.speedometer.ui.trip.TripDetailScreen
import app.plainoss.speedometer.ui.trip.TripSummaryScreen
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

/** Screens above the live screen (home). Each has a stable [key] so the stack survives process death. */
sealed interface Route {
    val key: String

    data object History : Route {
        override val key = "history"
    }

    data object Settings : Route {
        override val key = "settings"
    }

    data class Trip(val id: String) : Route {
        override val key = "trip:$id"
    }

    companion object {
        fun parse(key: String): Route? = when {
            key == History.key -> History
            key == Settings.key -> Settings
            key.startsWith("trip:") -> key.removePrefix("trip:").takeIf { id -> id.isNotEmpty() && id.all { it in '0'..'9' } }?.let(::Trip)
            else -> null
        }
    }
}

/** Saves the back stack as plain strings in the saved instance state. */
val RouteStackSaver: Saver<List<Route>, ArrayList<String>> = Saver(
    save = { stack -> ArrayList(stack.map { it.key }) },
    restore = { keys -> keys.mapNotNull(Route::parse) },
)

/** Activity-bound actions the app shell needs. */
@Immutable
data class AppCallbacks(
    val onFloat: () -> Unit = {},
    val onHud: () -> Unit = {},
    val onRequestLocation: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenLocationSettings: () -> Unit = {},
)

/** What fills the window: the live screen, a [Route], or a finished trip's summary over everything. */
private data class Pane(val key: String, val depth: Int, val route: Route?)

private val LivePane = Pane("live", 0, null)
private val SummaryPane = Pane("summary", Int.MAX_VALUE, null)

/**
 * The app shell: picture-in-picture content, a pending trip summary, or the live screen with
 * a small back stack of [Route]s (history, trip detail, settings). Screens slide and fade a
 * little; Back is predictive (the screen shrinks toward the swipe while the gesture runs).
 * The stack survives rotation and process death. [overlay] draws over everything (the Float
 * host's prompt).
 */
@Composable
fun SpeedApp(
    ui: SpeedUi,
    actions: SpeedUiActions,
    callbacks: AppCallbacks,
    modifier: Modifier = Modifier,
    inPip: Boolean = false,
    hudAvailable: Boolean = false,
    overlay: @Composable () -> Unit = {},
) {
    if (inPip) {
        PipContent(ui.speed, modifier)
        return
    }
    if (!ui.ready) {
        // Saved settings load within milliseconds; a black frame avoids flashing defaults.
        Box(modifier.fillMaxSize().background(SpeedTheme.colors.background))
        return
    }
    var stack by rememberSaveable(stateSaver = RouteStackSaver) { mutableStateOf(emptyList<Route>()) }
    fun push(route: Route) {
        if (stack.lastOrNull() != route) stack = stack + route
    }
    fun pop() {
        stack = stack.dropLast(1)
    }

    val finished = ui.finished
    val pane = when {
        finished != null -> SummaryPane
        stack.isEmpty() -> LivePane
        else -> stack.last().let { Pane(it.key, stack.size, it) }
    }

    // Predictive back: the top screen follows the gesture, then pops.
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var backKey by remember { mutableStateOf<String?>(null) }
    PredictiveBackHandler(enabled = stack.isNotEmpty() && finished == null) { events ->
        backKey = pane.key
        try {
            events.collect { event ->
                backProgress = event.progress
                backEdge = event.swipeEdge
            }
            pop()
        } catch (e: CancellationException) {
            backProgress = 0f
            backKey = null
            throw e
        }
    }
    LaunchedEffect(pane.key) {
        // The popped screen keeps its shrink while it fades out, then the state resets.
        delay(BACK_RESET_MS)
        backProgress = 0f
        backKey = null
    }

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.fillMaxSize().background(SpeedTheme.colors.background)) {
        AnimatedContent(
            targetState = pane,
            contentKey = { it.key },
            transitionSpec = { paneTransition(initialState, targetState, rtl) },
            label = "screens",
        ) { shown ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = if (shown.key == backKey) backProgress else 0f
                        if (p > 0f) {
                            val s = 1f - 0.08f * p
                            scaleX = s
                            scaleY = s
                            val toward = if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                            translationX = toward * p * 24.dp.toPx()
                            shape = RoundedCornerShape(28.dp * p)
                            clip = true
                        }
                    }
                    .background(SpeedTheme.colors.background),
            ) {
                PaneContent(shown, ui, actions, callbacks, hudAvailable, ::push, ::pop)
            }
        }
        overlay()
    }
}

@Composable
private fun PaneContent(
    pane: Pane,
    ui: SpeedUi,
    actions: SpeedUiActions,
    callbacks: AppCallbacks,
    hudAvailable: Boolean,
    push: (Route) -> Unit,
    pop: () -> Unit,
) {
    val unit = ui.speed.settings.unit
    when (val route = pane.route) {
        null -> {
            val finished = ui.finished
            if (pane == SummaryPane && finished != null) {
                TripSummaryScreen(
                    finished = finished,
                    unit = unit,
                    saveHistory = ui.app.saveHistory,
                    onSave = actions::saveFinishedTrip,
                    onDiscard = actions::discardFinishedTrip,
                    onDone = actions::dismissFinishedTrip,
                )
            } else if (pane != SummaryPane) {
                LiveScreen(
                    ui = ui,
                    actions = actions,
                    callbacks = LiveCallbacks(
                        onFloat = callbacks.onFloat,
                        onHud = callbacks.onHud,
                        onHistory = { push(Route.History) },
                        onSettings = { push(Route.Settings) },
                        onRequestLocation = callbacks.onRequestLocation,
                        onOpenAppSettings = callbacks.onOpenAppSettings,
                        onOpenLocationSettings = callbacks.onOpenLocationSettings,
                    ),
                    hudAvailable = hudAvailable,
                )
            }
        }
        Route.History -> HistoryScreen(
            trips = ui.trips,
            unit = unit,
            saveHistory = ui.app.saveHistory,
            onRefresh = actions::refreshTrips,
            onOpen = { push(Route.Trip(it)) },
            onDeleteAll = actions::deleteAllTrips,
            onBack = pop,
        )
        Route.Settings -> SettingsScreen(ui, actions, onBack = pop)
        is Route.Trip -> TripDetailScreen(
            id = route.id,
            trips = ui.trips,
            unit = unit,
            onRefresh = actions::refreshTrips,
            onDelete = actions::deleteTrip,
            onBack = pop,
        )
    }
}

/** Deeper screens slide in a little from the end; going back reverses it. The summary rises from below. */
private fun paneTransition(from: Pane, to: Pane, rtl: Boolean): ContentTransform {
    if (to == SummaryPane) {
        return (slideInVertically(tween(320)) { it / 8 } + fadeIn(tween(240))) togetherWith fadeOut(tween(180))
    }
    if (from == SummaryPane) {
        return fadeIn(tween(240, delayMillis = 60)) togetherWith (slideOutVertically(tween(260)) { it / 10 } + fadeOut(tween(200)))
    }
    val forward = to.depth > from.depth
    val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
    return (slideInHorizontally(tween(300)) { sign * it / 10 } + fadeIn(tween(220, delayMillis = 60))) togetherWith
        (slideOutHorizontally(tween(260)) { -sign * it / 16 } + fadeOut(tween(160)))
}

private const val BACK_RESET_MS = 450L
