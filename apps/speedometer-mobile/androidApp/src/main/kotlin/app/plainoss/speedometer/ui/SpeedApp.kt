package app.plainoss.speedometer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.ui.live.LiveCallbacks
import app.plainoss.speedometer.ui.live.LiveScreen
import app.plainoss.speedometer.ui.pip.PipContent
import app.plainoss.speedometer.ui.settings.SettingsScreen
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.trip.HistoryScreen
import app.plainoss.speedometer.ui.trip.TripSummaryScreen

/** Top-level screens. The live screen is home; the others return to it with Back. */
enum class Screen { Live, History, Settings }

/** Activity-bound actions the app shell needs. */
@Immutable
data class AppCallbacks(
    val onFloat: () -> Unit = {},
    val onHud: () -> Unit = {},
    val onRequestLocation: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenLocationSettings: () -> Unit = {},
)

/**
 * The app shell: picture-in-picture content, a pending trip summary, or one of the
 * [Screen]s. [overlay] draws over everything (the Float host's prompt).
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
    var screen by rememberSaveable { mutableStateOf(Screen.Live) }
    BackHandler(enabled = screen != Screen.Live && ui.finished == null) { screen = Screen.Live }
    Box(modifier.fillMaxSize().background(SpeedTheme.colors.background)) {
        val finished = ui.finished
        when {
            finished != null -> TripSummaryScreen(
                finished = finished,
                unit = ui.speed.settings.unit,
                saveHistory = ui.app.saveHistory,
                onSave = actions::saveFinishedTrip,
                onDiscard = actions::discardFinishedTrip,
                onDone = actions::dismissFinishedTrip,
            )
            screen == Screen.History -> HistoryScreen(
                trips = ui.trips,
                unit = ui.speed.settings.unit,
                onRefresh = actions::refreshTrips,
                onDelete = actions::deleteTrip,
                onBack = { screen = Screen.Live },
            )
            screen == Screen.Settings -> SettingsScreen(ui, actions, onBack = { screen = Screen.Live })
            else -> LiveScreen(
                ui = ui,
                actions = actions,
                callbacks = LiveCallbacks(
                    onFloat = callbacks.onFloat,
                    onHud = callbacks.onHud,
                    onHistory = { screen = Screen.History },
                    onSettings = { screen = Screen.Settings },
                    onRequestLocation = callbacks.onRequestLocation,
                    onOpenAppSettings = callbacks.onOpenAppSettings,
                    onOpenLocationSettings = callbacks.onOpenLocationSettings,
                ),
                hudAvailable = hudAvailable,
            )
        }
        overlay()
    }
}
