package app.plainoss.speedometer.ui.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.LocationGate
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.ui.FakeActions
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.gauge.OVER_TAG
import app.plainoss.speedometer.ui.gauge.SPEED_DIGITS_TAG
import app.plainoss.speedometer.ui.onboarding.LOCATION_CARD_TAG
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var actions: FakeActions
    private var callbacksFired = mutableListOf<String>()

    private val callbacks = LiveCallbacks(
        onFloat = { callbacksFired += "float" },
        onHud = { callbacksFired += "hud" },
        onRequestLocation = { callbacksFired += "requestLocation" },
        onOpenAppSettings = { callbacksFired += "openAppSettings" },
        onOpenLocationSettings = { callbacksFired += "openLocationSettings" },
    )

    private fun show(initial: SpeedUi, size: DpSize? = null, fontScale: Float = 1f) {
        actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }
        compose.setContent {
            val scale = DeviceConfigurationOverride.FontScale(fontScale)
            val config = if (size != null) DeviceConfigurationOverride.ForcedSize(size) then scale else scale
            DeviceConfigurationOverride(config) {
                SpeedTheme {
                    LiveScreen(ui, actions, callbacks, hudAvailable = true)
                }
            }
        }
    }

    @Test
    fun searchingShowsSatellitesAndADash() {
        show(Fixtures.ui(Fixtures.searching()))
        compose.onNodeWithTag(GPS_PILL_TAG).assertTextContains("Searching · 3 of 11")
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("–")
        compose.onNodeWithText("Finding satellites · 3 of 11").assertIsDisplayed()
    }

    @Test
    fun goodFixShowsTheSpeedAndAccuracy() {
        show(Fixtures.ui(Fixtures.driving(72.0)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72").assertIsDisplayed()
        compose.onNodeWithTag(GPS_PILL_TAG).assertTextContains("GPS ±4 m")
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(HUD_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TRIP_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(STATS_HANDLE_TAG).assertIsDisplayed()
    }

    @Test
    fun overTheLimitShowsTheTagAndLimit() {
        show(Fixtures.ui(Fixtures.driving(72.0, limitKmh = 60)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72")
        compose.onNodeWithTag(OVER_TAG, useUnmergedTree = true).assertTextEquals("+12 over")
        compose.onNodeWithText("LIMIT 60", useUnmergedTree = true).assertExists()
    }

    @Test
    fun underTheLimitHasNoOverTag() {
        show(Fixtures.ui(Fixtures.driving(50.0, limitKmh = 60)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("50")
        compose.onNodeWithTag(OVER_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun staleFixDimsThenBlanks() {
        val driving = Fixtures.driving(72.0)
        show(Fixtures.ui(Fixtures.aged(driving, 4_000)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72")
        compose.onNodeWithText("GPS signal lost").assertIsDisplayed()
        compose.onNodeWithTag(GPS_PILL_TAG).assertTextContains("Searching", substring = true)

        actions.onChange(Fixtures.ui(Fixtures.aged(driving, 7_000)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("–")
    }

    @Test
    fun speedOnlyHidesEverythingButTheNumber() {
        show(Fixtures.ui(Fixtures.driving(72.0), AppSettings(speedOnly = true)))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72").assertIsDisplayed()
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertDoesNotExist()
        compose.onNodeWithTag(GPS_PILL_TAG).assertDoesNotExist()
        compose.onNodeWithTag(STATS_HANDLE_TAG).assertDoesNotExist()

        compose.onNodeWithTag(GAUGE_AREA_TAG).performClick()
        compose.onNodeWithText("Swipe up for stats and controls").assertExists()
    }

    @Test
    fun landscapePutsStatsBesideTheNumber() {
        show(Fixtures.ui(Fixtures.driving(72.0)), size = DpSize(800.dp, 380.dp))
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72").assertIsDisplayed()
        compose.onNodeWithText("MAX").assertIsDisplayed()
        compose.onNodeWithText("MOVING").assertIsDisplayed()
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(STATS_HANDLE_TAG).assertDoesNotExist()
    }

    @Test
    fun largeFontStillShowsTheControls() {
        show(Fixtures.ui(Fixtures.driving(72.0)), fontScale = 1.3f)
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72").assertIsDisplayed()
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TRIP_BUTTON_TAG).assertIsDisplayed()
    }

    @Test
    fun narrowPhoneAtLargeFontKeepsEveryButtonLabelWhole() {
        // Idle with auto-start: the longest Trip labels ("Start trip" + AUTO, "Starts when you move").
        val idle = Fixtures.driving(72.0)
        show(Fixtures.ui(SpeedActions.endTrip(idle, idle.nowMs, 0L).state), size = DpSize(360.dp, 740.dp), fontScale = 1.3f)
        for (tag in listOf(FLOAT_BUTTON_TAG, HUD_BUTTON_TAG, TRIP_BUTTON_TAG)) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
            assertNoTextOverflow(tag)
        }
    }

    @Test
    fun landscapeAtLargeFontKeepsFloatAndTripLabelsWhole() {
        show(Fixtures.ui(Fixtures.driving(72.0)), size = DpSize(740.dp, 360.dp), fontScale = 1.3f)
        for (tag in listOf(FLOAT_BUTTON_TAG, HUD_BUTTON_TAG, TRIP_BUTTON_TAG)) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
            assertNoTextOverflow(tag)
        }
    }

    /** Every text inside the node tagged [tag] is laid out without ellipsis or clipping. */
    private fun assertNoTextOverflow(tag: String) {
        val texts = compose.onAllNodes(hasAnyAncestor(hasTestTag(tag)) and hasText("", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("no texts in $tag", texts.isNotEmpty())
        for (node in texts) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            val cut = layout.multiParagraph.didExceedMaxLines || (0 until layout.lineCount).any(layout::isLineEllipsized)
            assertFalse("${layout.layoutInput.text} is cut in $tag", cut)
        }
    }

    @Test
    fun unitChipCyclesTheUnit() {
        show(Fixtures.ui(Fixtures.driving(72.0)))
        compose.onNodeWithTag(UNIT_CHIP_TAG).performClick()
        assertEquals(listOf("cycleUnit"), actions.calls)
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("45")
    }

    @Test
    fun longPressOpensTheSpeedAlert() {
        show(Fixtures.ui(Fixtures.driving(72.0, limitKmh = 80)))
        compose.onNodeWithTag(GAUGE_AREA_TAG).performTouchInput { longClick() }
        compose.onNodeWithTag(ALERT_SHEET_TAG).assertExists()
        compose.onNodeWithTag(ALERT_VALUE_TAG).assertTextContains("80", substring = true)
        compose.onNodeWithContentDescription("Raise limit by 1", useUnmergedTree = true).assertExists()
    }

    @Test
    fun statsHandleOpensTheStatsSheet() {
        show(Fixtures.ui(Fixtures.driving(72.0)))
        compose.onNodeWithTag(STATS_HANDLE_TAG).performClick()
        compose.onNodeWithTag(STATS_SHEET_TAG).assertExists()
        compose.onNodeWithText("Odometer · never resets", substring = true, ignoreCase = true).assertExists()
        compose.onNodeWithText("Speed only").assertExists()
    }

    @Test
    fun floatAndTripButtonsReachTheirHandlers() {
        show(Fixtures.ui(Fixtures.driving(72.0)))
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).performClick()
        compose.onNodeWithTag(TRIP_BUTTON_TAG).performClick()
        assertEquals(listOf("float"), callbacksFired)
        assertTrue("toggleTrip" in actions.calls)
    }

    @Test
    fun firstLaunchAsksForLocationOverAPreview() {
        show(SpeedUi(speed = Fixtures.searching(), location = LocationGate.Ask))
        compose.onNodeWithTag(LOCATION_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("Allow location").performClick()
        assertEquals(listOf("requestLocation"), callbacksFired)
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun deniedLocationOffersSettings() {
        show(SpeedUi(speed = Fixtures.searching(), location = LocationGate.Denied))
        compose.onNodeWithText("Speed needs your location").assertIsDisplayed()
        compose.onNodeWithText("Open settings").performClick()
        assertEquals(listOf("openAppSettings"), callbacksFired)
    }

    @Test
    fun approximateLocationAsksForPrecise() {
        show(SpeedUi(speed = Fixtures.searching(), location = LocationGate.Approximate))
        compose.onNodeWithText("Speed needs precise location").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("requestLocation"), callbacksFired)
    }

    @Test
    fun locationSwitchedOffOffersToTurnItOn() {
        show(SpeedUi(speed = Fixtures.searching(), location = LocationGate.Off))
        compose.onNodeWithTag(GPS_PILL_TAG).assertTextContains("Location off")
        compose.onNodeWithText("Turn on location").performClick()
        assertEquals(listOf("openLocationSettings"), callbacksFired)
    }
}
