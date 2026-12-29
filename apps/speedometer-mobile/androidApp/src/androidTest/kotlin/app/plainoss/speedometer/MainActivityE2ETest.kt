package app.plainoss.speedometer

import android.Manifest
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.ui.hud.HUD_EXIT_TAG
import app.plainoss.speedometer.ui.hud.HUD_MIRROR_TOGGLE_TAG
import app.plainoss.speedometer.ui.hud.HUD_TAG
import app.plainoss.speedometer.ui.live.ALERT_PILL_TAG
import app.plainoss.speedometer.ui.live.ALERT_SHEET_TAG
import app.plainoss.speedometer.ui.live.ALERT_SWITCH_TAG
import app.plainoss.speedometer.ui.live.ALERT_VALUE_TAG
import app.plainoss.speedometer.ui.live.GAUGE_AREA_TAG
import app.plainoss.speedometer.ui.live.HISTORY_BUTTON_TAG
import app.plainoss.speedometer.ui.live.HUD_BUTTON_TAG
import app.plainoss.speedometer.ui.live.LIVE_SCREEN_TAG
import app.plainoss.speedometer.ui.live.MAX_TILE_TAG
import app.plainoss.speedometer.ui.live.SETTINGS_BUTTON_TAG
import app.plainoss.speedometer.ui.live.SPEED_ONLY_EXIT_TAG
import app.plainoss.speedometer.ui.live.STATS_HANDLE_TAG
import app.plainoss.speedometer.ui.live.STATS_SHEET_TAG
import app.plainoss.speedometer.ui.live.UNIT_CHIP_TAG
import app.plainoss.speedometer.ui.settings.SETTINGS_ABOUT_TAG
import app.plainoss.speedometer.ui.settings.SETTINGS_TAG
import app.plainoss.speedometer.ui.settings.SETTINGS_TRUE_BLACK_TAG
import app.plainoss.speedometer.ui.settings.settingsUnitTag
import app.plainoss.speedometer.ui.trip.HISTORY_TAG
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end UI flow on [MainActivity] and [HudActivity]:
 * Live 4 gauges -> Unit cycling -> AlertSheet -> StatsSheet (max reset & Speed-only enter/exit)
 * -> HUD (enter / mirror / exit) -> History -> Settings -> Espresso.pressBack() navigation.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityE2ETest {
    @get:Rule(order = 0)
    val locationPermission: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun resetAppState() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.speedometerApp
        app.session.updateApp { AppSettings(gaugeStyle = GaugeStyle.Numeral, speedOnly = false, hudHintSeen = true) }
        app.session.update { SpeedActions.setLimit(SpeedActions.setUnit(it, SpeedUnit.KMH), null) }
    }

    private fun waitForTag(tag: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun liveGaugesSheetsSpeedOnlyHudHistorySettingsAndBack() {
        waitForTag(LIVE_SCREEN_TAG)
        waitForTag(GAUGE_AREA_TAG)

        // 1. Swipe across all 4 gauges (Numeral -> Dial -> Tape -> Ambient -> Numeral)
        repeat(3) {
            rule.onNodeWithTag(GAUGE_AREA_TAG).performTouchInput { swipeLeft() }
            rule.waitForIdle()
        }
        repeat(3) {
            rule.onNodeWithTag(GAUGE_AREA_TAG).performTouchInput { swipeRight() }
            rule.waitForIdle()
        }

        // 2. Cycle unit chip: km/h -> mph -> kn -> km/h
        rule.onNodeWithTag(UNIT_CHIP_TAG).assertContentDescriptionContains("km/h", substring = true)
        rule.onNodeWithTag(UNIT_CHIP_TAG).performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithContentDescription("mph", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(UNIT_CHIP_TAG).assertContentDescriptionContains("mph", substring = true)
        rule.onNodeWithTag(UNIT_CHIP_TAG).performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithContentDescription("kn", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(UNIT_CHIP_TAG).assertContentDescriptionContains("kn", substring = true)
        rule.onNodeWithTag(UNIT_CHIP_TAG).performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithContentDescription("km/h", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(UNIT_CHIP_TAG).assertContentDescriptionContains("km/h", substring = true)

        // 3. AlertSheet: open via alert pill, toggle limit on, step +1, turn off, Done
        rule.onNodeWithTag(ALERT_PILL_TAG).performClick()
        waitForTag(ALERT_SHEET_TAG)
        rule.onNodeWithTag(ALERT_SWITCH_TAG).performClick()
        rule.onNodeWithTag(ALERT_VALUE_TAG).assertTextContains("50", substring = true)
        rule.onNodeWithContentDescription("Raise limit by 1").performClick()
        rule.onNodeWithTag(ALERT_VALUE_TAG).assertTextContains("51", substring = true)
        rule.onNodeWithTag(ALERT_SWITCH_TAG).performClick()
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag(ALERT_SHEET_TAG).fetchSemanticsNodes().isEmpty()
        }

        // 4. StatsSheet: open via StatsHandle, long-press Max tile, toggle Speed-only, exit without pushing Stats
        rule.onNodeWithTag(STATS_HANDLE_TAG).performClick()
        waitForTag(STATS_SHEET_TAG)
        rule.onNodeWithTag(MAX_TILE_TAG).performTouchInput { longClick() }
        rule.onNodeWithText("Speed only").performScrollTo().performClick()
        waitForTag(SPEED_ONLY_EXIT_TAG)
        rule.onNodeWithTag(STATS_SHEET_TAG).assertDoesNotExist()

        rule.onNodeWithTag(SPEED_ONLY_EXIT_TAG).performClick()
        waitForTag(UNIT_CHIP_TAG)
        rule.onNodeWithTag(STATS_SHEET_TAG).assertDoesNotExist()

        // Also verify swipe-up opens StatsSheet when not in Speed-only, and Espresso.pressBack() closes it
        rule.onNodeWithTag(GAUGE_AREA_TAG).performTouchInput { swipeUp() }
        waitForTag(STATS_SHEET_TAG)
        Espresso.pressBack()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag(STATS_SHEET_TAG).fetchSemanticsNodes().isEmpty()
        }

        // 5. HUD: enter HudActivity, flip mirror toggle, exit back to MainActivity
        rule.onNodeWithTag(HUD_BUTTON_TAG).performClick()
        waitForTag(HUD_TAG)
        rule.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).performClick()
        rule.onNodeWithText("Mirror: off").assertIsDisplayed()
        rule.onNodeWithTag(HUD_EXIT_TAG).performClick()
        waitForTag(UNIT_CHIP_TAG)

        // 6. History: open and return via Espresso.pressBack()
        rule.onNodeWithTag(HISTORY_BUTTON_TAG).performClick()
        waitForTag(HISTORY_TAG)
        Espresso.pressBack()
        waitForTag(UNIT_CHIP_TAG)

        // 7. Settings: open, change unit & toggle True black & expand About, then return via Espresso.pressBack()
        rule.onNodeWithTag(SETTINGS_BUTTON_TAG).performClick()
        waitForTag(SETTINGS_TAG)
        rule.onNodeWithTag(settingsUnitTag(SpeedUnit.MPH)).performClick()
        rule.onNodeWithTag(SETTINGS_TRUE_BLACK_TAG).performScrollTo().performClick()
        rule.onNodeWithTag(SETTINGS_ABOUT_TAG).performScrollTo().performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("MIT").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("MIT").performScrollTo().assertIsDisplayed()
        Espresso.pressBack()
        waitForTag(UNIT_CHIP_TAG)
    }
}
