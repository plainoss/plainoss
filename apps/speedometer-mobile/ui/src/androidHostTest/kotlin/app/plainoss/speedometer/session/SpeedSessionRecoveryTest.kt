package app.plainoss.speedometer.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.TripStats
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripCheckpointStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationFeed
import app.plainoss.speedometer.location.Satellites
import app.plainoss.speedometer.service.AlertSink
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.TripStatus
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath

/**
 * The trip survives the process being killed: each "process" is a fresh [SpeedSession] on
 * the same files with its own scope, cancelled to simulate the kill.
 */
class SpeedSessionRecoveryTest {
    private val dir: File = Files.createTempDirectory("session").toFile()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scopes = ArrayList<CoroutineScope>()
    private var elapsedMs = 50_000_000L
    private var wallMs = 1_800_000_000_000L
    private var processes = 0

    private val active = File(dir, "checkpoint/active.txt")
    private val finished = File(dir, "checkpoint/finished.txt")

    @AfterTest
    fun cleanUp() {
        scopes.forEach { it.cancel() }
        main.close()
        dir.deleteRecursively()
    }

    private object NoFeed : LocationFeed {
        override fun access() = LocationAccess.None
        override fun isLocationEnabled() = true
        override fun fixes(): Flow<LocationSample> = emptyFlow()
        override fun satellites(): Flow<Satellites> = emptyFlow()
    }

    private object NoAlerts : AlertSink {
        override fun vibrate() = Unit
        override fun chime() = Unit
    }

    /** Starts a "process": a new session reading what the previous ones left on disk. */
    private suspend fun launch(): SpeedSession {
        val scope = CoroutineScope(SupervisorJob() + main).also { scopes += it }
        val dataScope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        // A fresh settings file per process: DataStore allows one instance per file.
        val settings = SettingsStore(PreferenceDataStoreFactory.create(scope = dataScope) { File(dir, "settings-${processes++}.preferences_pb") }) { SpeedUnit.KMH }
        val session = withContext(main) {
            SpeedSession(scope, settings, TripStore(File(dir, "trips").toOkioPath()), TripCheckpointStore(File(dir, "checkpoint").toOkioPath()), NoFeed, NoAlerts, { elapsedMs }, { wallMs })
        }
        withTimeout(TIMEOUT_MS) { session.ready.first { it } }
        return session
    }

    private fun kill(session: SpeedSession) {
        scopes.forEach { it.cancel() }
        scopes.clear()
        check(session.live.value.not())
    }

    private suspend fun eventually(what: String, condition: () -> Boolean) {
        withTimeout(TIMEOUT_MS) {
            while (!condition()) delay(10)
        }
        assertTrue(condition(), what)
    }

    private suspend fun <T> onMain(block: suspend () -> T): T = withContext(main) { block() }

    /** Starts a trip and pretends it covered 2 km in 3 minutes. */
    private suspend fun SpeedSession.driveTrip() = onMain {
        startTrip()
        elapsedMs += 180_000
        wallMs += 180_000
        update { s ->
            val ticked = SpeedActions.onTick(s, elapsedMs)
            ticked.copy(trip = ticked.trip.copy(stats = ticked.tripStats.copy(distanceM = 2_000.0, movingMs = 170_000)))
        }
        checkpoint()
    }

    @Test
    fun runningTripComesBackPausedAfterAKillAndReboot() = runBlocking {
        val first = launch()
        first.driveTrip()
        eventually("checkpoint written") { active.isFile && active.readText().contains("distance=2000.00") }
        assertTrue(active.readText().lines().none { it.startsWith("lat") || it.startsWith("lon") })
        kill(first)

        // Reboot: the elapsed clock starts over; 20 minutes passed.
        elapsedMs = 30_000
        wallMs += 20 * 60_000
        val second = launch()
        val trip = second.state.value.trip
        assertEquals(TripStatus.Paused, trip.status)
        assertEquals(TripStats(distanceM = 2_000.0, movingMs = 170_000, elapsedMs = 180_000), trip.stats)

        onMain { second.resumeTrip() }
        elapsedMs += 60_000
        wallMs += 60_000
        val ended = assertNotNull(onMain { second.endTrip() })
        assertEquals(240_000L, ended.summary.durationMs, "three minutes before the kill plus one after")
        assertEquals(wallMs - 180_000 - 20 * 60_000 - 60_000, ended.summary.startEpochMs)
        eventually("active checkpoint cleared, summary kept") { !active.exists() && finished.isFile }
        kill(second)

        // Killed on the summary screen: it comes back once, then Save clears it.
        wallMs += 60_000
        val third = launch()
        assertEquals(ended.summary.copy(series = emptyList()), third.finished.value?.summary?.copy(series = emptyList()))
        assertNotNull(onMain { third.saveFinished() })
        eventually("summary checkpoint cleared") { !finished.exists() }
        assertEquals(1, File(dir, "trips").listFiles()!!.count { it.name.endsWith(".txt") })
    }

    @Test
    fun staleTripIsSavedToHistory() = runBlocking {
        val first = launch()
        first.driveTrip()
        eventually("checkpoint written") { active.isFile }
        kill(first)

        wallMs += 3 * 3_600_000L
        val second = launch()
        assertEquals(TripStatus.Idle, second.state.value.trip.status)
        assertNull(second.finished.value)
        val saved = assertNotNull(File(dir, "trips").listFiles()?.singleOrNull { it.name.endsWith(".txt") })
        assertTrue(saved.readText().contains("distance=2000.00"))
        eventually("checkpoint cleared") { !active.exists() }
    }

    @Test
    fun discardingTheSummaryForgetsTheTrip() = runBlocking {
        val first = launch()
        first.driveTrip()
        onMain { first.endTrip() }
        eventually("summary kept") { finished.isFile && !active.exists() }
        onMain { first.discardFinished() }
        eventually("summary cleared") { !finished.exists() }
        kill(first)

        val second = launch()
        assertNull(second.finished.value)
        assertEquals(TripStatus.Idle, second.state.value.trip.status)
        assertTrue(File(dir, "trips").listFiles().orEmpty().isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
