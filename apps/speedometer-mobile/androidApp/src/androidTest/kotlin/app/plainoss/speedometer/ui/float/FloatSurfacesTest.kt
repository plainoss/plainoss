package app.plainoss.speedometer.ui.float

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.FloatShape
import app.plainoss.speedometer.data.FloatSize
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FloatSurfacesTest {
    @get:Rule
    val compose = createComposeRule()

    private fun widget(model: GaugeModel, shape: FloatShape = FloatShape.Pill, size: FloatSize = FloatSize.Medium, calls: MutableList<String> = mutableListOf()) {
        compose.setContent {
            SpeedTheme {
                FloatWidget(
                    model,
                    shape,
                    size,
                    onExpand = { calls += "expand" },
                    onStyle = { calls += "style" },
                    onClose = { calls += "close" },
                )
            }
        }
    }

    @Test
    fun pillShowsSpeedAndSpeaksIt() {
        widget(GaugeModel.from(Fixtures.driving(72.0)))
        compose.onNodeWithTag(FLOAT_WIDGET_TAG)
            .assertIsDisplayed()
            .assertWidthIsEqualTo(104.dp)
            .assertHeightIsEqualTo(48.dp)
            .assertContentDescriptionContains("72 kilometres per hour", substring = true)
    }

    @Test
    fun roundIsACircleOfTheChosenSize() {
        widget(GaugeModel.from(Fixtures.driving(72.0)), shape = FloatShape.Round, size = FloatSize.Large)
        compose.onNodeWithTag(FLOAT_WIDGET_TAG).assertWidthIsEqualTo(76.dp).assertHeightIsEqualTo(76.dp)
    }

    @Test
    fun overTheLimitSaysByHowMuch() {
        widget(GaugeModel.from(Fixtures.driving(72.0, limitKmh = 60)))
        compose.onNodeWithTag(FLOAT_WIDGET_TAG).assertContentDescriptionContains("12 over the limit", substring = true)
    }

    @Test
    fun staleShowsADash() {
        widget(GaugeModel.from(Fixtures.aged(Fixtures.driving(72.0), 7_000)))
        compose.onNodeWithTag(FLOAT_WIDGET_TAG).assertContentDescriptionContains("No GPS speed", substring = true)
    }

    @Test
    fun screenReaderActionsReachTheOverlay() {
        val calls = mutableListOf<String>()
        widget(GaugeModel.from(Fixtures.driving(72.0)), calls = calls)
        compose.onNodeWithTag(FLOAT_WIDGET_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag(FLOAT_WIDGET_TAG).performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(listOf("expand", "style"), calls)
    }

    @Test
    fun miniCardShowsLimitTripAndButtons() {
        val calls = mutableListOf<String>()
        compose.setContent {
            SpeedTheme {
                FloatCard(
                    GaugeModel.from(Fixtures.driving(72.0, limitKmh = 80)),
                    tripDistance = "3.4 km",
                    onOpen = { calls += "open" },
                    onClose = { calls += "close" },
                )
            }
        }
        compose.onNodeWithTag(FLOAT_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithTag(FLOAT_DIGITS_TAG, useUnmergedTree = true).assertTextEquals("72")
        compose.onNodeWithText("Limit 80 km/h").assertIsDisplayed()
        compose.onNodeWithText("Trip 3.4 km").assertIsDisplayed()
        compose.onNodeWithText("Open app").performClick()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("open", "close"), calls)
    }

    @Test
    fun miniCardWithoutAlert() {
        compose.setContent {
            SpeedTheme {
                FloatCard(GaugeModel.from(Fixtures.driving(72.0)), tripDistance = "0.0 km", onOpen = {}, onClose = {})
            }
        }
        compose.onNodeWithText("No speed alert").assertIsDisplayed()
    }

    @Test
    fun stylePanelAppliesChoices() {
        var settings by mutableStateOf(AppSettings())
        compose.setContent {
            SpeedTheme {
                FloatStylePanel(
                    settings,
                    onShape = { settings = settings.copy(floatShape = it) },
                    onSize = { settings = settings.copy(floatSize = it) },
                    onOpacity = { settings = settings.copy(floatOpacity = it) },
                    onDone = {},
                )
            }
        }
        compose.onNodeWithText("90%").assertIsDisplayed()
        compose.onNodeWithText("Pill").assertIsSelected()
        compose.onNodeWithText("Round").performClick()
        compose.onNodeWithText("L").performClick()
        compose.waitForIdle()
        assertEquals(FloatShape.Round, settings.floatShape)
        assertEquals(FloatSize.Large, settings.floatSize)
    }
}
