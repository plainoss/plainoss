package app.plainoss.speedometer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.session.SpeedSession
import app.plainoss.speedometer.state.SpeedController
import app.plainoss.speedometer.state.SpeedUiAction
import app.plainoss.speedometer.state.SpeedUiEffect
import app.plainoss.speedometer.state.SpeedUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

typealias SpeedUi = SpeedUiState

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
    fun restoreMax(maxMps: Double, maxAtOffsetMs: Long?) {}
    fun setSpeedOnly(on: Boolean)

    fun startTrip()
    fun resumeTrip()
    fun endTrip()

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
 * Android [ViewModel] wrapper hosting the shared [SpeedController] across configuration changes.
 */
class SpeedViewModel(
    session: SpeedSession,
    trips: TripStore,
    floatShowing: StateFlow<Boolean>,
) : ViewModel(), SpeedUiActions {
    val store = SpeedController(
        session = session,
        trips = trips,
        floatShowing = floatShowing,
        scope = viewModelScope,
    )

    val ui: StateFlow<SpeedUiState> = store.state
    val effects: Flow<SpeedUiEffect> = store.effects

    /** After the system permission dialog: remember that we asked and start GPS if granted. */
    fun onLocationPermissionResult() = store.dispatch(SpeedUiAction.OnLocationPermissionResult)

    fun onNotificationsAsked() = store.dispatch(SpeedUiAction.OnNotificationsAsked)

    override fun cycleUnit() = store.dispatch(SpeedUiAction.CycleUnit)
    override fun setUnit(unit: SpeedUnit) = store.dispatch(SpeedUiAction.SetUnit(unit))
    override fun setGaugeStyle(style: GaugeStyle) = store.dispatch(SpeedUiAction.SetGaugeStyle(style))
    override fun setLimitInUnit(value: Int?) = store.dispatch(SpeedUiAction.SetLimitInUnit(value))
    override fun stepLimit(steps: Int) = store.dispatch(SpeedUiAction.StepLimit(steps))
    override fun setAlertVibrate(on: Boolean) = store.dispatch(SpeedUiAction.SetAlertVibrate(on))
    override fun setAlertChime(on: Boolean) = store.dispatch(SpeedUiAction.SetAlertChime(on))
    override fun setAutoTrip(on: Boolean) = store.dispatch(SpeedUiAction.SetAutoTrip(on))
    override fun setAutoPause(on: Boolean) = store.dispatch(SpeedUiAction.SetAutoPause(on))
    override fun resetMax() = store.dispatch(SpeedUiAction.ResetMax)
    override fun restoreMax(maxMps: Double, maxAtOffsetMs: Long?) = store.dispatch(SpeedUiAction.RestoreMax(maxMps, maxAtOffsetMs))
    override fun setSpeedOnly(on: Boolean) = store.dispatch(SpeedUiAction.SetSpeedOnly(on))
    override fun startTrip() = store.dispatch(SpeedUiAction.StartTrip)
    override fun resumeTrip() = store.dispatch(SpeedUiAction.ResumeTrip)
    override fun endTrip() = store.dispatch(SpeedUiAction.EndTrip)
    override fun toggleTrip() = store.dispatch(SpeedUiAction.ToggleTrip)
    override fun updateSettings(transform: (AppSettings) -> AppSettings) = store.updateApp(transform)
    override fun saveFinishedTrip() = store.dispatch(SpeedUiAction.SaveFinishedTrip)
    override fun discardFinishedTrip() = store.dispatch(SpeedUiAction.DiscardFinishedTrip)
    override fun dismissFinishedTrip() = store.dispatch(SpeedUiAction.DismissFinishedTrip)
    override fun refreshTrips() = store.dispatch(SpeedUiAction.RefreshTrips)
    override fun deleteTrip(id: String) = store.dispatch(SpeedUiAction.DeleteTrip(id))
    override fun deleteAllTrips() = store.dispatch(SpeedUiAction.DeleteAllTrips)
}
