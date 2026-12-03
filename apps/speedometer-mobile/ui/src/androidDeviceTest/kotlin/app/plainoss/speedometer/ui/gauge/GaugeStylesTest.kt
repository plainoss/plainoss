package app.plainoss.speedometer.ui.gauge

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every gauge style in the states that matter: under, over, stale, blank, and other units. */
@RunWith(AndroidJUnit4::class)
class GaugeStylesTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf<SpeedState>(Fixtures.searching())
    private var style by mutableStateOf(GaugeStyle.Dial)

    private var fontScale by mutableStateOf(1f)
    private var started = false

    /** Sets the content once; later calls only swap the state, style and font scale. */
    private fun show(initial: SpeedState, gaugeStyle: GaugeStyle, scale: Float = 1f) {
        state = initial
        style = gaugeStyle
        fontScale = scale
        if (!started) {
            started = true
            compose.setContent {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                    SpeedTheme {
                        Gauge(style, GaugeModel.from(state), Modifier.size(360.dp, 520.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private val drawnStyles = listOf(GaugeStyle.Dial, GaugeStyle.Tape, GaugeStyle.Ambient)

    @Test
    fun underTheLimitShowsTheSpeed() {
        for (s in drawnStyles) {
            show(Fixtures.driving(kmh = 72.0, limitKmh = 100), s)
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72").assertIsDisplayed()
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertContentDescriptionEquals("72 kilometres per hour")
        }
    }

    @Test
    fun blankShowsTheDashNotZero() {
        for (s in drawnStyles) {
            show(Fixtures.searching(), s)
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("–")
        }
    }

    @Test
    fun staleKeepsTheLastSpeedThenBlanks() {
        for (s in drawnStyles) {
            val driving = Fixtures.driving(kmh = 72.0)
            show(Fixtures.aged(driving, 4_000), s)
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72")
            state = Fixtures.aged(driving, 7_000)
            compose.waitForIdle()
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("–")
        }
    }

    @Test
    fun overTheLimitKeepsTheNumberAndSaysByHowMuch() {
        show(Fixtures.driving(kmh = 72.0, limitKmh = 60), GaugeStyle.Ambient)
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72")
        compose.onNodeWithTag(AMBIENT_DELTA_TAG).assertTextContains("12 over limit")
        state = Fixtures.driving(kmh = 50.0, limitKmh = 60)
        compose.waitForIdle()
        compose.onNodeWithTag(AMBIENT_DELTA_TAG).assertTextContains("10 under limit")
    }

    @Test
    fun otherUnitsConvert() {
        for (s in drawnStyles) {
            show(Fixtures.driving(kmh = 100.0, unit = SpeedUnit.MPH), s)
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("62")
            state = Fixtures.driving(kmh = 100.0, unit = SpeedUnit.KNOTS)
            compose.waitForIdle()
            compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("54")
        }
    }

    @Test
    fun digitsKeepTheirSizeAtLargeFontScale() {
        for (s in drawnStyles) {
            show(Fixtures.driving(kmh = 72.0), s, scale = 1f)
            val normal = compose.onNodeWithTag(SPEED_DIGITS_TAG).fetchSemanticsNode().size
            show(Fixtures.driving(kmh = 72.0), s, scale = 2f)
            val large = compose.onNodeWithTag(SPEED_DIGITS_TAG).fetchSemanticsNode().size
            assertEquals("$s digits changed with the font scale", normal, large)
        }
    }

    @Test
    fun onlyNumeralUsesTheLimitBar() {
        assertFalse(GaugeStyle.Dial.usesLimitBar())
        assertFalse(GaugeStyle.Tape.usesLimitBar())
        assertFalse(GaugeStyle.Ambient.usesLimitBar())
        assert(GaugeStyle.Numeral.usesLimitBar())
    }
}
