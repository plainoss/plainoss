package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.net.KtorWsFactory
import app.plainoss.babymonitor.net.ServerClock
import app.plainoss.babymonitor.net.SignalApi
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.net.defaultHttpClient
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.signal.WsFactory
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AppState(
    /** The mode screen's choice in this run of the app (every launch starts at the mode screen). */
    val mode: PhoneMode? = null,
    val pairings: Pairings = Pairings(),
    val settings: Settings = Settings(),
    val hydrated: Boolean = true,
    val nursery: NurseryEngine? = null,
    val parent: ParentEngine? = null,
    /** This parent phone just stopped monitoring; for a few seconds it can stop the baby phone too. */
    val parentStopped: ParentStopped? = null,
    /** How each paired baby phone stands (by room id), while a screen asks ([AppController.watchBabyPhones]). */
    val babyPhones: Map<String, BabyPhoneStatus> = emptyMap(),
    /**
     * The baby phone the parent's start screen shows (by room id): the one picked there, or the one this phone was
     * just sent there for (paired, interrupted, switched to or started while it wasn't listening). Null: the start
     * screen picks one itself.
     */
    val homePick: String? = null,
    /**
     * The last session ended without a Stop (the system ended the app, it crashed, the phone restarted): the mode
     * screen says so until it is started again or dismissed, so nobody believes it still runs.
     */
    val interrupted: RunningSession? = null,
)

/** Right after Stop on a parent phone. The baby phone keeps listening (for the other parent phones) unless stopped too. */
data class ParentStopped(
    /** The baby phone's room. */
    val roomId: String,
    /** When the offer to stop the baby phone too ends (this phone's clock). */
    val offerUntil: Long,
    val nursery: NurseryStop = NurseryStop.LISTENING,
)

enum class NurseryStop {
    /** Still listening; it can be stopped too until [ParentStopped.offerUntil]. */
    LISTENING,
    STOPPING,
    STOPPED,
    /** It couldn't be reached: it must be stopped on the baby phone itself. */
    UNREACHABLE,
}

/**
 * The one object the UI talks to. Owns storage, the server API, the pairing flows and the running session.
 *
 * A phone has at most one room of its own (used while it is the baby phone) and one pairing per baby phone it listens
 * to as a parent phone, so the roles can swap: the mode screen, where every launch starts, picks which one this phone
 * plays now. Nothing connects by itself at launch: a session starts only with a tap (or, on Android, when the system
 * restarts the service of a session it just ended, [resumeAfterSystemRestart]).
 */
class AppController(
    private val scope: CoroutineScope,
    val platform: Platform,
    serverUrl: String,
    /** iOS: keep a muted call alive in the background (see [ParentEngine]). */
    private val keepCallInBackground: Boolean,
    private val strings: AlertStrings = AlertStrings(),
    http: HttpClient? = null,
    httpProvider: () -> HttpClient = ::defaultHttpClient,
    ws: WsFactory? = null,
    backend: SignalBackend? = null,
    deferInitialLoad: Boolean = false,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    private val lazyHttp: Lazy<HttpClient> = if (http != null) lazyOf(http) else lazy(httpProvider)
    private val ws: WsFactory = ws ?: KtorWsFactory { lazyHttp.value }
    val store = AppStore(platform.storage, platform.secure)
    private val clock = platform.device::nowMs
    val api: SignalBackend = backend ?: SignalApi(serverUrl, { lazyHttp.value }, ServerClock(clock))
    /** Monotonic: for intervals (heartbeats), never shown. */
    private val elapsed = platform.device::elapsedMs
    @Volatile private var cachedKey: DeviceKey? = null
    private val keyLock = Any()
    private val key: () -> DeviceKey = {
        cachedKey ?: synchronized(keyLock) {
            cachedKey ?: platform.keys.getOrCreate().also { cachedKey = it }
        }
    }
    internal fun deviceKey(): DeviceKey = key()

    private val storeEpoch = java.util.concurrent.atomic.AtomicLong(0L)
    private val hydrationLock = Any()
    private var serverUrlChecked = false
    private var hydrationJob: Job? = null

    private val _state: MutableStateFlow<AppState>

    init {
        if (deferInitialLoad) {
            _state = MutableStateFlow(AppState(hydrated = false))
            hydrationJob = scope.launch(ioDispatcher) {
                val startEpoch = storeEpoch.get()
                ensureActive()
                synchronized(hydrationLock) {
                    if (!isActive || storeEpoch.get() != startEpoch) return@synchronized
                    ensureServerUrlCheckedLocked()
                    val hydratedPairings = store.pairings
                    val hydratedSettings = store.settings
                    val hydratedInterrupted = store.session
                    _state.update { s ->
                        if (!s.hydrated) {
                            s.copy(
                                pairings = hydratedPairings,
                                settings = hydratedSettings,
                                interrupted = hydratedInterrupted,
                                hydrated = true,
                            )
                        } else {
                            s
                        }
                    }
                }
            }
            // Warm up heavy HTTP/TLS/keystore subsystems in a separate coroutine so awaitHydrated()
            // never blocks UI taps on OkHttp/SSLContext/Keystore initialization.
            scope.launch(ioDispatcher) {
                if (isActive) runCatching { lazyHttp.value }
                if (isActive) runCatching { key() }
            }
        } else {
            // Pairings made against another server (a dev build) can't work here; start over cleanly.
            _state = synchronized(hydrationLock) {
                ensureServerUrlCheckedLocked()
                MutableStateFlow(
                    AppState(
                        pairings = store.pairings,
                        settings = store.settings,
                        interrupted = store.session,
                        hydrated = true,
                    )
                )
            }
        }
    }

    /** Must be called while holding [hydrationLock]. */
    private fun ensureServerUrlCheckedLocked() {
        if (serverUrlChecked) return
        val p = store.pairings
        if (p.nursery?.serverUrl.let { it != null && it != api.baseUrl } || p.parents.any { it.serverUrl != api.baseUrl }) {
            store.forgetPairings()
        }
        serverUrlChecked = true
    }

    /**
     * Synchronously ensures storage has been checked for server-URL mismatch and [_state] is hydrated.
     * Cancels any in-flight deferred hydration job after hydrating so [awaitHydrated] never observes
     * `hydrated = false` and deferred hydration cannot overwrite subsequent mutations.
     * Must be called while holding [hydrationLock].
     */
    private fun ensureHydratedLocked() {
        storeEpoch.incrementAndGet()
        ensureServerUrlCheckedLocked()
        if (!_state.value.hydrated) {
            _state.update { s ->
                if (!s.hydrated) {
                    s.copy(
                        pairings = store.pairings,
                        settings = store.settings,
                        interrupted = store.session,
                        hydrated = true,
                    )
                } else {
                    s
                }
            }
        }
        hydrationJob?.cancel()
    }

    suspend fun awaitHydrated() {
        hydrationJob?.join()
        if (!_state.value.hydrated) {
            synchronized(hydrationLock) {
                ensureHydratedLocked()
            }
        }
    }

    val state: StateFlow<AppState> = _state.asStateFlow()

    private val _pairingLink = MutableStateFlow<String?>(null)

    /** A pairing link the app was opened with (a phone camera scanned a baby phone's QR code). */
    val pairingLink: StateFlow<String?> = _pairingLink.asStateFlow()

    fun offerPairingLink(text: String) {
        if (PairingInvite.parse(text) != null) _pairingLink.value = text
    }

    fun consumePairingLink() {
        _pairingLink.value = null
    }

    fun refresh() {
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
    }

    /** The mode screen: what this phone is now (the pairings of the other mode stay), or back to the choice (null). */
    fun setMode(mode: PhoneMode?) {
        if (mode == null && running) return
        // A mode chosen afresh: the start screen picks its baby phone itself again.
        _state.update { it.copy(mode = mode, homePick = null) }
    }

    private val running: Boolean get() = _state.value.nursery != null || _state.value.parent != null

    /** The note about a session that ended without a Stop was read ("Start again" or closed). */
    fun dismissInterrupted() {
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            if (!running) store.session = null
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, interrupted = null, hydrated = true) }
        }
    }

    // ---------- pairing ----------

    /**
     * Baby phone: parent phones asking to listen, waiting for Allow or Deny (on the pairing screen, or while
     * listening, where a notification points to it too).
     */
    val parentRequests = ParentRequests(scope, api, store, key, clock)

    private var pairing: NurseryPairingFlow? = null

    /**
     * Baby phone: the pairing screen's flow. Its socket never runs next to this phone's own session (they would
     * replace each other in the room): it doesn't start while one runs, and a session that starts closes it.
     */
    fun nurseryPairing(): NurseryPairingFlow =
        NurseryPairingFlow(
            scope, api, store, key, platform.device.deviceName, ws, clock, parentRequests,
            background = _background, mayRun = { _state.value.nursery == null }, elapsed = elapsed,
        ).also { pairing = it }

    /**
     * Baby phone: opens a pairing invite while a nursery session is already running (reuses the session's room socket
     * for incoming approval requests instead of opening a second one).
     */
    fun inSessionPairing(): NurseryPairingFlow =
        NurseryPairingFlow(
            scope, api, store, key, platform.device.deviceName, ws, clock, parentRequests,
            background = _background, mayRun = { _state.value.nursery != null }, elapsed = elapsed, watchSocket = false,
        ).also { pairing = it }

    init {
        // While the baby phone listens its screen is dark and maybe locked: a notification says someone asks.
        scope.launch {
            combine(parentRequests.requests, _state.map { it.nursery != null }.distinctUntilChanged()) { requests, listening ->
                requests.firstOrNull()?.takeIf { listening }
            }.distinctUntilChanged().collect { request ->
                if (request == null) platform.notifier.clearPairingRequest()
                else platform.notifier.showPairingRequest(strings.pairingRequestTitle(request.name), strings.pairingRequestBody)
            }
        }
    }

    fun approveParent(id: String) {
        parentRequests.approve(id)
        refresh()
    }

    fun denyParent(id: String) {
        val via = parentRequests.requests.value.firstOrNull { it.id == id }?.via
        parentRequests.deny(id)
        if (via != null) pairing?.onRequestDenied(via)
    }

    fun parentPairing(): ParentPairingFlow = ParentPairingFlow(api, store, key, platform.device.deviceName, clock)

    fun setBabyName(roomId: String, name: String) {
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.updatePairings { all -> all.updateParent(roomId) { it.copy(babyName = name.trim().take(40)) } }
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
    }

    /** Baby phone: stores a user-chosen label for a paired parent phone (blank restores its device name). */
    fun setParentName(deviceId: String, name: String) {
        val clean = name.trim().take(40)
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.updatePairings { all ->
                val room = all.nursery ?: return@updatePairings all
                val names = if (clean.isEmpty()) room.parentNames - deviceId else room.parentNames + (deviceId to clean)
                all.copy(nursery = room.copy(parentNames = names))
            }
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
    }

    /** Parent phone: stops listening to this baby phone for good (it leaves the room on the server too). */
    fun forgetBabyPhone(roomId: String) {
        val p = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.parent(roomId)
        } ?: return
        if (_state.value.parent?.roomId == roomId) endSession()
        if (_state.value.parentStopped?.roomId == roomId) clearParentStopped()
        dropBabyPhone(roomId)
        scope.launch { runCatching { api.removeDevice(p.roomId, key(), p.myDeviceId, p.myDeviceId) } }
    }

    /** The server no longer knows this pairing (the baby phone unpaired everyone, or this phone): forget it here too. */
    private fun dropBabyPhone(roomId: String) {
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.updatePairings { it.withoutParent(roomId) }
            if (store.lastBabyPhone == roomId) store.lastBabyPhone = null
            _state.update {
                it.copy(
                    pairings = store.pairings,
                    settings = store.settings,
                    babyPhones = it.babyPhones - roomId,
                    hydrated = true,
                )
            }
        }
    }

    /** Baby phone: unpairs one parent phone; it can't listen any more until it scans a code again. */
    fun unpairParentPhone(deviceId: String) {
        val room = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.nursery
        } ?: return
        val remaining = room.copy(
            devices = room.devices.filter { it.id != deviceId },
            parentKeys = room.parentKeys - deviceId,
            parentNames = room.parentNames - deviceId,
        )
        val clearRoom = remaining.parents.isEmpty() && remaining.parentKeys.isEmpty()
        if (clearRoom && _state.value.nursery != null) endSession()
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.updatePairings { all -> all.copy(nursery = if (clearRoom) null else remaining) }
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
        scope.launch { runCatching { api.removeDevice(room.roomId, key(), room.myDeviceId, deviceId) } }
    }

    /** Baby phone: deletes its room, which unpairs every parent phone. Its pairings as a parent phone stay. */
    fun deleteNurseryRoom() {
        val room = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.nursery
        } ?: return
        if (_state.value.nursery != null) endSession()
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.updatePairings { it.copy(nursery = null) }
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
        scope.launch { runCatching { api.removeDevice(room.roomId, key(), room.myDeviceId, room.myDeviceId) } }
    }

    // ---------- sessions ----------

    /** Starts listening as the baby phone (in this phone's own room). */
    fun startNursery() {
        val room = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.nursery
        } ?: return
        if (running) return
        clearParentStopped()
        pairing?.stop()
        pairing = null
        setMode(PhoneMode.BABY)
        val engine = NurseryEngine(scope, platform, api, store, key, ws, parentRequests)
        // Also when a parent phone stops it: the session is over, on purpose.
        engine.onStopped = {
            _state.update { s -> if (s.nursery === engine) s.copy(nursery = null) else s }
            if (!running) sessionEnded()
        }
        _state.update { it.copy(nursery = engine) }
        sessionStarted(PhoneMode.BABY, room.roomId)
        engine.start()
    }

    private var aliveJob: Job? = null

    /** Remembers the running session (renewed every minute), so a launch after it ended without a Stop can say so. */
    private fun sessionStarted(
        mode: PhoneMode,
        roomId: String,
        monitored: Boolean = false,
        listenMode: ListenMode = ListenMode.ALERTS_ONLY,
    ) {
        val now = clock()
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.session = RunningSession(mode, roomId, startedAt = now, aliveAt = now, monitored = monitored, listenMode = listenMode.name)
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, interrupted = null, hydrated = true) }
        }
        aliveJob?.cancel()
        aliveJob = scope.launch {
            while (isActive) {
                delay(ALIVE_EVERY_MS)
                synchronized(hydrationLock) {
                    store.session = store.session?.copy(aliveAt = clock())
                }
            }
        }
    }

    private fun sessionEnded() {
        aliveJob?.cancel()
        aliveJob = null
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.session = null
        }
    }

    private var testAlarmJob: Job? = null

    /**
     * "Test the alarm": plays the alarm for [TEST_ALARM_MS]. Owned here rather than by the screen, so it stops even
     * when the screen that started it closes. While monitoring, the session plays it, so it knows the alarm is on.
     */
    fun testAlarm() {
        _state.value.parent?.let { return it.testAlarm() }
        testAlarmJob?.cancel()
        platform.sound.startAlarm(AlarmKind.TEST)
        testAlarmJob = scope.launch {
            try { delay(TEST_ALARM_MS) } finally { platform.sound.stopAlarm() }
        }
    }

    /** Starts monitoring the baby phone of [roomId] as a parent phone. */
    fun startParent(roomId: String) = startParent(roomId, wasMonitoring = false, initialMode = ListenMode.ALERTS_ONLY)

    /** [wasMonitoring]: continues a session that monitored (resumed after a system restart): the alarm is armed. */
    private fun startParent(roomId: String, wasMonitoring: Boolean, initialMode: ListenMode = ListenMode.ALERTS_ONLY) {
        val pairing = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.parent(roomId)
        } ?: return
        if (running) return
        testAlarmJob?.cancel()
        clearParentStopped()
        setMode(PhoneMode.PARENT)
        val startedAt = elapsed()
        // Looks at this baby phone still on their way are older than what the session will say.
        forgetProbes(roomId)
        lateinit var engine: ParentEngine
        engine = ParentEngine(
            scope, pairing, platform, api, store, key, ws, keepCallInBackground, strings, wasMonitoring,
            // Remembered, so a session the system ends and restarts still sounds the alarm if the baby phone is gone.
            onMonitored = {
                if (_state.value.parent === engine) {
                    synchronized(hydrationLock) {
                        store.session = store.session?.copy(monitored = true)
                    }
                }
            },
            // Never monitored and the baby phone isn't listening: back to the start screen, which says so (and offers
            // Start once it listens). Outside the engine's own call, which mustn't end itself.
            onNotListening = { status ->
                scope.launch {
                    // Stopped, switched or started again meanwhile, or the baby phone came back first: nothing to do.
                    if (_state.value.parent !== engine || engine.ui.value.everConnected || engine.ui.value.nurseryOnline) return@launch
                    endSession()
                    setBabyPhone(roomId, status)
                    pickBabyPhone(roomId)
                    // Nobody may be looking any more (the app went away, or this came long after Start): monitoring
                    // that ends by itself must never end silently.
                    if (_background.value || elapsed() - startedAt > NOT_LISTENING_SEEN_MS) {
                        val body = if (status is BabyPhoneStatus.Unreachable) strings.lostTitle else strings.notListeningBody
                        platform.notifier.showAlert(strings.unpairedTitle, body, AlarmKind.WARNING)
                        platform.sound.chime(AlarmKind.WARNING)
                    }
                }
            },
            initialMode = initialMode,
            onModeChanged = { mode ->
                if (_state.value.parent === engine) {
                    synchronized(hydrationLock) {
                        store.session = store.session?.copy(listenMode = mode.name)
                    }
                }
            },
        )
        _state.update { it.copy(parent = engine) }
        sessionStarted(PhoneMode.PARENT, roomId, monitored = wasMonitoring, listenMode = initialMode)
        // A "Stop it too" still under way uses this phone's device id on its own short connection: let it finish
        // first, or the two connections would replace each other and the new session could hang. (Looks at the baby
        // phones open no connection, so they never get in the way.)
        val pending = remoteStop?.takeIf { it.isActive }
        _state.update { it.copy(babyPhones = it.babyPhones - roomId) }
        if (pending == null) engine.start()
        else scope.launch {
            pending.join()
            if (_state.value.parent === engine) engine.start()
        }
    }

    /**
     * "Switch": monitors another baby phone instead, without the Stop in between (no "Stop it too" offer). One that
     * isn't known to listen isn't started: the start screen shows it instead, with Start once it listens.
     */
    fun switchBabyPhone(roomId: String) {
        val current = _state.value.parent
        if (current?.roomId == roomId) return
        if (current != null) endSession()
        pickBabyPhone(roomId)
        if (_state.value.babyPhones[roomId] == BabyPhoneStatus.Listening) startParent(roomId)
    }

    /** The parent's start screen shows [roomId]'s baby phone ([AppState.homePick]). */
    fun pickBabyPhone(roomId: String) = _state.update { it.copy(homePick = roomId) }

    /**
     * Stops monitoring on this phone, at once. A parent phone then offers, for [STOP_OFFER_MS], to stop the baby
     * phone too ([stopNurseryToo]); left alone, the baby phone keeps listening for the other
     * parent phones. With the baby phone not listening (stopped there, or out of reach) there is nothing to offer.
     */
    fun stopSession() {
        val parent = _state.value.parent
        // Only a baby phone that talks to this one right now can be stopped from here.
        val babyListening = parent?.babyReachable == true
        endSession()
        val hasPairing = parent != null && synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.parent(parent.roomId) != null
        }
        if (parent != null && babyListening && hasPairing) offerStopNurseryToo(parent.roomId)
    }

    /** Ends the running session at once (synchronously: a session started right after is never touched by it). */
    private fun endSession() {
        val s = _state.value
        _state.update { it.copy(nursery = null, parent = null) }
        s.nursery?.stop()
        s.parent?.let {
            // Known first-hand: the start screen shows it at once (Start again, if it listens), not "Checking…".
            val baby = it.babyPhoneNow()
            it.stop()
            forgetProbes(it.roomId)
            if (baby != null) setBabyPhone(it.roomId, baby)
        }
        sessionEnded()
    }

    /** How the baby phone stands as this session knows it, first-hand; null when it doesn't (it is asked instead). */
    private fun ParentEngine.babyPhoneNow(): BabyPhoneStatus? = if (babyReachable) BabyPhoneStatus.Listening else when (val conn = ui.value.conn) {
        is ParentConn.Stopped -> BabyPhoneStatus.NotListening(conn.at)
        else -> null
    }

    private var stoppedJob: Job? = null

    /** The short connection of a running "Stop it too"; it outlives the offer so it always closes cleanly. */
    private var remoteStop: Job? = null

    private fun offerStopNurseryToo(roomId: String) {
        stoppedJob?.cancel()
        forgetProbes(roomId)
        _state.update { it.copy(parentStopped = ParentStopped(roomId, offerUntil = clock() + STOP_OFFER_MS)) }
        stoppedJob = scope.launch {
            delay(STOP_OFFER_MS)
            _state.update { it.copy(parentStopped = null) }
        }
    }

    /** "Stop it too": after Stop on this parent phone, stops the baby phone as well. */
    fun stopNurseryToo() {
        val stopped = _state.value.parentStopped ?: return
        val p = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.parent(stopped.roomId)
        } ?: return
        if (stopped.nursery != NurseryStop.LISTENING) return
        stoppedJob?.cancel()
        setNurseryStop(NurseryStop.STOPPING)
        var done = false
        val stop = scope.launch {
            done = stopNurseryRemotely(
                ws, { api.wsUrl(p.roomId, key(), p.myDeviceId, listening = false) }, p.babyDeviceId,
                p.pairKey.fromB64u() ?: return@launch, elapsed, onServerTime = api::learnServerTime,
            )
        }
        remoteStop = stop
        stoppedJob = scope.launch {
            stop.join()
            setNurseryStop(if (done) NurseryStop.STOPPED else NurseryStop.UNREACHABLE)
            if (done) {
                // Known here first-hand: a look that left before it must not undo it.
                forgetProbes(p.roomId)
                setBabyPhone(p.roomId, BabyPhoneStatus.NotListening(clock()))
            }
            delay(if (done) STOP_RESULT_MS else STOP_UNREACHABLE_MS)
            _state.update { it.copy(parentStopped = null) }
        }
    }

    private fun setNurseryStop(nursery: NurseryStop) =
        _state.update { s -> s.copy(parentStopped = s.parentStopped?.copy(nursery = nursery)) }

    private fun clearParentStopped() {
        stoppedJob?.cancel()
        stoppedJob = null
        _state.update { it.copy(parentStopped = null) }
    }

    /**
     * Android only: the system restarted the foreground service of a session it ended itself (to free memory) a moment
     * ago, without anyone stopping it. That session continues, as if nothing happened: it is the one case where a
     * session starts without a tap. A parent session that had monitored continues with its connection-lost alarm
     * armed. Anything else found at launch is only reported ([AppState.interrupted]).
     */
    fun resumeAfterSystemRestart(mode: PhoneMode): Resume {
        val (last, nurseryRoomId) = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.session to store.pairings.nursery?.roomId
        }
        if (last == null) return Resume.NOTHING
        if (running) return if (last.mode == mode) Resume.RESUMED else Resume.NOTHING
        if (last.mode != mode) return Resume.NOTHING
        if (clock() - last.aliveAt <= RESUME_WINDOW_MS) {
            when (mode) {
                PhoneMode.BABY -> if (nurseryRoomId == last.roomId) startNursery()
                PhoneMode.PARENT -> startParent(last.roomId, wasMonitoring = last.monitored, initialMode = last.listen)
            }
        }
        return if (running) Resume.RESUMED else Resume.STOPPED
    }

    /** What [resumeAfterSystemRestart] did. */
    enum class Resume {
        /** The session runs again. */
        RESUMED,
        /** Nothing was running: nothing to do. */
        NOTHING,
        /**
         * A session was running and can't continue (too long ago, or its pairing is gone): it stopped without anyone
         * asking, and the user must be told loudly, not find out in the morning.
         */
        STOPPED,
    }

    // ---------- baby phones (parent mode) ----------

    private var watchers = 0
    private var watchJob: Job? = null

    /**
     * A screen shows the paired baby phones and how they stand: while one does ([watch] true … false), each is asked
     * every [BABY_PHONES_REFRESH_MS], every [BABY_PHONE_WAIT_MS] while the one [awaitBabyPhone] names isn't listening,
     * and right away when this phone gets online again. The one being monitored is taken from its session instead.
     */
    fun watchBabyPhones(watch: Boolean) {
        watchers = (watchers + if (watch) 1 else -1).coerceAtLeast(0)
        if (watch && watchJob != null) refreshBabyPhones()
        if (watchers > 0 && watchJob == null) {
            watchJob = scope.launch {
                launch { platform.device.online.drop(1).collect { if (it) refreshBabyPhones() } }
                var waited = 0L
                while (isActive) {
                    if (waited == 0L || waitingForBabyPhone()) {
                        refreshBabyPhones()
                        waited = 0L
                    }
                    delay(BABY_PHONE_WAIT_MS)
                    waited = (waited + BABY_PHONE_WAIT_MS) % BABY_PHONES_REFRESH_MS
                }
            }
        } else if (watchers == 0) {
            watchJob?.cancel()
            watchJob = null
            probes.values.forEach { it.cancel() }
            probes.clear()
        }
    }

    /** The baby phone the start screen offers: Start shows as soon as it listens, so it's asked more often until then. */
    private var awaited: String? = null

    /** The start screen offers Start for [roomId]'s baby phone once it listens (null: it's closed). */
    fun awaitBabyPhone(roomId: String?) {
        awaited = roomId
    }

    private fun waitingForBabyPhone(): Boolean =
        awaited?.let { it != _state.value.parent?.roomId && _state.value.babyPhones[it] != BabyPhoneStatus.Listening } == true

    /** Running looks at a baby phone, by room. */
    private val probes = mutableMapOf<String, Job>()

    /**
     * Per room, bumped whenever this phone learns how a baby phone stands first-hand (its session starts or ends,
     * "Stop it too" stopped it): a look that left before then answers too late and is dropped.
     */
    private val probeGeneration = mutableMapOf<String, Int>()

    private fun forgetProbes(roomId: String) {
        probeGeneration[roomId] = (probeGeneration[roomId] ?: 0) + 1
        probes.remove(roomId)?.cancel()
    }

    /** Asks the server how each paired baby phone stands (except the one being monitored). */
    fun refreshBabyPhones() {
        val parents = synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.pairings.parents
        }
        val online = platform.device.online.value
        _state.update { s -> s.copy(babyPhones = s.babyPhones.filterKeys { id -> parents.any { it.roomId == id } }) }
        for (p in parents) {
            if (_state.value.parent?.roomId == p.roomId) continue
            // Not known while this phone is offline: asked again once it's back.
            if (!online) {
                setBabyPhone(p.roomId, BabyPhoneStatus.Checking)
                continue
            }
            if (probes[p.roomId]?.isActive == true) continue
            if (p.roomId !in _state.value.babyPhones) setBabyPhone(p.roomId, BabyPhoneStatus.Checking)
            val generation = probeGeneration[p.roomId] ?: 0
            probes[p.roomId] = scope.launch {
                val r = probeBabyPhone(api, key, p, clock)
                // Too late (something newer is known), or this baby phone is being monitored: its session knows.
                if ((probeGeneration[p.roomId] ?: 0) != generation || _state.value.parent?.roomId == p.roomId) return@launch
                when (r) {
                    is ProbeResult.Found -> setBabyPhone(p.roomId, r.status)
                    ProbeResult.Unpaired -> dropBabyPhone(p.roomId)
                }
            }
        }
    }

    private fun setBabyPhone(roomId: String, status: BabyPhoneStatus) =
        _state.update { it.copy(babyPhones = it.babyPhones + (roomId to status)) }

    // ---------- app lifecycle ----------

    private val _background = MutableStateFlow(false)

    /** The app went to the background or came back (both platforms call this). */
    fun setInBackground(background: Boolean) {
        _background.value = background
        _state.value.parent?.setInBackground(background)
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        synchronized(hydrationLock) {
            ensureHydratedLocked()
            store.settings = transform(store.settings)
            _state.update { it.copy(pairings = store.pairings, settings = store.settings, hydrated = true) }
        }
    }

    companion object {
        /** How long "Test the alarm" plays. */
        const val TEST_ALARM_MS = 2_500L
        /** How long a parent phone offers to stop the baby phone too after Stop. */
        const val STOP_OFFER_MS = 8_000L
        /** How long "Both phones stopped" stays. */
        const val STOP_RESULT_MS = 3_000L
        /** How long "The baby phone isn't reachable" stays: a longer read, and something to do. */
        const val STOP_UNREACHABLE_MS = 6_000L
        /** How often a screen listing the baby phones asks again how they stand. */
        const val BABY_PHONES_REFRESH_MS = 15_000L
        /** How often the start screen asks again while the baby phone it offers isn't listening (yet). */
        const val BABY_PHONE_WAIT_MS = 5_000L
        /** How often a running session tells the store it is still alive ([RunningSession.aliveAt]). */
        const val ALIVE_EVERY_MS = 60_000L
        /** Android: a session the system ended longer ago than this isn't resumed when it restarts the service. */
        const val RESUME_WINDOW_MS = 10 * 60_000L
        /**
         * A parent session that finds its baby phone not listening within this long after Start goes back to the start
         * screen quietly (the parent is looking at it); later, it also says so with a warning notification and chime.
         */
        const val NOT_LISTENING_SEEN_MS = 10_000L
    }
}
