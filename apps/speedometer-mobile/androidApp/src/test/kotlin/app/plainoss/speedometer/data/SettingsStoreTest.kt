package app.plainoss.speedometer.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.state.SpeedSettings
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest

class SettingsStoreTest {
    private val dir: File = Files.createTempDirectory("settings").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun store(defaultUnit: SpeedUnit = SpeedUnit.KMH) = SettingsStore(
        PreferenceDataStoreFactory.create(scope = scope) { File(dir, "test.preferences_pb") },
    ) { defaultUnit }

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun savesAndLoadsEachPartIndependently() = runTest {
        val store = store(SpeedUnit.MPH)
        assertEquals(SpeedUnit.MPH, store.load().speed.unit)

        store.saveSpeed(SpeedSettings(unit = SpeedUnit.KMH, limitMps = 50 / 3.6, alertChime = true))
        store.saveApp(AppSettings(gaugeStyle = GaugeStyle.Dial, locationAsked = true))
        store.saveOdometer(1234.5)

        val loaded = store.load()
        assertEquals(SpeedSettings(unit = SpeedUnit.KMH, limitMps = 50 / 3.6, alertChime = true), loaded.speed)
        assertEquals(AppSettings(gaugeStyle = GaugeStyle.Dial, locationAsked = true), loaded.app)
        assertEquals(1234.5, loaded.odometerM)
    }

    @Test
    fun savingAppSettingsKeepsSpeedSettingsAndOdometer() = runTest {
        val store = store()
        store.saveSpeed(SpeedSettings(unit = SpeedUnit.KNOTS))
        store.saveOdometer(99.0)
        store.saveApp(AppSettings(speedOnly = true))
        val loaded = store.load()
        assertEquals(SpeedUnit.KNOTS, loaded.speed.unit)
        assertEquals(99.0, loaded.odometerM)
        assertEquals(true, loaded.app.speedOnly)
    }
}
