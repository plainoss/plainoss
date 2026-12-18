package app.plainoss.suntracker.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import app.plainoss.suntracker.platform.StaticCamera
import app.plainoss.suntracker.platform.StaticPlatform
import app.plainoss.suntracker.platform.StaticPoses
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.ar.ArContent
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.components.TimeRibbon
import app.plainoss.suntracker.ui.i18n.ApplyFormatLabels
import app.plainoss.suntracker.ui.map.LocationSearchContent
import app.plainoss.suntracker.ui.map.ShadowPanel
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SunTrackerUxTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun timeRibbonSteppersSeekByTenMinutes() {
        val ui = Fixtures.state()
        var scrubbedTo: Long? = null
        composeRule.setContent {
            TestTheme {
                ApplyFormatLabels()
                TimeRibbon(state = ui.sun, onScrub = { scrubbedTo = it })
            }
        }
        composeRule.onNodeWithTag("ribbon_step_forward").performClick()
        assertEquals(ui.sun.epochMillis + 10 * 60_000L, scrubbedTo)

        composeRule.onNodeWithTag("ribbon_step_back").performClick()
        assertEquals(ui.sun.epochMillis - 10 * 60_000L, scrubbedTo)
    }

    @Test
    fun arOpensDirectlyWithoutContinueGateWhenPermissionNotAsked() {
        val ui = Fixtures.state()
        val camera = StaticCamera(initial = CameraAccess.NeedsExplanation, answer = CameraAccess.Declined)
        val poses = StaticPoses(CameraPose.fromHeadingPitch(180.0, 25.0))
        composeRule.setContent {
            TestTheme(dark = true, platform = StaticPlatform(camera = camera, poses = poses)) {
                ApplyFormatLabels()
                ArContent(ui, FakeActions(ui), poses, CameraAccess.NeedsExplanation, clock = { ui.sun.epochMillis })
            }
        }
        composeRule.onNodeWithTag("ar_find_sun").assertIsDisplayed()
        composeRule.onNodeWithText("Use camera").assertIsDisplayed()
    }

    @Test
    fun poleHeightEditorKeepsInlineValidationErrorVisible() {
        val ui = Fixtures.state()
        composeRule.setContent {
            TestTheme {
                ApplyFormatLabels()
                ShadowPanel(sun = ui.sun, onPoleHeight = {}, onUnit = {})
            }
        }
        composeRule.onNodeWithTag("pole_height_field").performTextReplacement("abc")
        composeRule.onNodeWithText("Enter a number").assertIsDisplayed()
    }

    @Test
    fun searchNoResultsOffersClearSearchCta() {
        val ui = Fixtures.state()
        val actions = FakeActions(ui).apply { searchResults = emptyList() }
        composeRule.setContent {
            TestTheme {
                ApplyFormatLabels()
                LocationSearchContent(
                    ui = ui,
                    actions = actions,
                    onRequestLocationPermission = {},
                    onPlaceChosen = {},
                    focusOnStart = false,
                )
            }
        }
        composeRule.onNodeWithTag("search_field").performTextReplacement("Atlantis")
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("clear_search_button").assertIsDisplayed().performClick()
        assertTrue(actions.calls.any { it.startsWith("search:Atlantis") })
    }
}
