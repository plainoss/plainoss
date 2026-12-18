package app.plainoss.suntracker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunController
import app.plainoss.suntracker.state.SunUiAction
import app.plainoss.suntracker.state.SunUiEffect
import app.plainoss.suntracker.state.SunUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.LocalDate

/** Everything a Compose screen may ask the app to do. */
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

/** Android [ViewModel] wrapper around the shared [SunController] MVI store. */
class SunViewModel(
    store: PlaceStore,
    lookup: PlaceLookup,
) : ViewModel(), SunUiActions {

    val controller = SunController(store = store, lookup = lookup, scope = viewModelScope)

    val state: StateFlow<SunUiState> = controller.state
    val effects: Flow<SunUiEffect> = controller.effects

    fun onResume() = controller.dispatch(SunUiAction.Resume)

    override fun scrubTo(epochMillis: Long) = controller.dispatch(SunUiAction.ScrubTo(epochMillis))

    override fun backToNow() = controller.dispatch(SunUiAction.BackToNow)

    override fun selectDate(date: LocalDate) = controller.dispatch(SunUiAction.SelectDate(date))

    override fun selectPlace(place: Place, source: PlaceSource) = controller.dispatch(SunUiAction.SelectPlace(place, source))

    override fun useDeviceLocation() = controller.dispatch(SunUiAction.UseDeviceLocation)

    fun hasLocationPermission(): Boolean = controller.hasLocationPermission()

    fun dismissLocatingStatus() = controller.dispatch(SunUiAction.DismissLocatingStatus)

    override fun setPoleHeight(meters: Double) = controller.dispatch(SunUiAction.SetPoleHeight(meters))

    override fun setUnit(unit: LengthUnit) = controller.dispatch(SunUiAction.SetUnit(unit))

    override fun toggleFavorite(place: Place) = controller.dispatch(SunUiAction.ToggleFavorite(place))

    override fun removeRecent(place: Place) = controller.dispatch(SunUiAction.RemoveRecent(place))

    override fun setMapStyle(style: MapStyle) = controller.dispatch(SunUiAction.SetMapStyle(style))

    override suspend fun search(query: String): List<Place> = controller.search(query)

    override suspend fun placeAt(point: GeoPoint): Place = controller.placeAt(point)

    override fun onCleared() {
        controller.close()
    }

    companion object {
        val FALLBACK_PLACE = SunController.FALLBACK_PLACE
    }
}
