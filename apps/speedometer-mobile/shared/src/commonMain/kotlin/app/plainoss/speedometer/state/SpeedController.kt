package app.plainoss.speedometer.state

import app.plainoss.foundation.mvi.BaseStore
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.session.SpeedSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
data class SpeedUiState(
    val speed: SpeedState = SpeedState.initial(),
    val app: AppSettings = AppSettings(),
    val location: LocationGate = LocationGate.Ready,
    /** False until saved settings are loaded. */
    val ready: Boolean = true,
    /** A trip waiting for its summary screen. */
    val finished: FinishedTrip? = null,
    /** Saved trips, newest first; null until loaded. */
    val trips: List<StoredTrip>? = null,
    /** Float is on screen (Android only). */
    val floatShowing: Boolean = false,
)

/** Unidirectional actions dispatched by Android Compose and iOS SwiftUI. */
sealed interface SpeedUiAction {
    data object CycleUnit : SpeedUiAction
    data class SetUnit(val unit: SpeedUnit) : SpeedUiAction
    data class SetGaugeStyle(val style: GaugeStyle) : SpeedUiAction

    /** Alert limit in whole units of the current unit; null turns the alert off. */
    data class SetLimitInUnit(val value: Int?) : SpeedUiAction

    /** +/- steps; from off it starts at the unit's default limit. */
    data class StepLimit(val steps: Int) : SpeedUiAction
    data class SetAlertVibrate(val on: Boolean) : SpeedUiAction
    data class SetAlertChime(val on: Boolean) : SpeedUiAction
    data class SetAutoTrip(val on: Boolean) : SpeedUiAction
    data class SetAutoPause(val on: Boolean) : SpeedUiAction
    data object ResetMax : SpeedUiAction
    data class RestoreMax(val maxMps: Double, val maxAtOffsetMs: Long?) : SpeedUiAction
    data class SetSpeedOnly(val on: Boolean) : SpeedUiAction
    data class SetTrueBlack(val on: Boolean) : SpeedUiAction
    data class SetKeepScreenOn(val on: Boolean) : SpeedUiAction
    data class SetHudBoost(val on: Boolean) : SpeedUiAction
    data class SetSaveHistory(val on: Boolean) : SpeedUiAction
    data object MarkHudHintSeen : SpeedUiAction

    data object StartTrip : SpeedUiAction
    data object PauseTrip : SpeedUiAction
    data object ResumeTrip : SpeedUiAction
    data object EndTrip : SpeedUiAction
    data object ToggleTrip : SpeedUiAction

    data object SaveFinishedTrip : SpeedUiAction
    data object DiscardFinishedTrip : SpeedUiAction
    data object DismissFinishedTrip : SpeedUiAction
    data object RefreshTrips : SpeedUiAction
    data class DeleteTrip(val id: String) : SpeedUiAction
    data object DeleteAllTrips : SpeedUiAction

    data object OnLocationPermissionResult : SpeedUiAction
    data object OnNotificationsAsked : SpeedUiAction
    data object RefreshLocation : SpeedUiAction
}

/** One-off UI effects emitted by [SpeedController]. */
sealed interface SpeedUiEffect {
    data object TripStarted : SpeedUiEffect
}

/**
 * Shared MVI store uniting [SpeedSession] and [TripStore] for Android Compose and iOS SwiftUI (+ SKIE).
 */
class SpeedController(
    val session: SpeedSession,
    val trips: TripStore,
    floatShowing: StateFlow<Boolean> = MutableStateFlow(false),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BaseStore<SpeedUiState, SpeedUiAction, SpeedUiEffect>(
    initialState = SpeedUiState(
        speed = session.state.value,
        app = session.app.value,
        location = LocationGate.of(session.access.value, session.app.value.locationAsked, session.locationEnabled.value),
        ready = session.ready.value,
        finished = session.finished.value,
        trips = trips.trips.value,
        floatShowing = floatShowing.value,
    ),
    scope = scope,
) {
    init {
        scope.launch {
            combine(
                combine(session.state, session.app, session.access, session.locationEnabled) { speed, app, access, enabled ->
                    Triple(speed, app, LocationGate.of(access, app.locationAsked, enabled))
                },
                session.ready,
                session.finished,
                trips.trips,
                floatShowing,
            ) { (speed, app, gate), ready, finished, saved, showing ->
                SpeedUiState(
                    speed = speed,
                    app = app,
                    location = gate,
                    ready = ready,
                    finished = finished,
                    trips = saved,
                    floatShowing = showing,
                )
            }.collect { next ->
                updateState { next }
            }
        }
    }

    override fun handle(action: SpeedUiAction) {
        when (action) {
            SpeedUiAction.CycleUnit -> session.update(SpeedActions::cycleUnit)
            is SpeedUiAction.SetUnit -> session.update { SpeedActions.setUnit(it, action.unit) }
            is SpeedUiAction.SetGaugeStyle -> session.updateApp { it.copy(gaugeStyle = action.style) }
            is SpeedUiAction.SetLimitInUnit -> session.update { SpeedActions.setLimitInUnit(it, action.value) }
            is SpeedUiAction.StepLimit -> session.update { SpeedActions.stepLimit(it, action.steps) }
            is SpeedUiAction.SetAlertVibrate -> session.update { SpeedActions.setAlertVibrate(it, action.on) }
            is SpeedUiAction.SetAlertChime -> session.update { SpeedActions.setAlertChime(it, action.on) }
            is SpeedUiAction.SetAutoTrip -> session.update { SpeedActions.setAutoTrip(it, action.on) }
            is SpeedUiAction.SetAutoPause -> session.update { SpeedActions.setAutoPause(it, action.on) }
            SpeedUiAction.ResetMax -> session.update(SpeedActions::resetMax)
            is SpeedUiAction.RestoreMax -> session.update { SpeedActions.restoreMax(it, action.maxMps, action.maxAtOffsetMs) }
            is SpeedUiAction.SetSpeedOnly -> session.updateApp { it.copy(speedOnly = action.on) }
            is SpeedUiAction.SetTrueBlack -> session.updateApp { it.copy(trueBlack = action.on) }
            is SpeedUiAction.SetKeepScreenOn -> session.updateApp { it.copy(keepScreenOn = action.on) }
            is SpeedUiAction.SetHudBoost -> session.updateApp { it.copy(hudBoost = action.on) }
            is SpeedUiAction.SetSaveHistory -> session.updateApp { it.copy(saveHistory = action.on) }
            SpeedUiAction.MarkHudHintSeen -> session.updateApp { it.copy(hudHintSeen = true) }
            SpeedUiAction.StartTrip -> {
                if (session.state.value.trip.status == TripStatus.Idle) {
                    session.startTrip()
                    sendEffect(SpeedUiEffect.TripStarted)
                }
            }
            SpeedUiAction.PauseTrip -> session.pauseTrip()
            SpeedUiAction.ResumeTrip -> session.resumeTrip()
            SpeedUiAction.EndTrip -> session.endTrip()
            SpeedUiAction.ToggleTrip -> when (session.state.value.trip.status) {
                TripStatus.Idle -> {
                    session.startTrip()
                    sendEffect(SpeedUiEffect.TripStarted)
                }
                TripStatus.Recording -> session.endTrip()
                TripStatus.Paused -> session.resumeTrip()
            }
            SpeedUiAction.SaveFinishedTrip -> {
                scope.launch { session.saveFinished() }
            }
            SpeedUiAction.DiscardFinishedTrip -> {
                scope.launch { session.discardFinished() }
            }
            SpeedUiAction.DismissFinishedTrip -> session.dismissFinished()
            SpeedUiAction.RefreshTrips -> {
                scope.launch { runCatching { trips.refresh() } }
            }
            is SpeedUiAction.DeleteTrip -> {
                scope.launch { runCatching { trips.delete(action.id) } }
            }
            SpeedUiAction.DeleteAllTrips -> {
                scope.launch { runCatching { trips.deleteAll() } }
            }
            SpeedUiAction.OnLocationPermissionResult -> {
                session.updateApp { it.copy(locationAsked = true) }
                session.refreshLocation()
            }
            SpeedUiAction.OnNotificationsAsked -> session.updateApp { it.copy(notificationsAsked = true) }
            SpeedUiAction.RefreshLocation -> session.refreshLocation()
        }
    }

    /** Updates Android-only [AppSettings] fields (e.g. Float geometry/flags). */
    fun updateApp(transform: (AppSettings) -> AppSettings) {
        session.updateApp(transform)
    }
}
