package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.resources.*
import app.plainoss.suntracker.core.SunCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class SearchModelTest {
    @Test
    fun searchableNeedsTwoCharacters() {
        assertNull(SearchModel.searchable(" a "))
        assertEquals("Mu", SearchModel.searchable(" Mu "))
    }

    @Test
    fun previewShowsLocalSunriseAndSunset() {
        val day = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val preview = assertIs<SunPreview.Times>(SearchModel.sunPreview(day, "Europe/Berlin"))
        assertTrue(Regex("07:[3-5]\\d").matches(preview.sunrise), preview.sunrise)
        assertTrue(Regex("16:[1-3]\\d").matches(preview.sunset), preview.sunset)
    }

    @Test
    fun previewForPolarDays() {
        val night = SunCalendar.sunDay(LocalDate(2026, 12, 21), 69.6492, 18.9553, "Europe/Oslo")
        val midnightSun = SunCalendar.sunDay(LocalDate(2026, 6, 21), 69.6492, 18.9553, "Europe/Oslo")
        assertEquals(SunPreview.DownAllDay, SearchModel.sunPreview(night, "Europe/Oslo"))
        assertEquals(SunPreview.UpAllDay, SearchModel.sunPreview(midnightSun, "Europe/Oslo"))
    }

    @Test
    fun noResultsCopyFitsTheSituation() {
        assertEquals(Res.string.place_no_results, SearchModel.noResultsMessage("Atlantis", canSearchAddresses = true))
        assertEquals(Res.string.place_no_results_no_search, SearchModel.noResultsMessage("Atlantis", canSearchAddresses = false))
        assertEquals(Res.string.place_no_results_coordinates, SearchModel.noResultsMessage("48.1, 11.5", canSearchAddresses = true))
        assertTrue(SearchModel.isCoordinates("48.1, 11.5"))
    }
}
