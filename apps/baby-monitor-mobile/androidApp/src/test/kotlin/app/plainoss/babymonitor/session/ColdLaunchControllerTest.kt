package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.noise.SoundClassifier
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.IceServer
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.Battery
import app.plainoss.babymonitor.platform.CameraInfo
import app.plainoss.babymonitor.platform.DeviceKeyStore
import app.plainoss.babymonitor.platform.DevicePlatform
import app.plainoss.babymonitor.platform.KeyValueStore
import app.plainoss.babymonitor.platform.MediaPlatform
import app.plainoss.babymonitor.platform.Notifier
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.Permissions
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.platform.SessionHost
import app.plainoss.babymonitor.platform.SoundPlatform
import app.plainoss.babymonitor.ui.capitalizeSentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ColdLaunchControllerTest {
    private class CountingStore : KeyValueStore {
        val data = mutableMapOf<String, String>()
        var gets = 0
        override fun get(key: String): String? {
            gets++
            return data[key]
        }
        override fun put(key: String, value: String) {
            data[key] = value
        }
        override fun remove(key: String) {
            data.remove(key)
        }
    }

    private class CountingPlatform : Platform {
        val plainStore = CountingStore()
        val secureStore = CountingStore()
        var keyCalls = 0
        val deviceKey = object : DeviceKey {
            override val publicKey: String = "pub-test"
            override fun sign(message: String): String = "sig-test"
        }

        override val media: MediaPlatform = object : MediaPlatform {
            override fun createPeer(config: PeerConfig, listener: PeerListener): Peer =
                error("unused")
            override fun startNurseryMic(onPcm: (ShortArray, Int) -> Unit): Boolean = false
            override fun stopNurseryMic() = Unit
            override fun localPreviewHandle(): Any? = null
            override val cameras: CameraInfo = CameraInfo(hasBack = false, hasFront = false, hasTorch = false)
            override fun setCameraFacing(front: Boolean) = Unit
            override fun setTorch(on: Boolean) = Unit
        }
        override val sound: SoundPlatform = object : SoundPlatform {
            override fun startAlarm(kind: AlarmKind) = Unit
            override fun stopAlarm() = Unit
            override fun chime(kind: AlarmKind) = Unit
        }
        override val device: DevicePlatform = object : DevicePlatform {
            override val battery: StateFlow<Battery> = MutableStateFlow(Battery(90, false))
            override val online: StateFlow<Boolean> = MutableStateFlow(true)
            override val networkChanges: StateFlow<Long> = MutableStateFlow(0L)
            override val deviceName: String = "Test Phone"
            override fun keepScreenOn(on: Boolean) = Unit
            override fun setScreenBrightness(level: Float?) = Unit
            override fun vibrate(pattern: LongArray) = Unit
            override fun nowMs(): Long = 1_700_000_000_000L
        }
        override val storage: KeyValueStore = plainStore
        override val secure: KeyValueStore = secureStore
        override val keys: DeviceKeyStore = object : DeviceKeyStore {
            override fun getOrCreate(): DeviceKey {
                keyCalls++
                return deviceKey
            }
            override fun delete() = Unit
        }
        override val session: SessionHost = object : SessionHost {
            override fun startNursery(babyName: String) = Unit
            override fun updateNursery(cameraOn: Boolean) = Unit
            override fun startParent(babyName: String) = Unit
            override fun stop() = Unit
        }
        override val notifier: Notifier = object : Notifier {
            override fun showAlert(title: String, body: String, kind: AlarmKind) = Unit
            override fun clearAlert() = Unit
            override fun showPairingRequest(title: String, body: String) = Unit
            override fun clearPairingRequest() = Unit
        }
        override val permissions: Permissions = object : Permissions {
            override fun has(permission: Permission): Boolean = false
            override fun request(permission: Permission, callback: (Boolean) -> Unit) = callback(false)
            override fun canAskAgain(permission: Permission): Boolean = true
            override fun openAppSettings() = Unit
            override fun batteryOptimized(): Boolean? = false
            override fun requestBatteryExemption() = Unit
            override fun fullScreenAlertsAllowed(): Boolean? = true
            override fun requestFullScreenAlerts() = Unit
        }
        override val classifier: SoundClassifier = object : SoundClassifier {
            override fun start(onScores: (app.plainoss.babymonitor.noise.ClassifierScores) -> Unit): Boolean = false
            override fun feed(pcm: ShortArray, count: Int) = Unit
            override fun stop() = Unit
        }
    }

    @Test
    fun deferredColdLaunchSkipsHttpStorageAndKeystoreOnConstructorThread() {
        val platform = CountingPlatform()
        var httpInits = 0
        val testDispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val controller = AppController(
                scope = scope,
                platform = platform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = {
                    httpInits++
                    error("httpProvider must not run synchronously during cold launch")
                },
                deferInitialLoad = true,
                ioDispatcher = testDispatcher,
            )
            // Frame-1 constructor work stays completely free of OkHttp/SSLContext, Keystore, and SharedPreferences I/O.
            assertEquals(0, httpInits)
            assertEquals(0, platform.keyCalls)
            assertEquals(0, platform.plainStore.gets)
            assertEquals(0, platform.secureStore.gets)
            assertNull(controller.state.value.pairings.nursery)

            // Deferred IO hydration warms storage, HTTP client, and device key asynchronously off the main thread.
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals(1, httpInits)
            assertEquals(1, platform.keyCalls)
            assertEquals(true, platform.plainStore.gets > 0)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unpairingLastParentPhoneClearsNurseryRoom() = runBlocking {
        val platform = CountingPlatform()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AppController(
                scope = scope,
                platform = platform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = { error("no network needed") },
                deferInitialLoad = false,
            )
            controller.store.updatePairings {
                it.copy(
                    nursery = NurseryRoom(
                        serverUrl = "https://example.test",
                        roomId = "room-1",
                        myDeviceId = "baby-1",
                        devices = listOf(DeviceInfo(id = "parent-1", pub = "pub-1", name = "Mom")),
                        createdAt = 1L,
                    )
                )
            }
            controller.unpairParentPhone("parent-1")
            assertNull(controller.store.pairings.nursery)
            assertNull(controller.state.value.pairings.nursery)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sentenceCapitalizerCapitalizesUnnamedBabyHeadlines() {
        assertEquals("Your baby is crying", "your baby is crying".capitalizeSentence())
        assertEquals("Your baby is making sounds", "your baby is making sounds".capitalizeSentence())
        assertEquals("Mila is crying", "Mila is crying".capitalizeSentence())
        assertEquals("", "".capitalizeSentence())
    }

    @Test
    fun awaitHydratedDeliversPreSeededPairingsBeforeModeRouting() = runBlocking {
        val platform = CountingPlatform()
        val seededStore = AppStore(platform.storage, platform.secure)
        seededStore.updatePairings {
            it.copy(
                parents = listOf(
                    ParentPairing(
                        serverUrl = "https://example.test",
                        roomId = "room-seeded",
                        myDeviceId = "parent-1",
                        babyDeviceId = "baby-1",
                        babyName = "Mila",
                        pairKey = "k",
                    )
                )
            )
        }
        platform.plainStore.gets = 0
        platform.secureStore.gets = 0

        val testDispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val controller = AppController(
                scope = scope,
                platform = platform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = { error("unused") },
                deferInitialLoad = true,
                ioDispatcher = testDispatcher,
            )
            assertFalse(controller.state.value.hydrated)
            assertTrue(controller.state.value.pairings.parents.isEmpty())

            val waiter = scope.launch { controller.awaitHydrated() }
            testDispatcher.scheduler.advanceUntilIdle()
            waiter.join()

            assertTrue(controller.state.value.hydrated)
            assertEquals(1, controller.state.value.pairings.parents.size)
            assertEquals("Mila", controller.state.value.pairings.parents.first().babyName)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun concurrentUpdateSettingsDuringDeferredHydrationIsNotOverwritten() = runBlocking {
        val platform = CountingPlatform()
        val preStore = AppStore(platform.storage, platform.secure)
        preStore.settings = Settings(nightMode = "off")
        preStore.session = RunningSession(
            mode = PhoneMode.PARENT,
            roomId = "room-1",
            startedAt = 10L,
            aliveAt = 10L,
        )

        val testDispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val controller = AppController(
                scope = scope,
                platform = platform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = { error("unused") },
                deferInitialLoad = true,
                ioDispatcher = testDispatcher,
            )
            // User changes settings & dismisses interrupted notice before background hydration runs.
            controller.dismissInterrupted()
            controller.updateSettings { it.copy(nightMode = "on") }

            testDispatcher.scheduler.advanceUntilIdle()

            assertTrue(controller.state.value.hydrated)
            assertEquals("on", controller.state.value.settings.nightMode)
            assertNull(controller.state.value.interrupted)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun concurrentKeyReadsInvokeKeystoreOnlyOnce() {
        val base = CountingPlatform()
        val slowKeysPlatform = object : Platform by base {
            override val keys: DeviceKeyStore = object : DeviceKeyStore {
                override fun getOrCreate(): DeviceKey {
                    Thread.sleep(25)
                    return base.keys.getOrCreate()
                }
                override fun delete() = base.keys.delete()
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pool = Executors.newFixedThreadPool(6)
        try {
            val controller = AppController(
                scope = scope,
                platform = slowKeysPlatform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = { error("unused") },
                deferInitialLoad = false,
            )
            val start = CountDownLatch(1)
            val done = CountDownLatch(6)
            val observed = java.util.Collections.synchronizedSet(mutableSetOf<DeviceKey>())
            repeat(6) {
                pool.submit {
                    start.await()
                    observed.add(controller.deviceKey())
                    done.countDown()
                }
            }
            start.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(1, base.keyCalls)
            assertEquals(1, observed.size)
        } finally {
            pool.shutdownNow()
            scope.cancel()
        }
    }

    @Test
    fun awaitHydratedDoesNotBlockOnSlowHttpOrKeystoreWarmup() = runBlocking {
        val base = CountingPlatform()
        val warmupGate = CountDownLatch(1)
        val slowPlatform = object : Platform by base {
            override val keys: DeviceKeyStore = object : DeviceKeyStore {
                override fun getOrCreate(): DeviceKey {
                    warmupGate.await(5, TimeUnit.SECONDS)
                    return base.keys.getOrCreate()
                }
                override fun delete() = base.keys.delete()
            }
        }
        val seededStore = AppStore(base.storage, base.secure)
        seededStore.settings = Settings(nightMode = "on")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val controller = AppController(
                scope = scope,
                platform = slowPlatform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = {
                    warmupGate.await(5, TimeUnit.SECONDS)
                    error("warmup finished")
                },
                deferInitialLoad = true,
                ioDispatcher = Dispatchers.IO,
            )
            // Must finish state hydration promptly even while HTTP and Keystore warm-up remain blocked.
            kotlinx.coroutines.withTimeout(2_000) {
                controller.awaitHydrated()
            }
            assertTrue(controller.state.value.hydrated)
            assertEquals("on", controller.state.value.settings.nightMode)
        } finally {
            warmupGate.countDown()
            scope.cancel()
        }
    }

    @Test
    fun earlyReturnAfterDeferredLaunchStillHydratesAndClearsMismatchedServerPairings() = runBlocking {
        val platform = CountingPlatform()
        val seededStore = AppStore(platform.storage, platform.secure)
        seededStore.settings = Settings(nightMode = "on")
        seededStore.updatePairings {
            it.copy(
                nursery = NurseryRoom(
                    serverUrl = "https://other-server.test",
                    roomId = "room-old",
                    myDeviceId = "baby-1",
                    devices = emptyList(),
                    createdAt = 1L,
                )
            )
        }
        val testDispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val controller = AppController(
                scope = scope,
                platform = platform,
                serverUrl = "https://example.test",
                keepCallInBackground = false,
                httpProvider = { error("unused") },
                deferInitialLoad = true,
                ioDispatcher = testDispatcher,
            )
            assertFalse(controller.state.value.hydrated)

            // Early-return call before deferred hydration runs must still check server URL and hydrate state.
            assertEquals(AppController.Resume.NOTHING, controller.resumeAfterSystemRestart(PhoneMode.BABY))
            assertTrue(controller.state.value.hydrated)
            assertNull(controller.state.value.pairings.nursery)
            assertNull(controller.store.pairings.nursery)
            assertEquals("on", controller.state.value.settings.nightMode)

            testDispatcher.scheduler.advanceUntilIdle()
            assertTrue(controller.state.value.hydrated)
            assertNull(controller.state.value.pairings.nursery)
        } finally {
            scope.cancel()
        }
    }
}
