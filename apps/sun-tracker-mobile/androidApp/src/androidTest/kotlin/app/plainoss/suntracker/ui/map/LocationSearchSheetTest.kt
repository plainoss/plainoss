package app.plainoss.suntracker.ui.map

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.ui.FakeActions
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.TestTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LocationSearchSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private var chosen = 0
    private var permissionRequests = 0

    private fun show(ui: AppUiState = Fixtures.state(), actions: FakeActions = FakeActions(ui)): FakeActions {
        rule.setContent {
            TestTheme {
                LocationSearchContent(
                    ui = ui,
                    actions = actions,
                    onRequestLocationPermission = { permissionRequests++ },
                    onPlaceChosen = { chosen++ },
                    focusOnStart = false,
                )
            }
        }
        return actions
    }

    @Test
    fun typingSearchesAfterDebounceAndSelectingChoosesThePlace() {
        val actions = show()
        rule.onNodeWithTag("search_field").performTextInput("Tromsø")
        rule.mainClock.advanceTimeBy(SearchModel.DEBOUNCE_MILLIS + 50)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("search_result_0").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(listOf("search:Tromsø"), actions.calls.filter { it.startsWith("search:") })
        rule.onNodeWithTag("search_result_1").assertIsDisplayed()
        rule.onNodeWithTag("search_result_0").performClick()

        assertTrue(actions.calls.contains("selectPlace:Tromsø"))
        assertEquals(1, chosen)
    }

    @Test
    fun imeSearchRunsTheQuery() {
        val actions = show()
        rule.onNodeWithTag("search_field").performTextInput("48.1, 11.5")
        rule.onNodeWithTag("search_field").performImeAction()
        rule.waitUntil(5_000) { actions.calls.contains("search:48.1, 11.5") }
    }

    @Test
    fun noResultsExplainsWhatToTry() {
        val actions = FakeActions().apply { searchResults = emptyList() }
        show(actions = actions)
        rule.onNodeWithTag("search_field").performTextInput("Atlantis")
        rule.mainClock.advanceTimeBy(SearchModel.DEBOUNCE_MILLIS + 50)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("search_result_0").fetchSemanticsNodes().isEmpty() && actions.calls.isNotEmpty() }
        rule.onNodeWithText("No places found", substring = true).assertIsDisplayed()
    }

    @Test
    fun favoritesAndRecentsRender() {
        val actions = show()
        rule.onNodeWithText("Favorites").assertIsDisplayed()
        rule.onAllNodesWithText("Sydney")[0].assertIsDisplayed()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Tromsø"))
        rule.onNodeWithText("Tromsø").assertIsDisplayed()

        rule.onNodeWithContentDescription("Remove Tromsø from recents").performClick()
        rule.onNodeWithContentDescription("Add Tromsø to favorites").performClick()
        assertTrue(actions.calls.contains("removeRecent:Tromsø"))
        assertTrue(actions.calls.contains("toggleFavorite:Tromsø"))
    }

    @Test
    fun selectingAFavoriteChoosesIt() {
        val actions = show()
        rule.onAllNodesWithText("Sydney")[0].performClick()
        assertTrue(actions.calls.contains("selectPlace:Sydney"))
        assertEquals(1, chosen)
    }

    @Test
    fun useMyLocationAsksForPermission() {
        show()
        rule.onNodeWithTag("use_my_location").performClick()
        assertEquals(1, permissionRequests)
    }

    @Test
    fun explainsWhenAddressSearchIsMissing() {
        show(ui = Fixtures.state().copy(canSearchAddresses = false))
        rule.onNodeWithText("Address search isn't available on this device", substring = true).assertIsDisplayed()
    }
}
