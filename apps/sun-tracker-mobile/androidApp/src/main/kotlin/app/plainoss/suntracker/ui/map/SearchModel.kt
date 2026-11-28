package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.PolarCondition
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place

/** What the search list shows for the current query. */
sealed interface SearchState {
    data object Idle : SearchState
    data class Results(val places: List<Place>) : SearchState
    data class NoResults(val query: String) : SearchState
    data class Failed(val query: String) : SearchState
}

object SearchModel {
    const val DEBOUNCE_MILLIS = 350L
    private const val MIN_QUERY_LENGTH = 2

    /** The trimmed query when it is long enough to search, else null. */
    fun searchable(text: String): String? = text.trim().takeIf { it.length >= MIN_QUERY_LENGTH }

    fun isCoordinates(text: String): Boolean = GeoPoint.parse(text) != null

    /** Tiny sunrise/sunset preview for a result row, e.g. "↑ 07:36  ↓ 16:26". */
    fun sunPreview(day: SunDay, zoneId: String): String = when (day.polar) {
        PolarCondition.MidnightSun -> "Sun up all day"
        PolarCondition.PolarNight -> "Sun down all day"
        PolarCondition.None -> {
            fun t(millis: Long?) = millis?.let { SunCalendar.formatTime(it, zoneId) } ?: "—"
            "↑ ${t(day.sunrise)}  ↓ ${t(day.sunset)}"
        }
    }

    /** Spoken form of [sunPreview]. */
    fun spokenPreview(preview: String): String = preview.replace("↑", "sunrise").replace("↓", "sunset")

    /** Message for an empty result list. */
    fun noResultsMessage(query: String, canSearchAddresses: Boolean): String = when {
        isCoordinates(query) -> "Couldn't use these coordinates. Try latitude, longitude like 48.14, 11.58."
        !canSearchAddresses -> "Address search isn't available on this device. Enter coordinates like 48.14, 11.58 or pick on the map."
        else -> "No places found for “${query.trim()}”. Check the spelling, or enter coordinates like 48.14, 11.58."
    }
}
