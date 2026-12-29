package app.plainoss.speedometer.data

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.state.SpeedSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsCodecTest {
    @Test
    fun emptyStoreGivesDefaultsWithTheRegionUnit() {
        val read = SettingsCodec.read(emptyPreferences(), SpeedUnit.MPH)
        assertEquals(SpeedSettings(unit = SpeedUnit.MPH), read.speed)
        assertEquals(AppSettings(), read.app)
        assertEquals(0.0, read.odometerM)
    }

    @Test
    fun everyFieldRoundTrips() {
        val speed = SpeedSettings(
            unit = SpeedUnit.KNOTS,
            limitMps = SpeedUnit.KNOTS.toMps(25.0),
            alertVibrate = false,
            alertChime = true,
            autoTrip = false,
            autoPause = false,
        )
        val app = AppSettings(
            gaugeStyle = GaugeStyle.Tape,
            speedOnly = true,
            trueBlack = false,
            keepScreenOn = false,
            hudBoost = false,
            saveHistory = false,
            floatShape = FloatShape.Round,
            floatSize = FloatSize.Large,
            floatOpacity = 0.75f,
            floatX = 1f,
            floatY = 0.4f,
            floatExplainerSeen = true,
            hudHintSeen = true,
            locationAsked = true,
            notificationsAsked = true,
        )
        val prefs = mutablePreferencesOf()
        SettingsCodec.writeSpeed(prefs, speed)
        SettingsCodec.writeApp(prefs, app)
        SettingsCodec.writeOdometer(prefs, 12_483_600.0)

        val read = SettingsCodec.read(prefs, SpeedUnit.KMH)
        assertEquals(speed, read.speed)
        assertEquals(app, read.app)
        assertEquals(12_483_600.0, read.odometerM)
    }

    @Test
    fun turningTheAlertOffRemovesTheLimit() {
        val prefs = mutablePreferencesOf()
        SettingsCodec.writeSpeed(prefs, SpeedSettings(limitMps = 22.0))
        SettingsCodec.writeSpeed(prefs, SpeedSettings(limitMps = null))
        assertNull(SettingsCodec.read(prefs, SpeedUnit.KMH).speed.limitMps)
        assertNull(prefs[SettingsCodec.Keys.limitMps])
    }

    @Test
    fun clearingTheFloatPositionRemovesIt() {
        val prefs = mutablePreferencesOf()
        SettingsCodec.writeApp(prefs, AppSettings(floatX = 0f, floatY = 0.5f))
        SettingsCodec.writeApp(prefs, AppSettings())
        val app = SettingsCodec.read(prefs, SpeedUnit.KMH).app
        assertNull(app.floatX)
        assertNull(app.floatY)
    }

    @Test
    fun invalidStoredValuesFallBackSafely() {
        val prefs = mutablePreferencesOf(
            SettingsCodec.Keys.unit to "LIGHTSPEED",
            SettingsCodec.Keys.gaugeStyle to "Hologram",
            SettingsCodec.Keys.floatShape to "",
            SettingsCodec.Keys.floatOpacity to 0.1f,
            SettingsCodec.Keys.floatX to 3f,
            SettingsCodec.Keys.floatY to Float.NaN,
            SettingsCodec.Keys.limitMps to -4.0,
            SettingsCodec.Keys.odometer to Double.NaN,
        )
        val read = SettingsCodec.read(prefs, SpeedUnit.KMH)
        assertEquals(SpeedUnit.KMH, read.speed.unit)
        assertNull(read.speed.limitMps)
        assertEquals(GaugeStyle.Numeral, read.app.gaugeStyle)
        assertEquals(FloatShape.Pill, read.app.floatShape)
        assertEquals(AppSettings.MIN_FLOAT_OPACITY, read.app.floatOpacity)
        assertEquals(1f, read.app.floatX)
        assertNull(read.app.floatY)
        assertEquals(0.0, read.odometerM)
    }

    @Test
    fun opacityIsClampedWhenWritten() {
        val prefs = mutablePreferencesOf()
        SettingsCodec.writeApp(prefs, AppSettings(floatOpacity = 2f))
        assertEquals(1f, SettingsCodec.read(prefs, SpeedUnit.KMH).app.floatOpacity)
    }
}
