package app.plainoss.suntracker.ui.sky

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.LocatingStatus
import app.plainoss.suntracker.SunViewModel
import app.plainoss.suntracker.ui.FakeActions
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.TestTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SkyScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(
        ui: AppUiState = Fixtures.state(),
        actions: FakeActions = FakeActions(ui),
        onOpenSearch: () -> Unit = {},
        onRequestLocationPermission: () -> Unit = {},
    ): FakeActions {
        rule.setContent { TestTheme { SkyScreen(ui, actions, onOpenSearch, onRequestLocationPermission) } }
        return actions
    }

    @Test
    fun showsSelectedTimeAndPhase() {
        val ui = Fixtures.state()
        var phaseName = ""
        rule.setContent {
            TestTheme {
                phaseName = Names.phase(ui.sun.phase)
                SkyScreen(ui, FakeActions(ui), onOpenSearch = {}, onRequestLocationPermission = {})
            }
        }
        rule.onNodeWithTag(SkyTags.TIME, useUnmergedTree = true).assertTextEquals("14:30")
        rule.onNodeWithTag(SkyTags.PHASE, useUnmergedTree = true).assertTextEquals(phaseName)
    }

    @Test
    fun describesTheSkyForScreenReaders() {
        show()
        rule.onNodeWithContentDescription("Sun at ", substring = true).assertExists()
    }

    @Test
    fun nowChipReturnsToNowWhenNotFollowingTheClock() {
        val actions = show(Fixtures.state(followNow = false))
        rule.onNodeWithContentDescription("Back to now").performClick()
        assertTrue(actions.calls.contains("backToNow"))
    }

    @Test
    fun favouriteStarTogglesThePlace() {
        val actions = show(Fixtures.state(favorites = emptyList()))
        rule.onNodeWithContentDescription("Add Munich to favorites").performClick()
        assertEquals(listOf("toggleFavorite:Munich"), actions.calls)
    }

    @Test
    fun fallbackPlaceOffersLocationAndSearch() {
        var permissionRequests = 0
        var searches = 0
        show(
            Fixtures.state(place = SunViewModel.FALLBACK_PLACE),
            onOpenSearch = { searches++ },
            onRequestLocationPermission = { permissionRequests++ },
        )
        rule.onNodeWithText("See the sun where you are").assertIsDisplayed()
        rule.onNodeWithTag(SkyTags.USE_LOCATION).performClick()
        rule.onNodeWithText("Search").performClick()
        assertEquals(1, permissionRequests)
        assertEquals(1, searches)
    }

    @Test
    fun fallbackCardIsHiddenForAChosenPlace() {
        show()
        rule.onNodeWithTag(SkyTags.USE_LOCATION).assertDoesNotExist()
    }

    @Test
    fun locatingShowsProgressAndDisablesTheLocationButton() {
        show(Fixtures.state(place = SunViewModel.FALLBACK_PLACE).copy(locating = LocatingStatus.Locating))
        rule.onNodeWithText("Finding your location…").assertExists()
        rule.onNodeWithTag(SkyTags.USE_LOCATION).assertIsNotEnabled()
    }

    @Test
    fun detailsAreRevealedByScrolling() {
        show()
        // The summary peeks above the dock; the rows below it come into view as the page scrolls.
        rule.onNodeWithTag(SkyTags.DETAILS).assertIsDisplayed()
        rule.onNodeWithText("Golden hour").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Day length").assertIsDisplayed()
    }

    @Test
    fun scrollingRevealsTheDayAndYearCharts() {
        show()
        rule.onNodeWithTag(SkyTags.CHARTS).performScrollTo()
        rule.onNodeWithTag("chart_event_Sunrise", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("chart_year", useUnmergedTree = true).assertExists()
    }

    @Test
    fun dayLengthIsVisibleWithoutOpeningDetails() {
        // Munich, 28 Nov 2026: 8 h 45 min of daylight.
        show()
        rule.onNodeWithTag(SkyTags.DAY_LENGTH).assertIsDisplayed().assert(hasText("8 h 45 min", substring = true))
    }

    @Test
    fun peekShowsTheNextEventCountdown() {
        // Munich, 28 Nov 2026 at 14:30: the sun sets a little before 16:30.
        show()
        rule.onNodeWithText("Next: Sunset in ", substring = true).assertExists()
    }

    @Test
    fun polarNightSaysTheSunDoesNotRise() {
        show(Fixtures.state(place = Fixtures.tromso, epochMillis = Fixtures.at(Fixtures.tromso, 2026, 12, 15, 11, 45)))
        rule.onNodeWithText("Sun doesn't rise today", substring = true).assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun accessibilityActionGlidesToSolarNoon() {
        val actions = show()
        rule.onNodeWithContentDescription("Sun at ", substring = true).performCustomAccessibilityActionWithLabel("Show solar noon")
        rule.waitForIdle()
        assertTrue(actions.calls.contains("scrubTo"))
    }
}
