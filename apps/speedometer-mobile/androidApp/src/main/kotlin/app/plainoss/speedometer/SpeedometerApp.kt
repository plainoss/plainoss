package app.plainoss.speedometer

import android.app.Application
import android.content.Context
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripCheckpointStore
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

    private val sessionLazy = lazy {
        SpeedSession(
            appScope,
            settingsStore,
            tripStore,
            TripCheckpointStore(File(filesDir, "checkpoint")),
            AndroidLocationFeed(this),
            AlertPlayer(this),
        )
    }

    val session: SpeedSession by sessionLazy

    val surfaces: Surfaces by lazy { Surfaces.create(this) }

    /** The process may be killed next: save the trip in progress (a no-op when there is none). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (sessionLazy.isInitialized()) session.checkpoint()
    }
}

/** The application object from any context. */
val Context.speedometerApp: SpeedometerApp get() = applicationContext as SpeedometerApp
