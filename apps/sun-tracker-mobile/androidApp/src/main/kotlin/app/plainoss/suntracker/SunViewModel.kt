package app.plainoss.suntracker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunActions
import app.plainoss.suntracker.state.SunState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

enum class LocatingStatus { Idle, Locating, PermissionMissing, Disabled, Unavailable }

data class AppUiState(
    val sun: SunState,
    val recents: List<Place> = emptyList(),
    val favorites: List<Place> = emptyList(),
    val locating: LocatingStatus = LocatingStatus.Idle,
    val canSearchAddresses: Boolean = true,
    val mapStyle: MapStyle = MapStyle.Default,
    /** False until saved settings are loaded, so the first frame does not flash the fallback place. */
    val ready: Boolean = false,
) {
    val isFavorite: Boolean get() = favorites.any { it.key == sun.place.key }

    /** True while no place was chosen yet and the app shows its fallback location. */
    val isFallbackPlace: Boolean get() = sun.place == SunViewModel.FALLBACK_PLACE
}

/** Everything a screen may ask the app to do. */
interface SunUiActions {
    fun scrubTo(epochMillis: Long)
    fun backToNow()
    fun selectDate(date: LocalDate)
    fun selectPlace(place: Place, source: PlaceSource)
    fun useDeviceLocation()
    fun setPoleHeight(meters: Double)
    fun setUnit(unit: LengthUnit)
    fun toggleFavorite(place: Place)
    fun removeRecent(place: Place)
    fun setMapStyle(style: MapStyle)
    suspend fun search(query: String): List<Place>
    suspend fun placeAt(point: GeoPoint): Place
}

/**
 * App state shared by all tabs: the place, time and settings, the clock tick and persistence.
 * The platform supplies storage and location through [store] and [lookup].
 */
class SunViewModel(
    private val store: PlaceStore,
    private val lookup: PlaceLookup,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : ViewModel(), SunUiActions {

    private val _state = MutableStateFlow(
        AppUiState(
            sun = SunState(
                place = FALLBACK_PLACE,
                placeSource = PlaceSource.Saved,
                epochMillis = clock(),
                followNow = true,
                poleHeightMeters = SunState.DEFAULT_POLE_HEIGHT_M,
                unit = LengthUnit.Meters,
            ),
            canSearchAddresses = lookup.canSearchAddresses,
        ),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var locateJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = store.load()
            _state.update { ui ->
                ui.copy(
                    sun = ui.sun.copy(
                        place = saved.lastPlace ?: ui.sun.place,
                        poleHeightMeters = saved.poleHeightMeters ?: ui.sun.poleHeightMeters,
                        unit = saved.unit ?: ui.sun.unit,
                        epochMillis = clock(),
                    ),
                    recents = saved.recents,
                    favorites = saved.favorites,
                    mapStyle = saved.mapStyle ?: ui.mapStyle,
                    ready = true,
                )
            }
            if (saved.lastPlace == null && lookup.hasLocationPermission()) useDeviceLocation()
        }
        viewModelScope.launch {
            store.settings.collect { saved -> _state.update { it.copy(recents = saved.recents, favorites = saved.favorites) } }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(TICK_MILLIS - clock() % TICK_MILLIS)
                _state.update { it.copy(sun = SunActions.tick(it.sun, clock())) }
            }
        }
    }

    /** Called when the app returns to the foreground so a "now" view is not stale. */
    fun onResume() {
        _state.update { it.copy(sun = SunActions.tick(it.sun, clock()), canSearchAddresses = lookup.canSearchAddresses) }
    }

    override fun scrubTo(epochMillis: Long) = _state.update { it.copy(sun = SunActions.scrubTo(it.sun, epochMillis)) }

    override fun backToNow() = _state.update { it.copy(sun = SunActions.backToNow(it.sun, clock())) }

    override fun selectDate(date: LocalDate) = _state.update { it.copy(sun = SunActions.selectDate(it.sun, date)) }

    override fun selectPlace(place: Place, source: PlaceSource) {
        // A place the user picked wins over a location fix that is still on its way.
        if (source != PlaceSource.Device) {
            locateJob?.cancel()
            locateJob = null
        }
        _state.update {
            it.copy(
                sun = SunActions.selectPlace(it.sun, place, source, clock()),
                locating = if (source == PlaceSource.Device) it.locating else LocatingStatus.Idle,
            )
        }
        viewModelScope.launch { store.rememberPlace(place) }
    }

    override fun useDeviceLocation() {
        locateJob?.cancel()
        locateJob = viewModelScope.launch {
            _state.update { it.copy(locating = LocatingStatus.Locating) }
            val status = when (val result = lookup.currentPlace()) {
                is LocationResult.Found -> {
                    selectPlace(result.place, PlaceSource.Device)
                    LocatingStatus.Idle
                }
                LocationResult.PermissionMissing -> LocatingStatus.PermissionMissing
                LocationResult.Disabled -> LocatingStatus.Disabled
                LocationResult.Unavailable -> LocatingStatus.Unavailable
            }
            _state.update { it.copy(locating = status) }
        }
    }

    fun hasLocationPermission(): Boolean = lookup.hasLocationPermission()

    fun onLocationPermissionDenied() = _state.update { it.copy(locating = LocatingStatus.PermissionMissing) }

    fun dismissLocatingStatus() = _state.update { it.copy(locating = LocatingStatus.Idle) }

    override fun setPoleHeight(meters: Double) {
        _state.update { it.copy(sun = SunActions.setPoleHeight(it.sun, meters)) }
        persistPole()
    }

    override fun setUnit(unit: LengthUnit) {
        _state.update { it.copy(sun = SunActions.setUnit(it.sun, unit)) }
        persistPole()
    }

    private var poleJob: Job? = null
    private fun persistPole() {
        poleJob?.cancel()
        poleJob = viewModelScope.launch {
            delay(400)
            val sun = _state.value.sun
            store.savePole(sun.poleHeightMeters, sun.unit)
        }
    }

    override fun toggleFavorite(place: Place) {
        viewModelScope.launch { store.toggleFavorite(place) }
    }

    override fun removeRecent(place: Place) {
        viewModelScope.launch { store.removeRecent(place) }
    }

    override fun setMapStyle(style: MapStyle) {
        _state.update { it.copy(mapStyle = style) }
        viewModelScope.launch { store.saveMapStyle(style) }
    }

    override suspend fun search(query: String): List<Place> = lookup.search(query)

    override suspend fun placeAt(point: GeoPoint): Place = lookup.placeAt(point)

    companion object {
        private const val TICK_MILLIS = 15_000L

        /** Shown until the user grants location or picks a place. */
        val FALLBACK_PLACE = Place("Greenwich", "Royal Observatory, London", GeoPoint(51.4769, -0.0005), "Europe/London")
    }
}
