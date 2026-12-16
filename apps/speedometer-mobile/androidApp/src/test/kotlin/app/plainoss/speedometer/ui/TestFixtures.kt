package app.plainoss.speedometer.ui

import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.SpeedSettings
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.trip.OverLimitSegment
import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripSummary

/** Deterministic engine states built from synthetic GNSS fixes; no GPS, clock or storage involved. */
object Fixtures {
    const val START_MS = 1_000_000L

    /** No fix yet, 3 of 11 satellites. */
    fun searching(unit: SpeedUnit = SpeedUnit.KMH): SpeedState =
        SpeedActions.onSatellites(SpeedState.initial(SpeedSettings(unit = unit)), 3, 11)

    /**
     * Steady driving at [kmh] for [seconds] with a good fix (±4 m, 9 of 14 satellites),
     * optionally with a speed alert at [limitKmh].
     */
    fun driving(kmh: Double = 72.0, limitKmh: Int? = null, seconds: Int = 12, unit: SpeedUnit = SpeedUnit.KMH): SpeedState {
        var state = SpeedState.initial(SpeedSettings(unit = unit, limitMps = limitKmh?.let { it / 3.6 }))
        state = SpeedActions.onSatellites(state, 9, 14)
        val mps = kmh / 3.6
        var lat = 48.1374
        var lon = 11.5755
        for (i in 0..seconds) {
            state = SpeedActions.onSample(
                state,
                LocationSample(
                    elapsedMs = START_MS + i * 1000L,
                    lat = lat,
                    lon = lon,
                    hAccM = 4.0,
                    speedMps = mps,
                    speedAccMps = 0.3,
                    bearingDeg = 90.0,
                    bearingAccDeg = 5.0,
                    altMslM = 520.0,
                    vAccM = 3.0,
                ),
            )
            val next = Geo.destination(lat, lon, 90.0, mps)
            lat = next.lat
            lon = next.lon
        }
        return state
    }

    /** [state] after [ms] without a fix. */
    fun aged(state: SpeedState, ms: Long): SpeedState = SpeedActions.onTick(state, state.nowMs + ms)

    fun ui(speed: SpeedState, app: AppSettings = AppSettings()) = SpeedUi(speed = speed, app = app)

    fun tripSummary(startEpochMs: Long = 1_733_050_000_000L) = TripSummary(
        startEpochMs = startEpochMs,
        endEpochMs = startEpochMs + 720_000,
        durationMs = 720_000,
        movingMs = 660_000,
        distanceM = 9_800.0,
        maxMps = 112 / 3.6,
        maxAtOffsetMs = 400_000,
        altMinM = 412.0,
        altMaxM = 530.0,
        limitMps = 100 / 3.6,
        series = (0..72).map { i ->
            val kmh = if (i in 36..42) 108.0 else 40.0 + i % 30
            SeriesPoint(i * 10_000L, (kmh - 4) / 3.6, (kmh + 4) / 3.6, kmh / 3.6)
        },
        overLimit = listOf(OverLimitSegment(360_000, 420_000)),
    )
}

/** Records calls and applies them to an in-memory state, like the real view model. */
class FakeActions(initial: SpeedUi) : SpeedUiActions {
    var ui: SpeedUi = initial
        private set
    var onChange: (SpeedUi) -> Unit = {}
    val calls = mutableListOf<String>()

    private fun speed(name: String, reducer: (SpeedState) -> SpeedState) {
        calls += name
        ui = ui.copy(speed = reducer(ui.speed))
        onChange(ui)
    }

    private fun app(name: String, transform: (AppSettings) -> AppSettings) {
        calls += name
        ui = ui.copy(app = transform(ui.app))
        onChange(ui)
    }

    override fun cycleUnit() = speed("cycleUnit", SpeedActions::cycleUnit)
    override fun setUnit(unit: SpeedUnit) = speed("setUnit:$unit") { SpeedActions.setUnit(it, unit) }
    override fun setGaugeStyle(style: GaugeStyle) = app("setGaugeStyle:$style") { it.copy(gaugeStyle = style) }
    override fun setLimitInUnit(value: Int?) = speed("setLimit:$value") { SpeedActions.setLimitInUnit(it, value) }
    override fun stepLimit(steps: Int) = speed("stepLimit:$steps") { SpeedActions.stepLimit(it, steps) }
    override fun setAlertVibrate(on: Boolean) = speed("vibrate:$on") { SpeedActions.setAlertVibrate(it, on) }
    override fun setAlertChime(on: Boolean) = speed("chime:$on") { SpeedActions.setAlertChime(it, on) }
    override fun setAutoTrip(on: Boolean) = speed("autoTrip:$on") { SpeedActions.setAutoTrip(it, on) }
    override fun setAutoPause(on: Boolean) = speed("autoPause:$on") { SpeedActions.setAutoPause(it, on) }
    override fun resetMax() = speed("resetMax", SpeedActions::resetMax)
    override fun restoreMax(maxMps: Double, maxAtOffsetMs: Long?) =
        speed("restoreMax:$maxMps") { SpeedActions.restoreMax(it, maxMps, maxAtOffsetMs) }
    override fun setSpeedOnly(on: Boolean) = app("speedOnly:$on") { it.copy(speedOnly = on) }
    override fun startTrip() = speed("startTrip") { SpeedActions.startTrip(it, it.nowMs) }
    override fun resumeTrip() = speed("resumeTrip") { SpeedActions.resumeTrip(it, it.nowMs) }
    override fun endTrip() = speed("endTrip") { SpeedActions.endTrip(it, it.nowMs, 0L).state }
    override fun toggleTrip() = speed("toggleTrip") { SpeedActions.startTrip(it, it.nowMs) }
    override fun updateSettings(transform: (AppSettings) -> AppSettings) = app("updateSettings", transform)
    override fun saveFinishedTrip() { calls += "saveFinishedTrip" }
    override fun discardFinishedTrip() { calls += "discardFinishedTrip" }
    override fun dismissFinishedTrip() { calls += "dismissFinishedTrip" }
    override fun refreshTrips() { calls += "refreshTrips" }
    override fun deleteTrip(id: String) { calls += "deleteTrip:$id" }
    override fun deleteAllTrips() { calls += "deleteAllTrips" }
}
