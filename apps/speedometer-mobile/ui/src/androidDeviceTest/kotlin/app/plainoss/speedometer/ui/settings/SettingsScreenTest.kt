package app.plainoss.speedometer.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.platform.LocalSpeedPlatform
import app.plainoss.speedometer.platform.SpeedPlatform
import app.plainoss.speedometer.platform.StaticSpeedPlatform
import app.plainoss.speedometer.ui.FakeActions
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.live.ALERT_SHEET_TAG
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var actions: FakeActions

    private fun show(
        initial: SpeedUi = Fixtures.ui(Fixtures.driving(limitKmh = 80)),
        platform: SpeedPlatform = StaticSpeedPlatform,
    ) {
        actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }
        compose.setContent {
            CompositionLocalProvider(LocalSpeedPlatform provides platform) {
                SpeedTheme { SettingsScreen(ui, actions, onBack = {}) }
            }
        }
    }

    /** Like Android's platform: Float exists and brings its own settings card. */
    private object FloatPlatform : SpeedPlatform by StaticSpeedPlatform {
        override val floatSettings: (@Composable () -> Unit) = { Box(Modifier.size(48.dp).testTag(SETTINGS_BATTERY_TAG)) }
    }

    @Test
    fun unitsAndGaugeStyleChange() {
        show()
        compose.onNodeWithTag(settingsUnitTag(SpeedUnit.MPH)).performClick()
        compose.onNodeWithTag(settingsUnitTag(SpeedUnit.MPH)).assertIsSelected()
        compose.onNodeWithTag(settingsGaugeTag(GaugeStyle.Tape)).performScrollTo().performClick()
        compose.onNodeWithTag(settingsGaugeTag(GaugeStyle.Tape)).assertIsSelected()
        assertEquals(SpeedUnit.MPH, actions.ui.speed.settings.unit)
        assertEquals(GaugeStyle.Tape, actions.ui.app.gaugeStyle)
    }

    @Test
    fun displayTogglesFlip() {
        show()
        for (tag in listOf(SETTINGS_KEEP_ON_TAG, SETTINGS_TRUE_BLACK_TAG, SETTINGS_HUD_BOOST_TAG)) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsOn().performClick()
            compose.onNodeWithTag(tag).assertIsOff()
        }
        val app = actions.ui.app
        assertFalse(app.keepScreenOn)
        assertFalse(app.trueBlack)
        assertFalse(app.hudBoost)
    }

    @Test
    fun drivingTogglesFlip() {
        show()
        compose.onNodeWithTag(SETTINGS_AUTO_TRIP_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(SETTINGS_AUTO_PAUSE_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(SETTINGS_SAVE_HISTORY_TAG).performScrollTo().performClick()
        assertTrue("autoTrip:false" in actions.calls)
        assertTrue("autoPause:false" in actions.calls)
        assertFalse(actions.ui.app.saveHistory)
        compose.onNodeWithTag(SETTINGS_SAVE_HISTORY_TAG).assertIsOff()
    }

    @Test
    fun speedAlertOpensTheSheet() {
        show()
        compose.onNodeWithText("80 km/h · vibrate").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(SETTINGS_ALERT_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(ALERT_SHEET_TAG).assertIsDisplayed()
    }

    @Test
    fun floatSectionOnlyWhereFloatExists() {
        show(platform = FloatPlatform)
        compose.onNodeWithTag(SETTINGS_BATTERY_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("FLOAT").assertExists()
    }

    @Test
    fun noFloatSectionWithoutFloat() {
        show()
        compose.onNodeWithTag(SETTINGS_BATTERY_TAG).assertDoesNotExist()
        compose.onNodeWithText("FLOAT").assertDoesNotExist()
    }

    @Test
    fun aboutShowsPrivacyLicenseAndSource() {
        show()
        compose.onNodeWithTag(SETTINGS_ABOUT_TAG).performScrollTo().performClick()
        compose.onNodeWithText("MIT").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("github.com/plainoss/plainoss").performScrollTo().assertIsDisplayed()
    }
}
