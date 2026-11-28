package app.plainoss.suntracker.ui.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.ui.FakeActions
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.theme.SunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShadowPanelTest {
    @get:Rule
    val rule = createComposeRule()

    /** Shows the panel wired to [FakeActions] so that its calls feed back into the state. */
    private fun show(actions: FakeActions = FakeActions()): FakeActions {
        rule.setContent {
            var ui by remember { mutableStateOf(actions.ui) }
            SunTheme {
                ShadowPanel(
                    sun = ui.sun,
                    onPoleHeight = { actions.setPoleHeight(it); ui = actions.ui },
                    onUnit = { actions.setUnit(it); ui = actions.ui },
                )
            }
        }
        return actions
    }

    @Test
    fun typingAHeightSetsThePole() {
        val actions = show()
        rule.onNodeWithTag("pole_height_field").performTextReplacement("3.5")
        assertTrue(actions.calls.contains("setPoleHeight"))
        assertEquals(3.5, actions.ui.sun.poleHeightMeters, 1e-9)
    }

    @Test
    fun invalidHeightShowsAnErrorAndKeepsThePole() {
        val actions = show()
        rule.onNodeWithTag("pole_height_field").performTextReplacement("900")
        rule.onNodeWithText("Use 0.1–500 m").assertExists()
        assertEquals(2.0, actions.ui.sun.poleHeightMeters, 1e-9)
    }

    @Test
    fun unitToggleSwitchesToFeet() {
        val actions = show()
        rule.onNodeWithContentDescription("feet").performClick()
        assertTrue(actions.calls.contains("setUnit:${LengthUnit.Feet}"))
        rule.onNodeWithTag("map_shadow_length").assertTextContains("ft", substring = true)
        rule.onNodeWithTag("pole_height_field").assertTextContains("6.56", substring = true)
    }

    @Test
    fun presetSetsThePole() {
        val actions = show()
        rule.onNodeWithText("10 m").performClick()
        assertEquals(10.0, actions.ui.sun.poleHeightMeters, 1e-9)
        rule.onNodeWithTag("pole_height_field").assertTextContains("10", substring = true)
    }

    @Test
    fun showsShadowLengthInDaylight() {
        val expected = Format.length(Fixtures.state().sun.shadow!!.length, LengthUnit.Meters)
        show()
        rule.onNodeWithTag("map_shadow_length").assertTextEquals(expected)
    }

    @Test
    fun explainsWhenTheSunIsDown() {
        val night = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 22, 0))
        show(FakeActions(night))
        rule.onNodeWithText("Sun is below the horizon").assertExists()
    }
}
