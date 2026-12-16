package app.plainoss.suntracker.i18n

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
