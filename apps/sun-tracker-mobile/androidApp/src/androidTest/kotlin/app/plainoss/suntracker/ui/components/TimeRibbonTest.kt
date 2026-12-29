package app.plainoss.suntracker.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.state.SunActions
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.TestTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TimeRibbonTest {
    @get:Rule
    val compose = createComposeRule()

    private val scrubbed = mutableListOf<Long>()

    private fun showRibbon() {
        var state by mutableStateOf(Fixtures.state().sun)
        compose.setContent {
            TestTheme {
                TimeRibbon(state, onScrub = {
                    scrubbed += it
                    state = SunActions.scrubTo(state, it)
                }, modifier = Modifier.testTag("ribbon"))
            }
        }
    }

    /** Direction changes between consecutive scrubs; a fling may reverse once to snap onto an event. */
    private fun reversals(): Int = scrubbed.zipWithNext { a, b -> b - a }.filter { it != 0L }
        .zipWithNext().count { (a, b) -> (a > 0) != (b > 0) }

    @Test
    fun fastSwipeForwardNeverJumpsBack() {
        showRibbon()
        val start = Fixtures.state().sun.epochMillis
        compose.onNodeWithTag("ribbon").performTouchInput { swipeLeft(durationMillis = 80) }
        compose.waitForIdle()
        assertTrue("no time change recorded", scrubbed.isNotEmpty())
        assertTrue("time must move forward, ended at ${scrubbed.last() - start} ms", scrubbed.last() > start)
        assertTrue("time bounced back and forth: ${reversals()} reversals", reversals() <= 1)
    }

    @Test
    fun repeatedFastSwipesDoNotFight() {
        showRibbon()
        val start = Fixtures.state().sun.epochMillis
        repeat(3) { compose.onNodeWithTag("ribbon").performTouchInput { swipeRight(durationMillis = 60) } }
        compose.waitForIdle()
        assertTrue("time must move backward", scrubbed.last() < start)
        assertTrue("time bounced back and forth: ${reversals()} reversals", reversals() <= 3)
    }

    @Test
    fun zeroOrOneDpWidthRendersCleanlyWithoutStalling() {
        compose.setContent {
            TestTheme {
                TimeRibbon(Fixtures.state().sun, onScrub = {}, modifier = Modifier.width(0.dp).testTag("narrow_ribbon"))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("narrow_ribbon").assertExists()
    }
}
