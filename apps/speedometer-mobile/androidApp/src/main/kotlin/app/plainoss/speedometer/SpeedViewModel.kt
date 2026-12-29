package app.plainoss.speedometer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.session.SpeedSession
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Whether the live screen can show speed, or what stands in the way. */
enum class LocationGate {
    /** Precise permission and location switched on. */
    Ready,

    /** Never asked: intro card with "Allow location" over a live preview. */
    Ask,

    /** Asked and refused: recovery card with Try again and Open settings. */
    Denied,

    /** Only approximate location: recovery card asking for Precise. */
    Approximate,

    /** Permission fine, but location is switched off in system settings. */
    Off,
    ;

    companion object {
        fun of(access: LocationAccess, asked: Boolean, enabled: Boolean): LocationGate = when (access) {
            LocationAccess.Precise -> if (enabled) Ready else Off
            LocationAccess.Approximate -> Approximate
            LocationAccess.None -> if (asked) Denied else Ask
        }
    }
}

/** Everything the screens render. */
data class SpeedUi(
    val speed: SpeedState = SpeedState.initial(),
    val app: AppSettings = AppSettings(),
    val location: LocationGate = LocationGate.Ready,
    /** False until saved settings are loaded. */
    val ready: Boolean = true,
    /** A trip waiting for its summary screen. */
    val finished: FinishedTrip? = null,
    /** Saved trips, newest first; null until loaded. */
    val trips: List<StoredTrip>? = null,
    /** Float is on screen. */
    val floatShowing: Boolean = false,
)

/** Everything a screen may ask the app to do (activity-bound actions are passed separately). */
interface SpeedUiActions {
    fun cycleUnit()
    fun setUnit(unit: SpeedUnit)
    fun setGaugeStyle(style: GaugeStyle)

    /** Alert limit in whole units of the current unit; null turns the alert off. */
    fun setLimitInUnit(value: Int?)

    /** ± buttons; from off it starts at the unit's default limit. */
    fun stepLimit(steps: Int)
    fun setAlertVibrate(on: Boolean)
    fun setAlertChime(on: Boolean)
    fun setAutoTrip(on: Boolean)
    fun setAutoPause(on: Boolean)
    fun resetMax()
    fun setSpeedOnly(on: Boolean)

    /** Trip button: starts a trip, or ends the running one and opens its summary. */
    fun toggleTrip()

    /** Any app setting (settings screen, Float style panel, one-time flags). */
    fun updateSettings(transform: (AppSettings) -> AppSettings)
    fun saveFinishedTrip()
    fun discardFinishedTrip()
    fun dismissFinishedTrip()
    fun refreshTrips()
    fun deleteTrip(id: String)

    /** History "Delete all", after the in-UI confirm. */
    fun deleteAllTrips()
}

/**
 * The screens' state and actions over the app's one [session] and trip history [trips].
 * [floatShowing] is the Android Float host's state; platforms without Float pass a constant false.
 */
class SpeedViewModel(
    private val session: SpeedSession,
    private val trips: TripStore,
    floatShowing: StateFlow<Boolean>,
) : ViewModel(), SpeedUiActions {

    private val gate = combine(session.access, session.locationEnabled, session.app) { access, enabled, settings ->
        LocationGate.of(access, settings.locationAsked, enabled)
    }

    val ui: StateFlow<SpeedUi> = combine(
        combine(session.state, session.app, gate) { speed, settings, gate -> Triple(speed, settings, gate) },
        session.ready,
        session.finished,
        trips.trips,
        floatShowing,
    ) { (speed, settings, gate), ready, finished, saved, floatShowing ->
        SpeedUi(speed, settings, gate, ready, finished, saved, floatShowing)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        SpeedUi(
            speed = session.state.value,
            app = session.app.value,
            location = LocationGate.of(session.access.value, session.app.value.locationAsked, session.locationEnabled.value),
            ready = session.ready.value,
            floatShowing = floatShowing.value,
        ),
    )

    /** After the system permission dialog: remember that we asked and start GPS if granted. */
    fun onLocationPermissionResult() {
        session.updateApp { it.copy(locationAsked = true) }
        session.refreshLocation()
    }

    fun onNotificationsAsked() = session.updateApp { it.copy(notificationsAsked = true) }

    override fun cycleUnit() = session.update(SpeedActions::cycleUnit)
    override fun setUnit(unit: SpeedUnit) = session.update { SpeedActions.setUnit(it, unit) }
    override fun setGaugeStyle(style: GaugeStyle) = session.updateApp { it.copy(gaugeStyle = style) }
    override fun setLimitInUnit(value: Int?) = session.update { SpeedActions.setLimitInUnit(it, value) }
    override fun stepLimit(steps: Int) = session.update { SpeedActions.stepLimit(it, steps) }
    override fun setAlertVibrate(on: Boolean) = session.update { SpeedActions.setAlertVibrate(it, on) }
    override fun setAlertChime(on: Boolean) = session.update { SpeedActions.setAlertChime(it, on) }
    override fun setAutoTrip(on: Boolean) = session.update { SpeedActions.setAutoTrip(it, on) }
    override fun setAutoPause(on: Boolean) = session.update { SpeedActions.setAutoPause(it, on) }
    override fun resetMax() = session.update(SpeedActions::resetMax)
    override fun setSpeedOnly(on: Boolean) = session.updateApp { it.copy(speedOnly = on) }

    override fun toggleTrip() {
        if (session.state.value.trip.status == TripStatus.Idle) session.startTrip() else session.endTrip()
    }

    override fun updateSettings(transform: (AppSettings) -> AppSettings) = session.updateApp(transform)

    override fun saveFinishedTrip() {
        viewModelScope.launch { session.saveFinished() }
    }

    override fun discardFinishedTrip() {
        viewModelScope.launch { session.discardFinished() }
    }

    override fun dismissFinishedTrip() = session.dismissFinished()

    override fun refreshTrips() {
        viewModelScope.launch { runCatching { trips.refresh() } }
    }

    override fun deleteTrip(id: String) {
        viewModelScope.launch { runCatching { trips.delete(id) } }
    }

    override fun deleteAllTrips() {
        viewModelScope.launch { runCatching { trips.deleteAll() } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
