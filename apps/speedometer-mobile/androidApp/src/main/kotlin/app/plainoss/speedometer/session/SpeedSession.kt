package app.plainoss.speedometer.session

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationFeed
import app.plainoss.speedometer.service.AlertSink
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.trip.TripSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A finished trip waiting for the summary screen. [savedId] is set when it was already
 * saved without the user (ended from the notification or after a long stop).
 */
data class FinishedTrip(val summary: TripSummary, val savedId: String? = null)

/**
 * The one live speed session for every surface (screen, Float, notification, HUD, PiP).
 * Owned by [app.plainoss.speedometer.SpeedometerApp]; all calls on the main thread.
 *
 * GPS runs only while someone [hold]s the session: a started activity or the foreground
 * service. Engine state changes go through the pure [SpeedActions] reducers via [update].
 */
class SpeedSession(
    private val scope: CoroutineScope,
    private val settingsStore: SettingsStore,
    private val tripStore: TripStore,
    private val feed: LocationFeed,
    private val alerts: AlertSink,
    private val elapsedClock: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(SpeedState.initial())
    private val _app = MutableStateFlow(AppSettings())
    private val _ready = MutableStateFlow(false)
    private val _finished = MutableStateFlow<FinishedTrip?>(null)
    private val _access = MutableStateFlow(feed.access())
    private val _locationEnabled = MutableStateFlow(feed.isLocationEnabled())
    private val _live = MutableStateFlow(false)

    /** Live engine snapshot. */
    val state: StateFlow<SpeedState> = _state.asStateFlow()

    /** App settings (gauge style, Float look, one-time flags, ...). */
    val app: StateFlow<AppSettings> = _app.asStateFlow()

    /** False until saved settings are loaded, so the first frame does not flash defaults. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** A trip waiting for its summary screen. */
    val finished: StateFlow<FinishedTrip?> = _finished.asStateFlow()

    val access: StateFlow<LocationAccess> = _access.asStateFlow()
    val locationEnabled: StateFlow<Boolean> = _locationEnabled.asStateFlow()

    /** True while anything holds the session (GPS and the clock are running). */
    val live: StateFlow<Boolean> = _live.asStateFlow()

    private val holders = LinkedHashSet<Any>()
    private var tickJob: Job? = null
    private var fixJob: Job? = null
    private var savedOdometerM = 0.0

    init {
        scope.launch { playAlerts() }
        scope.launch { load() }
    }

    /** Elapsed-realtime now, the engine's clock. */
    fun now(): Long = elapsedClock()

    /** Applies a pure reducer, e.g. `update { SpeedActions.cycleUnit(it) }`. Settings persist on their own. */
    fun update(reducer: (SpeedState) -> SpeedState) = _state.update(reducer)

    /** Changes app settings and persists them. */
    fun updateApp(transform: (AppSettings) -> AppSettings) {
        val before = _app.value
        val next = _app.updateAndGet(transform)
        if (next != before) scope.launch { runCatching { settingsStore.saveApp(next) } }
    }

    /** Starts GPS and the clock for [owner] (an activity while started, the service, ...). */
    fun hold(owner: Any) {
        if (holders.add(owner)) reconcile()
    }

    fun release(owner: Any) {
        if (!holders.remove(owner)) return
        reconcile()
        if (holders.isEmpty()) persistOdometer()
    }

    /** Re-reads permission and the location switch, e.g. on resume or after a permission result. */
    fun refreshLocation() {
        val access = feed.access()
        _locationEnabled.value = feed.isLocationEnabled()
        if (access != _access.value) {
            _access.value = access
            fixJob?.cancel()
            fixJob = null
        }
        reconcile()
    }

    fun startTrip() = update { SpeedActions.startTrip(it, now()) }

    fun pauseTrip() = update { SpeedActions.pauseTrip(it, now()) }

    fun resumeTrip() = update { SpeedActions.resumeTrip(it, now()) }

    /** The Trip button's stop: ends the trip and leaves it in [finished] for the summary screen. */
    fun endTrip(): FinishedTrip? {
        var summary: TripSummary? = null
        val now = now()
        val epoch = wallClock()
        _state.update { s -> SpeedActions.endTrip(s, now, epoch).also { summary = it.summary }.state }
        return summary?.let { FinishedTrip(it) }?.also { _finished.value = it }
    }

    /**
     * Ends the trip with nobody looking (notification Stop, a long stop in the background).
     * Saves it right away when history is on; a trivial trip is dropped.
     */
    suspend fun endTripUnattended(): FinishedTrip? {
        val finished = endTrip() ?: return null
        if (finished.summary.isTrivial) {
            _finished.value = null
            return null
        }
        if (!_app.value.saveHistory) return finished
        val id = runCatching { tripStore.save(finished.summary) }.getOrNull()
        return finished.copy(savedId = id).also { _finished.value = it }
    }

    /** Summary screen Save: stores the trip (unless already saved) and clears [finished]. */
    suspend fun saveFinished(): String? {
        val finished = _finished.value ?: return null
        _finished.value = null
        return finished.savedId ?: runCatching { tripStore.save(finished.summary) }.getOrNull()
    }

    /** Summary screen Discard (after the in-UI confirm): drops the trip, deleting it if it was saved. */
    suspend fun discardFinished() {
        val finished = _finished.value ?: return
        _finished.value = null
        finished.savedId?.let { runCatching { tripStore.delete(it) } }
    }

    /** Leaves an already saved trip's summary without changing anything. */
    fun dismissFinished() {
        _finished.value = null
    }

    private suspend fun load() {
        val saved = runCatching { settingsStore.load() }.getOrNull()
        if (saved != null) {
            _state.update { s ->
                SpeedActions.restoreOdometer(SpeedActions.applySettings(s, saved.speed), saved.odometerM + s.odometerM)
            }
            _app.value = saved.app
            savedOdometerM = saved.odometerM
        }
        _ready.value = true
        persistSpeedSettings()
    }

    @OptIn(FlowPreview::class)
    private suspend fun persistSpeedSettings() {
        _state.map { it.settings }
            .distinctUntilChanged()
            .drop(1)
            .debounce(SETTINGS_DEBOUNCE_MS)
            .collect { runCatching { settingsStore.saveSpeed(it) } }
    }

    /** Fires vibration and chime when the engine's monotonic counters grow (survives conflation). */
    private suspend fun playAlerts() {
        var last = _state.value.alert
        _state.map { it.alert }.distinctUntilChanged().collect { alert ->
            if (alert.vibrations > last.vibrations) alerts.vibrate()
            if (alert.chimes > last.chimes) alerts.chime()
            last = alert
        }
    }

    private fun reconcile() {
        val active = holders.isNotEmpty()
        _live.value = active
        if (active && tickJob == null) tickJob = scope.launch { tickLoop() }
        if (!active) {
            tickJob?.cancel()
            tickJob = null
        }
        val listen = active && _access.value == LocationAccess.Precise
        if (listen && fixJob?.isActive != true) {
            fixJob = scope.launch {
                launch { feed.fixes().collect { sample -> _state.update { SpeedActions.onSample(it, sample) } } }
                launch { feed.satellites().collect { sats -> _state.update { SpeedActions.onSatellites(it, sats.used, sats.visible) } } }
            }
        }
        if (!listen) {
            fixJob?.cancel()
            fixJob = null
        }
    }

    private suspend fun tickLoop() {
        var ticks = 0L
        while (currentCoroutineContext().isActive) {
            val now = now()
            _state.update { SpeedActions.onTick(it, now) }
            if (ticks % LOCATION_CHECK_TICKS == 0L) _locationEnabled.value = feed.isLocationEnabled()
            if (++ticks % ODOMETER_SAVE_TICKS == 0L) persistOdometer()
            delay(TICK_MS)
        }
    }

    private fun persistOdometer() {
        val meters = _state.value.odometerM
        if (!_ready.value || meters - savedOdometerM < ODOMETER_MIN_CHANGE_M) return
        savedOdometerM = meters
        scope.launch { runCatching { settingsStore.saveOdometer(meters) } }
    }

    companion object {
        const val TICK_MS = 1_000L
        private const val SETTINGS_DEBOUNCE_MS = 400L
        private const val LOCATION_CHECK_TICKS = 3L
        private const val ODOMETER_SAVE_TICKS = 30L
        private const val ODOMETER_MIN_CHANGE_M = 1.0
    }
}

/** Holds [session] while this owner is started (activities: visible or in picture-in-picture). */
fun LifecycleOwner.holdWhileStarted(session: SpeedSession) {
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = session.hold(owner)
        override fun onStop(owner: LifecycleOwner) = session.release(owner)
    })
}
