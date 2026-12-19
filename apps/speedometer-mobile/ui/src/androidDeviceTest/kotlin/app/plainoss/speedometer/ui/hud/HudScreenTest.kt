package app.plainoss.speedometer.ui.hud

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HudScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var hintShown = 0
    private var exits = 0

    private fun show(showHint: Boolean) {
        compose.setContent {
            SpeedTheme {
                HudScreen(
                    state = Fixtures.driving(72.0),
                    boost = true,
                    showHint = showHint,
                    onHintShown = { hintShown++ },
                    onExit = { exits++ },
                )
            }
        }
    }

    @Test
    fun startsMirroredWithTheSpeed() {
        show(showHint = false)
        compose.onNodeWithTag(HUD_DIGITS_TAG, useUnmergedTree = true).assertTextEquals("72")
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).assertIsOn()
        compose.onNodeWithTag(HUD_HINT_TAG).assertDoesNotExist()
    }

    @Test
    fun firstVisitShowsTheHintOnce() {
        show(showHint = true)
        compose.onNodeWithTag(HUD_HINT_TAG).assertIsDisplayed()
        compose.waitForIdle()
        assertEquals(1, hintShown)
    }

    @Test
    fun mirrorToggleAndDoubleTapFlip() {
        show(showHint = false)
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).performClick()
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).assertIsOff()
        compose.onNodeWithTag(HUD_TAG).performTouchInput { doubleClick() }
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).assertIsOn()
    }

    @Test
    fun exitIsAlwaysThere() {
        show(showHint = false)
        compose.onNodeWithTag(HUD_EXIT_TAG).assertIsDisplayed().performClick()
        assertEquals(1, exits)
    }
}
