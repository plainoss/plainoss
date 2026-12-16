package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.PolarCondition
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place

/** Sunrise and sunset for a result row; the UI turns it into text. */
sealed interface SunPreview {
    data object UpAllDay : SunPreview
    data object DownAllDay : SunPreview

    /** Local times, e.g. "07:36", or "—" when the event does not happen. */
    data class Times(val sunrise: String, val sunset: String) : SunPreview
}

/** Why an address/coordinate search returned zero places. */
enum class NoResultsKind {
    Coordinates,
    SearchUnavailable,
    Generic,
}

/** What the search list shows for the current query. */
sealed interface SearchState {
    data object Idle : SearchState
    data class Results(val places: List<Place>) : SearchState
    data class NoResults(val query: String, val kind: NoResultsKind = NoResultsKind.Generic) : SearchState
    data class Failed(val query: String) : SearchState
}

object SearchModel {
    const val DEBOUNCE_MILLIS = 350L
    private const val MIN_QUERY_LENGTH = 2

    /** The trimmed query when it is long enough to search, else null. */
    fun searchable(text: String): String? = text.trim().takeIf { it.length >= MIN_QUERY_LENGTH }

    fun isCoordinates(text: String): Boolean = GeoPoint.parse(text) != null

    /** Tiny sunrise/sunset preview for a result row, shown as e.g. "↑ 07:36  ↓ 16:26". */
    fun sunPreview(day: SunDay, zoneId: String): SunPreview = when (day.polar) {
        PolarCondition.MidnightSun -> SunPreview.UpAllDay
        PolarCondition.PolarNight -> SunPreview.DownAllDay
        PolarCondition.None -> {
            fun t(millis: Long?) = millis?.let { SunCalendar.formatTime(it, zoneId) } ?: "—"
            SunPreview.Times(t(day.sunrise), t(day.sunset))
        }
    }

    /** Classifies an empty result list so the UI chooses the right explanation. */
    fun noResultsKind(query: String, canSearchAddresses: Boolean): NoResultsKind = when {
        isCoordinates(query) -> NoResultsKind.Coordinates
        !canSearchAddresses -> NoResultsKind.SearchUnavailable
        else -> NoResultsKind.Generic
    }
}
