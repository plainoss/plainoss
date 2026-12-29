package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import kotlinx.datetime.LocalDate

/** Actions that do nothing, for `@Preview`s. */
internal object PreviewActions : SunUiActions {
    override fun scrubTo(epochMillis: Long) = Unit
    override fun backToNow() = Unit
    override fun selectDate(date: LocalDate) = Unit
    override fun selectPlace(place: Place, source: PlaceSource) = Unit
    override fun useDeviceLocation() = Unit
    override fun setPoleHeight(meters: Double) = Unit
    override fun setUnit(unit: LengthUnit) = Unit
    override fun toggleFavorite(place: Place) = Unit
    override fun removeRecent(place: Place) = Unit
    override fun setMapStyle(style: MapStyle) = Unit
    override suspend fun search(query: String): List<Place> = emptyList()
    override suspend fun placeAt(point: GeoPoint): Place = Place("Dropped pin", "", point, "UTC")
}
