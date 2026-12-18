package app.plainoss.suntracker.i18n

import kotlinx.datetime.LocalDate
import platform.Foundation.NSLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DateFormatIosTest {
    @Test
    fun monthInitialsReturnAllTwelveMonthsUsingGregorian() {
        val initials = (1..12).map { monthInitial(it) }
        assertEquals(12, initials.size)
        assertTrue(initials.all { it.isNotBlank() })
    }

    @Test
    fun formatDateCachesAndFormatsDeterministically() {
        val date = LocalDate(2026, 6, 21)
        val first = date.dayMonthLabel()
        val second = date.dayMonthLabel()
        assertEquals(first, second)
        assertTrue(first.contains("21"))
    }

    @Test
    fun englishDatesStripRegionDayPeriodWhileGermanKeepsIt() {
        val date = LocalDate(2026, 6, 21)
        val enDeShort = formatDate(date, "EEEdMMM", NSLocale("en_DE"))
        val enDeDayMonth = formatDate(date, "dMMM", NSLocale("en_DE"))
        val enUsShort = formatDate(date, "EEEdMMM", NSLocale("en_US"))
        val deDeDayMonth = formatDate(date, "dMMM", NSLocale("de_DE"))

        assertFalse(enDeShort.contains("21."), "Unexpected period in en_DE short date: $enDeShort")
        assertFalse(enDeDayMonth.contains("21."), "Unexpected period in en_DE dayMonth: $enDeDayMonth")
        assertFalse(enUsShort.contains("21."), "Unexpected period in en_US short date: $enUsShort")
        assertTrue(deDeDayMonth.contains("21."), "Expected ordinal period in de_DE dayMonth: $deDeDayMonth")
    }
}
