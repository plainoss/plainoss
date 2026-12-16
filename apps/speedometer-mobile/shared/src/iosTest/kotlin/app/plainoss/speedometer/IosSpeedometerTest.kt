package app.plainoss.speedometer

import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.format.FormatStrings
import app.plainoss.speedometer.format.SpeedFormat
import app.plainoss.speedometer.platform.epochMs
import app.plainoss.speedometer.platform.uptimeMs
import app.plainoss.speedometer.state.SpeedUiAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Foundation.timeIntervalSinceReferenceDate

class IosSpeedometerTest {
    private fun pumpUntil(timeoutSeconds: Double = 5.0, condition: () -> Boolean) {
        val deadline = NSDate().timeIntervalSinceReferenceDate + timeoutSeconds
        while (!condition() && NSDate().timeIntervalSinceReferenceDate < deadline) {
            NSRunLoop.currentRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.01))
        }
        assertTrue(condition(), "Timed out waiting for IosSpeedometer state")
    }

    @Test
    fun clocksReturnPositiveMonotonicValues() {
        val t0 = uptimeMs()
        val t1 = uptimeMs()
        assertTrue(t0 > 0)
        assertTrue(t1 >= t0)
        assertTrue(epochMs() > 1_700_000_000_000L)
    }

    @Test
    fun iosSpeedometerStoreInitializesAndHandlesActions() {
        IosSpeedometer.configureRegion("US")
        val store = IosSpeedometer.store
        pumpUntil { store.state.value.ready }

        val initialUnit = store.state.value.speed.settings.unit
        store.dispatch(SpeedUiAction.SetUnit(SpeedUnit.KNOTS))
        pumpUntil { store.state.value.speed.settings.unit == SpeedUnit.KNOTS }
        assertEquals(SpeedUnit.KNOTS, store.state.value.speed.settings.unit)

        store.dispatch(SpeedUiAction.SetUnit(initialUnit))
        pumpUntil { store.state.value.speed.settings.unit == initialUnit }
    }

    @Test
    fun speedFormatFormatsNumbersOnIos() {
        val format = SpeedFormat(
            FormatStrings(
                kmh = "km/h",
                mph = "mph",
                knots = "kn",
                km = "km",
                mi = "mi",
                nmi = "nmi",
                m = "m",
                ft = "ft",
                valueUnit = "%1\$s %2\$s",
                heading = "%1\$s° %2\$s",
                compass = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW"),
            ),
            languageTag = "en-US",
        )
        assertEquals("72 km/h", format.speed(72, SpeedUnit.KMH))
        assertEquals("1:05", format.duration(65_000L))
    }
}
