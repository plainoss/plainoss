package app.plainoss.suntracker.state

import app.plainoss.foundation.mvi.BaseStore
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.map.SearchModel
import app.plainoss.suntracker.ui.map.SearchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

enum class LocatingStatus { Idle, Locating, PermissionMissing, Disabled, Unavailable }

data class SunUiState(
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
    val isFallbackPlace: Boolean get() = sun.place == SunController.FALLBACK_PLACE
}

sealed interface SunUiAction {
    data class ScrubTo(val epochMillis: Long) : SunUiAction
    data object BackToNow : SunUiAction
    data class SelectDate(val date: LocalDate) : SunUiAction
    data class SelectPlace(val place: Place, val source: PlaceSource) : SunUiAction
    data object UseDeviceLocation : SunUiAction
    data object RequestLocation : SunUiAction
    data object DismissLocatingStatus : SunUiAction
    data class SetPoleHeight(val meters: Double) : SunUiAction
    data class SetUnit(val unit: LengthUnit) : SunUiAction
    data class ToggleFavorite(val place: Place) : SunUiAction
    data class RemoveRecent(val place: Place) : SunUiAction
    data class SetMapStyle(val style: MapStyle) : SunUiAction
    data object Resume : SunUiAction
}

sealed interface SunUiEffect {
    data object RequestLocationPermission : SunUiEffect
}

/**
 * Shared MVI store for Sun Tracker: owns place, time, settings, clock ticks, and persistence.
 * Platform storage and location services are injected via [store] and [lookup].
 */
class SunController(
    private val store: PlaceStore,
    private val lookup: PlaceLookup,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    startTicker: Boolean = true,
) : BaseStore<SunUiState, SunUiAction, SunUiEffect>(
    initialState = SunUiState(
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
    scope = scope,
) {
    private var locateJob: Job? = null
    private var poleJob: Job? = null

    init {
        scope.launch {
            val saved = store.load()
            updateState { ui ->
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
            if (saved.lastPlace == null && lookup.hasLocationPermission()) {
                useDeviceLocation()
            }
        }
        scope.launch {
            store.settings.collect { saved ->
                updateState { it.copy(recents = saved.recents, favorites = saved.favorites) }
            }
        }
        if (startTicker) {
            scope.launch {
                while (isActive) {
                    delay(TICK_MILLIS - clock() % TICK_MILLIS)
                    updateState { it.copy(sun = SunActions.tick(it.sun, clock())) }
                }
            }
        }
    }

    override fun handle(action: SunUiAction) {
        when (action) {
            is SunUiAction.ScrubTo -> updateState { it.copy(sun = SunActions.scrubTo(it.sun, action.epochMillis)) }
            SunUiAction.BackToNow -> updateState { it.copy(sun = SunActions.backToNow(it.sun, clock())) }
            is SunUiAction.SelectDate -> updateState { it.copy(sun = SunActions.selectDate(it.sun, action.date)) }
            is SunUiAction.SelectPlace -> selectPlace(action.place, action.source)
            SunUiAction.UseDeviceLocation -> useDeviceLocation()
            SunUiAction.RequestLocation -> {
                if (lookup.hasLocationPermission()) {
                    useDeviceLocation()
                } else {
                    sendEffect(SunUiEffect.RequestLocationPermission)
                }
            }
            SunUiAction.DismissLocatingStatus -> updateState { it.copy(locating = LocatingStatus.Idle) }
            is SunUiAction.SetPoleHeight -> {
                updateState { it.copy(sun = SunActions.setPoleHeight(it.sun, action.meters)) }
                persistPole()
            }
            is SunUiAction.SetUnit -> {
                updateState { it.copy(sun = SunActions.setUnit(it.sun, action.unit)) }
                persistPole()
            }
            is SunUiAction.ToggleFavorite -> {
                scope.launch { store.toggleFavorite(action.place) }
            }
            is SunUiAction.RemoveRecent -> {
                scope.launch { store.removeRecent(action.place) }
            }
            is SunUiAction.SetMapStyle -> {
                updateState { it.copy(mapStyle = action.style) }
                scope.launch { store.saveMapStyle(action.style) }
            }
            SunUiAction.Resume -> updateState {
                it.copy(
                    sun = SunActions.tick(it.sun, clock()),
                    canSearchAddresses = lookup.canSearchAddresses,
                )
            }
        }
    }

    fun hasLocationPermission(): Boolean = lookup.hasLocationPermission()

    suspend fun search(query: String): List<Place> = lookup.search(query)

    /** Searches for [query] and propagates lookup/geocoder errors into [SearchState.Failed]. */
    suspend fun performSearch(query: String): SearchState {
        val text = SearchModel.searchable(query) ?: return SearchState.Idle
        return try {
            val places = lookup.search(text)
            if (places.isEmpty()) {
                SearchState.NoResults(text, SearchModel.noResultsKind(text, lookup.canSearchAddresses))
            } else {
                SearchState.Results(places)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SearchState.Failed(text)
        }
    }

    suspend fun placeAt(point: GeoPoint): Place = lookup.placeAt(point)

    private fun selectPlace(place: Place, source: PlaceSource) {
        if (source != PlaceSource.Device) {
            locateJob?.cancel()
            locateJob = null
        }
        updateState {
            it.copy(
                sun = SunActions.selectPlace(it.sun, place, source, clock()),
                locating = if (source == PlaceSource.Device) it.locating else LocatingStatus.Idle,
            )
        }
        scope.launch { store.rememberPlace(place) }
    }

    private fun useDeviceLocation() {
        locateJob?.cancel()
        locateJob = scope.launch {
            updateState { it.copy(locating = LocatingStatus.Locating) }
            val status = when (val result = lookup.currentPlace()) {
                is LocationResult.Found -> {
                    selectPlace(result.place, PlaceSource.Device)
                    LocatingStatus.Idle
                }
                LocationResult.PermissionMissing -> LocatingStatus.PermissionMissing
                LocationResult.Disabled -> LocatingStatus.Disabled
                LocationResult.Unavailable -> LocatingStatus.Unavailable
            }
            updateState { it.copy(locating = status) }
        }
    }

    private fun persistPole() {
        poleJob?.cancel()
        poleJob = scope.launch {
            delay(400)
            val sun = currentState.sun
            store.savePole(sun.poleHeightMeters, sun.unit)
        }
    }

    companion object {
        private const val TICK_MILLIS = 15_000L

        /** Shown until the user grants location or picks a place. */
        val FALLBACK_PLACE = Place("Greenwich", "Royal Observatory, London", GeoPoint(51.4769, -0.0005), "Europe/London")
    }
}
