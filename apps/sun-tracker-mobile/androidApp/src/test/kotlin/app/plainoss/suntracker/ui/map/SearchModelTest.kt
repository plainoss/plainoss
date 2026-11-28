package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.SunCalendar
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SearchModelTest {
    @Test
    fun searchableNeedsTwoCharacters() {
        assertNull(SearchModel.searchable(" a "))
        assertEquals("Mu", SearchModel.searchable(" Mu "))
    }

    @Test
    fun previewShowsLocalSunriseAndSunset() {
        val day = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val preview = SearchModel.sunPreview(day, "Europe/Berlin")
        assertTrue(Regex("↑ 07:[3-5]\\d {2}↓ 16:[1-3]\\d").matches(preview), preview)
        assertEquals(preview.replace("↑", "sunrise").replace("↓", "sunset"), SearchModel.spokenPreview(preview))
    }

    @Test
    fun previewForPolarDays() {
        val night = SunCalendar.sunDay(LocalDate(2026, 12, 21), 69.6492, 18.9553, "Europe/Oslo")
        val midnightSun = SunCalendar.sunDay(LocalDate(2026, 6, 21), 69.6492, 18.9553, "Europe/Oslo")
        assertEquals("Sun down all day", SearchModel.sunPreview(night, "Europe/Oslo"))
        assertEquals("Sun up all day", SearchModel.sunPreview(midnightSun, "Europe/Oslo"))
    }

    @Test
    fun noResultsCopyFitsTheSituation() {
        assertTrue(SearchModel.noResultsMessage("Atlantis", canSearchAddresses = true).contains("No places found for “Atlantis”"))
        assertTrue(SearchModel.noResultsMessage("Atlantis", canSearchAddresses = false).startsWith("Address search isn't available"))
        assertTrue(SearchModel.isCoordinates("48.1, 11.5"))
    }
}
