package app.plainoss.suntracker

import android.accessibilityservice.AccessibilityService
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.suntracker.ui.sky.SkyTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Full end-to-end UI flow across MainActivity:
 * Sky -> TimeRibbon & DateBar -> LocationSearchSheet -> Map & ShadowPanel -> AR -> Back to Sky.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityE2ETest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun fullMultiTabJourneyAndBackNavigation() {
        // 1. Cold launch lands directly on Sky with hero time & phase.
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag(SkyTags.TIME, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(SkyTags.TIME, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(SkyTags.PHASE, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(SkyTags.DETAILS).assertExists()

        // 2. Scrub time forward via TimeRibbon accessibility action -> NowChip appears -> tap Now.
        rule.onNodeWithContentDescription("Drag to change the time", substring = true)
            .performCustomAccessibilityActionWithLabel("Forward one hour")
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("now_chip").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("now_chip").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("now_chip").fetchSemanticsNodes().isEmpty()
        }

        // 3. Toggle YearStrip via DateBar and close it.
        rule.onNodeWithTag("date_button").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("year_strip_done").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("year_strip").assertIsDisplayed()
        rule.onNodeWithTag("year_strip_done").performClick()

        // 4. Open LocationSearchSheet (a ModalBottomSheet dialog window), verify back-dismiss, then reopen and select offline coordinates.
        rule.onNodeWithTag("location_chip").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("search_field").fetchSemanticsNodes().isNotEmpty()
        }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        rule.waitForIdle()
        if (rule.onAllNodesWithTag("search_field").fetchSemanticsNodes().isNotEmpty()) {
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("search_field").fetchSemanticsNodes().isEmpty()
        }

        rule.onNodeWithTag("location_chip").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("search_field").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("search_field").performTextInput("48.137, 11.575")
        rule.onNodeWithTag("search_field").performImeAction()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("search_result_0").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("search_result_0").performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("search_field").fetchSemanticsNodes().isEmpty()
        }
        // Fallback card disappears once a place has been selected.
        rule.onNodeWithTag(SkyTags.USE_LOCATION).assertDoesNotExist()

        // 5. Switch to Map tab, toggle ShadowPanel, switch unit to feet, and check MapStyle / fallback.
        rule.onNodeWithTag("tab_Map").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("map_screen").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("map_toggle_details").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("pole_height_field").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription("feet").performClick()
        rule.onNodeWithTag("pole_height_field").assertTextContains("6.56", substring = true)

        if (rule.onAllNodesWithTag("map_style_button").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("map_style_button").performClick()
            rule.waitUntil(3_000) {
                rule.onAllNodesWithTag("map_style_Dark").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("map_style_Dark").performClick()
        } else {
            rule.onNodeWithTag("map_unavailable").assertIsDisplayed()
        }

        // 6. Switch to AR tab, dismiss camera explainer if shown, exercise Find Sun and Align.
        rule.onNodeWithTag("tab_Ar").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("ar_screen").fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodesWithText("Use a drawn sky instead").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithText("Use a drawn sky instead").performClick()
        }
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("ar_find_sun").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("ar_find_sun").performClick()
        rule.onNodeWithTag("ar_align").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag("ar_align_panel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Cancel").performClick()

        // 7. System back from AR returns to Sky tab.
        Espresso.pressBack()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag(SkyTags.TIME, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(SkyTags.TIME, useUnmergedTree = true).assertIsDisplayed()
    }
}
