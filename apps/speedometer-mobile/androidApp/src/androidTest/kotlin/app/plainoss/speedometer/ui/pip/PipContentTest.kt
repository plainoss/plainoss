package app.plainoss.speedometer.ui.pip

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PipContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tinyWideWindowStillShowsTheDigits() {
        compose.setContent {
            SpeedTheme { PipContent(Fixtures.driving(128.0, limitKmh = 100), Modifier.size(160.dp, 80.dp)) }
        }
        compose.onNodeWithTag(PIP_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PIP_DIGITS_TAG, useUnmergedTree = true)
            .assertTextEquals("128")
            .assertContentDescriptionEquals("128 kilometres per hour")
            .assertIsDisplayed()
    }

    @Test
    fun staleShowsADash() {
        compose.setContent {
            SpeedTheme { PipContent(Fixtures.aged(Fixtures.driving(72.0), 7_000), Modifier.size(200.dp, 100.dp)) }
        }
        compose.onNodeWithTag(PIP_DIGITS_TAG, useUnmergedTree = true).assertTextEquals("–")
    }
}
