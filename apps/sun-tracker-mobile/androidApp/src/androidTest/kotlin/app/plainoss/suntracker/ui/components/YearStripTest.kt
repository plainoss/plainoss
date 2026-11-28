package app.plainoss.suntracker.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.theme.SunTheme
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class YearStripTest {
    @get:Rule
    val compose = createComposeRule()

    private var date by mutableStateOf(LocalDate(2026, 11, 28))

    private fun show() {
        compose.setContent {
            SunTheme {
                DateBar(date = date, showNow = false, onSelectDate = { date = it }, onNow = {}, place = Fixtures.munich)
            }
        }
    }

    @Test
    fun tappingTheDateOpensTheYearAndPickingADaySelectsIt() {
        show()
        compose.onNodeWithTag("year_strip").assertDoesNotExist()
        compose.onNodeWithTag("date_button").performClick()
        compose.onNodeWithTag("year_strip").assertIsDisplayed()
        // Day 172 of 2026 (0-based index 171) is 21 June.
        compose.onNodeWithTag("year_strip").performSemanticsAction(SemanticsActions.SetProgress) { it(171f) }
        assertEquals(LocalDate(2026, 6, 21), date)
        compose.onNodeWithTag("year_strip_done").performClick()
        compose.onNodeWithTag("year_strip").assertDoesNotExist()
    }

    @Test
    fun draggingAlongTheStripMovesThroughTheYear() {
        date = LocalDate(2026, 1, 15)
        show()
        compose.onNodeWithTag("date_button").performClick()
        compose.onNodeWithTag("year_strip").performTouchInput { swipeRight(startX = left + 20f, endX = right - 20f) }
        compose.waitForIdle()
        assertTrue("dragging right should reach late in the year, got $date", date.month.ordinal >= 10)
    }
}
