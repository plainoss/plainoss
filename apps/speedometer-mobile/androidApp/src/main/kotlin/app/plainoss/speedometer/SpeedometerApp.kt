package app.plainoss.speedometer

import android.app.Application
import android.content.Context
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.AndroidLocationFeed
import app.plainoss.speedometer.service.AlertPlayer
import app.plainoss.speedometer.session.SpeedSession
import app.plainoss.speedometer.surface.Surfaces
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Owns the single [SpeedSession] and the stores every surface shares. */
class SpeedometerApp : Application() {
    /** Lives as long as the process; work here is light and main-thread friendly. */
    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    val settingsStore: SettingsStore by lazy { SettingsStore.create(this) }

    val tripStore: TripStore by lazy { TripStore(File(filesDir, "trips")) }

    val session: SpeedSession by lazy {
        SpeedSession(appScope, settingsStore, tripStore, AndroidLocationFeed(this), AlertPlayer(this))
    }

    val surfaces: Surfaces by lazy { Surfaces.create(this) }
}

/** The application object from any context. */
val Context.speedometerApp: SpeedometerApp get() = applicationContext as SpeedometerApp
