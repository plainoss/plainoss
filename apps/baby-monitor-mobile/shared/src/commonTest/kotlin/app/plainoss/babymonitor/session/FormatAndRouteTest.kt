package app.plainoss.babymonitor.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormatAndRouteTest {
    @Test
    fun modeStackSkipsUpfrontPermissionWizardBeforePairing() {
        val fresh = AppState()
        assertEquals(listOf(AppRoute.Mode, AppRoute.NurseryPair), modeStack(PhoneMode.BABY, fresh))
        assertEquals(listOf(AppRoute.Mode, AppRoute.ParentScan), modeStack(PhoneMode.PARENT, fresh))
    }

    @Test
    fun videoAutoStopOptionsAreStandardized() {
        assertEquals(listOf(5, 10, 20), Settings.VIDEO_AUTO_STOP_OPTIONS)
    }

    @Test
    fun formatSinceIncludesTimeEvenWhenOlderThanSixDays() {
        val now = 1_796_247_600_000L
        val sameDay = now - 60_000L
        val twoDaysAgo = now - 2L * 24 * 3_600_000L
        val tenDaysAgo = now - 10L * 24 * 3_600_000L

        assertTrue(isSameDay(sameDay, now))
        assertFalse(isSameDay(twoDaysAgo, now))

        val sameDayText = formatSince(sameDay, now)
        val twoDaysText = formatSince(twoDaysAgo, now)
        val tenDaysText = formatSince(tenDaysAgo, now)

        assertTrue(sameDayText.contains(':'), "same day should include clock time: $sameDayText")
        assertTrue(twoDaysText.contains(':'), "within 6 days should include clock time: $twoDaysText")
        assertTrue(tenDaysText.contains(':'), "older timestamps should include clock time, not bare weekday: $tenDaysText")
        assertTrue(tenDaysText.contains(','), "older timestamps should include date + time: $tenDaysText")
    }
}
