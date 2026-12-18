package app.plainoss.speedometer.state

import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.TripStats
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripCheckpointStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationFeed
import app.plainoss.speedometer.location.Satellites
import app.plainoss.speedometer.service.AlertSink
import app.plainoss.speedometer.session.SpeedSession
import app.plainoss.speedometer.trip.TripCheckpoint
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.FileSystem

class SpeedControllerTest {
    private val root = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "speed-controller-test-${Random.nextLong()}"
    private val scopes = mutableListOf<CoroutineScope>()
    private var elapsedMs = 100_000L
    private var wallMs = 1_800_000_000_000L

    @AfterTest
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        runCatching { FileSystem.SYSTEM.deleteRecursively(root, mustExist = false) }
    }

    private class FakeFeed : LocationFeed {
        var currentAccess = LocationAccess.Precise
        var enabled = true
        override fun access(): LocationAccess = currentAccess
        override fun isLocationEnabled(): Boolean = enabled
        override fun fixes(): Flow<LocationSample> = emptyFlow()
        override fun satellites(): Flow<Satellites> = emptyFlow()
    }

    private object NoAlerts : AlertSink {
        override fun vibrate() = Unit
        override fun chime() = Unit
    }

    private suspend fun createController(
        seedCheckpoint: TripCheckpoint? = null,
        feed: FakeFeed = FakeFeed(),
    ): SpeedController {
        FileSystem.SYSTEM.createDirectories(root)
        val checkpointsDir = (root / "checkpoint").toString()
        if (seedCheckpoint != null) {
            TripCheckpointStore(checkpointsDir).writeActive(seedCheckpoint)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        val settings = SettingsStore((root / "settings-${Random.nextLong()}.preferences_pb").toString()) { SpeedUnit.KMH }
        val trips = TripStore((root / "trips").toString())
        val session = SpeedSession(
            scope = scope,
            settingsStore = settings,
            tripStore = trips,
            checkpoints = TripCheckpointStore(checkpointsDir),
            feed = feed,
            alerts = NoAlerts,
            elapsedClock = { elapsedMs },
            wallClock = { wallMs },
        )
        withTimeout(5_000L) { session.ready.first { it } }
        return SpeedController(
            session = session,
            trips = trips,
            floatShowing = MutableStateFlow(false),
            scope = scope,
        )
    }

    private suspend fun awaitState(
        controller: SpeedController,
        predicate: (SpeedUiState) -> Boolean,
    ): SpeedUiState {
        return withTimeout(5_000L) {
            while (!predicate(controller.state.value)) {
                delay(10)
            }
            controller.state.value
        }
    }

    @Test
    fun locationGateMapsPermissionAndSwitch() {
        assertEquals(LocationGate.Ready, LocationGate.of(LocationAccess.Precise, asked = true, enabled = true))
        assertEquals(LocationGate.Off, LocationGate.of(LocationAccess.Precise, asked = true, enabled = false))
        assertEquals(LocationGate.Approximate, LocationGate.of(LocationAccess.Approximate, asked = true, enabled = true))
        assertEquals(LocationGate.Ask, LocationGate.of(LocationAccess.None, asked = false, enabled = true))
        assertEquals(LocationGate.Denied, LocationGate.of(LocationAccess.None, asked = true, enabled = true))
    }

    @Test
    fun recoveredPausedTripCanBeResumedOrEndedViaActions() = runBlocking {
        val checkpoint = TripCheckpoint(
            paused = true,
            startEpochMs = wallMs - 600_000L,
            savedAtEpochMs = wallMs - 60_000L,
            spanMs = 540_000L,
            stats = TripStats(distanceM = 3_200.0, movingMs = 480_000L, elapsedMs = 540_000L, maxMps = 20.0),
            bucketMs = 1_000L,
            series = emptyList(),
            overLimit = emptyList(),
        )
        val controller = createController(seedCheckpoint = checkpoint)
        val recovered = awaitState(controller) { it.speed.trip.status == TripStatus.Paused }
        assertEquals(3_200.0, recovered.speed.tripStats.distanceM)

        controller.dispatch(SpeedUiAction.ResumeTrip)
        val resumed = awaitState(controller) { it.speed.trip.status == TripStatus.Recording }
        assertEquals(TripStatus.Recording, resumed.speed.trip.status)

        elapsedMs += 30_000L
        wallMs += 30_000L
        controller.dispatch(SpeedUiAction.EndTrip)
        val ended = awaitState(controller) { it.finished != null && it.speed.trip.status == TripStatus.Idle }
        assertNotNull(ended.finished)
        assertEquals(570_000L, ended.finished?.summary?.durationMs)

        controller.dispatch(SpeedUiAction.SaveFinishedTrip)
        val saved = awaitState(controller) { it.finished == null && it.trips?.size == 1 }
        assertNull(saved.finished)
        assertEquals(1, saved.trips?.size)
    }

    @Test
    fun recoveredPausedTripCanAlsoBeEndedDirectly() = runBlocking {
        val checkpoint = TripCheckpoint(
            paused = false,
            startEpochMs = wallMs - 120_000L,
            savedAtEpochMs = wallMs - 10_000L,
            spanMs = 110_000L,
            stats = TripStats(distanceM = 1_000.0, movingMs = 100_000L, elapsedMs = 110_000L, maxMps = 15.0),
            bucketMs = 1_000L,
            series = emptyList(),
            overLimit = emptyList(),
        )
        val controller = createController(seedCheckpoint = checkpoint)
        awaitState(controller) { it.speed.trip.status == TripStatus.Paused }

        controller.dispatch(SpeedUiAction.EndTrip)
        val ended = awaitState(controller) { it.finished != null && it.speed.trip.status == TripStatus.Idle }
        assertEquals(1_000.0, ended.finished?.summary?.distanceM)
    }

    @Test
    fun unitStyleLimitAndStartTripEffectWork() {
        runBlocking {
            val controller = createController()
            controller.dispatch(SpeedUiAction.SetUnit(SpeedUnit.MPH))
            controller.dispatch(SpeedUiAction.SetGaugeStyle(GaugeStyle.Dial))
            controller.dispatch(SpeedUiAction.SetLimitInUnit(55))
            val updated = awaitState(controller) {
                it.speed.settings.unit == SpeedUnit.MPH &&
                    it.app.gaugeStyle == GaugeStyle.Dial &&
                    it.speed.settings.limitInUnit == 55
            }
            assertEquals(55, updated.speed.settings.limitInUnit)

            controller.dispatch(SpeedUiAction.StartTrip)
            val effect = withTimeout(5_000L) { controller.effects.first() }
            assertTrue(effect is SpeedUiEffect.TripStarted)
            awaitState(controller) { it.speed.trip.status == TripStatus.Recording }
        }
    }
}
