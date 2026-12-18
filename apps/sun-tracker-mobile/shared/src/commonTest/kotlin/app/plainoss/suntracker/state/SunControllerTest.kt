package app.plainoss.suntracker.state

import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.InMemoryPlaceStore
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.SavedSettings
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.map.NoResultsKind
import app.plainoss.suntracker.ui.map.SearchState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SunControllerTest {
    private val munich = Place("Munich", "Bavaria, Germany", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val sydney = Place("Sydney", "NSW, Australia", GeoPoint(-33.8568, 151.2153), "Australia/Sydney")

    private class FakeLookup(
        override val canSearchAddresses: Boolean = true,
        var permitted: Boolean = false,
        var locationResult: LocationResult = LocationResult.PermissionMissing,
        var searchResults: List<Place> = emptyList(),
        var searchError: Throwable? = null,
    ) : PlaceLookup {
        override fun hasLocationPermission(): Boolean = permitted
        override suspend fun currentPlace(): LocationResult = locationResult
        override suspend fun search(query: String): List<Place> {
            searchError?.let { throw it }
            return searchResults
        }
        override suspend fun placeAt(point: GeoPoint): Place = Place("Pinned", "", point, "UTC")
    }

    @Test
    fun loadsSavedSettingsAndUpdatesPreferences() = runTest {
        val store = InMemoryPlaceStore(
            SavedSettings(
                lastPlace = munich,
                favorites = listOf(sydney),
                poleHeightMeters = 3.5,
                unit = LengthUnit.Feet,
                mapStyle = MapStyle.Dark,
            ),
        )
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = SunController(store, FakeLookup(), scope = scope, clock = { 1_795_865_400_000L }, startTicker = false)
        advanceUntilIdle()

        assertTrue(controller.state.value.ready)
        assertEquals(munich, controller.state.value.sun.place)
        assertEquals(3.5, controller.state.value.sun.poleHeightMeters)
        assertEquals(LengthUnit.Feet, controller.state.value.sun.unit)
        assertEquals(MapStyle.Dark, controller.state.value.mapStyle)
        assertFalse(controller.state.value.isFallbackPlace)

        controller.dispatch(SunUiAction.SetMapStyle(MapStyle.Satellite))
        controller.dispatch(SunUiAction.ToggleFavorite(munich))
        advanceUntilIdle()

        assertEquals(MapStyle.Satellite, store.load().mapStyle)
        assertTrue(controller.state.value.isFavorite)
        controller.close()
    }

    @Test
    fun performSearchPropagatesErrorsIntoSearchStateFailed() = runTest {
        val lookup = FakeLookup(searchError = IllegalStateException("Geocoder offline"))
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = SunController(InMemoryPlaceStore(), lookup, scope = scope, clock = { 1_000L }, startTicker = false)
        advanceUntilIdle()

        val failed = controller.performSearch("Munich")
        assertEquals(SearchState.Failed("Munich"), failed)

        lookup.searchError = null
        lookup.searchResults = emptyList()
        val empty = controller.performSearch("Atlantis")
        assertEquals(SearchState.NoResults("Atlantis", NoResultsKind.Generic), empty)

        lookup.searchResults = listOf(munich)
        val ok = assertIs<SearchState.Results>(controller.performSearch("Munich"))
        assertEquals(listOf(munich), ok.places)
        controller.close()
    }

    @Test
    fun requestLocationEmitsPermissionEffectWhenDenied() = runTest {
        val lookup = FakeLookup(permitted = false)
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = SunController(InMemoryPlaceStore(), lookup, scope = scope, clock = { 1_000L }, startTicker = false)
        val effects = mutableListOf<SunUiEffect>()
        val job = launch { controller.effects.collect { effects.add(it) } }
        advanceUntilIdle()

        controller.dispatch(SunUiAction.RequestLocation)
        advanceUntilIdle()

        assertEquals(listOf<SunUiEffect>(SunUiEffect.RequestLocationPermission), effects)
        job.cancel()
        controller.close()
    }
}
