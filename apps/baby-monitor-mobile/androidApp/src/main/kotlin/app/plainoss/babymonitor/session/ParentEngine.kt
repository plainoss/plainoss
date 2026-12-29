package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.core.randomId
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.night.LinkMonitor
import app.plainoss.babymonitor.night.LinkStatus
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.noise.HowlDetector
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.platform.PeerState
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.platform.TALKING_DUCK_GAIN
import app.plainoss.babymonitor.platform.applyAnswer
import app.plainoss.babymonitor.platform.currentStats
import app.plainoss.babymonitor.platform.offer
import app.plainoss.babymonitor.protocol.Alert
import app.plainoss.babymonitor.protocol.AlertEnd
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.Answer
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Devices
import app.plainoss.babymonitor.protocol.Hangup
import app.plainoss.babymonitor.protocol.Ice
import app.plainoss.babymonitor.protocol.IceServer
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.Offer
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.protocol.SettingsMsg
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.protocol.Welcome
import app.plainoss.babymonitor.signal.ConnState
import app.plainoss.babymonitor.signal.PeerLink
import app.plainoss.babymonitor.signal.SignalClient
import app.plainoss.babymonitor.signal.WsFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The parent phone's session: watches the link, raises alerts and the connection-lost alarm, opens a call to
 * hear or see the nursery when needed, and sends commands. Keeps the night log.
 */
class ParentEngine(
    parentScope: CoroutineScope,
    /** The baby phone this session listens to. */
    initial: ParentPairing,
    private val platform: Platform,
    private val api: SignalBackend,
    private val store: AppStore,
    private val key: () -> DeviceKey,
    private val ws: WsFactory,
    /** iOS suspends background apps unless audio plays: keep the call up (muted) in "alerts only". */
    private val keepCallInBackground: Boolean = false,
    private val strings: AlertStrings = AlertStrings(),
    /**
     * This session continues one that already monitored the baby phone (the system ended the app and restarted it):
     * the connection-lost alarm is armed from the start, as it was before.
     */
    wasMonitoring: Boolean = false,
    /** Called once when this session monitors the baby phone (or at once if [wasMonitoring]), to be remembered. */
    private val onMonitored: () -> Unit = {},
    /**
     * Called once if, before it was ever monitored, the baby phone turns out not to be listening (stopped, closed, on its
     * pairing screen, or gone without a goodbye), with how it stands: the session ends and the start screen says so.
     */
    private val onNotListening: (BabyPhoneStatus) -> Unit = {},
    private val initialMode: ListenMode = ListenMode.ALERTS_ONLY,
    private val onModeChanged: (ListenMode) -> Unit = {},
) {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    /** Wall clock: for what is shown and logged. */
    private val clock = platform.device::nowMs
    /** Monotonic: for every interval (how long since the baby phone was heard, how long the link is down). */
    private val elapsed = platform.device::elapsedMs
    /** The pairing, with the room's device list kept up to date. */
    var pairing: ParentPairing = initial
        private set
    val roomId: String = initial.roomId

    private val _ui = MutableStateFlow(ParentUi(everConnected = wasMonitoring, mode = initialMode))
    val ui: StateFlow<ParentUi> = _ui.asStateFlow()

    private var link: PeerLink? = null
    private val linkMonitor = LinkMonitor(LOST_AFTER_MS)
    private var iceServers: List<IceServer> = emptyList()
    private var peer: Peer? = null
    private var session: String? = null
    private var remoteSet = false
    private val pendingIce = mutableListOf<Ice>()
    private var answerTimeout: Job? = null
    private var callRetry = 0
    /** Monotonic: how long a call stays open past its need ([LINGER_MS]). */
    private var wantedUntil = Long.MIN_VALUE / 2
    /** Monotonic: after an alert the parent hears the nursery for a while, even in "Alerts only". */
    private var hearUntil = 0L
    /** Monotonic deadlines for UI/engine state (`mutedUntil`, `snoozedUntil`, `sending`, `torchOffAt`, video). */
    private var mutedUntilAt = 0L
    private var snoozedUntilAt = 0L
    private var sendingUntilAt = 0L
    private var torchOffAtMono = 0L
    private var videoEndsAtMono = 0L
    private var videoRequestedAtMono = 0L
    /** The parent stopped the running alert's sound ([stopAlertSound]); the next alert plays again. */
    private var alertSoundStopped = false
    private var nurseryEnded = false
    /** When the baby phone said goodbye (stopped on purpose) this session. */
    private var endedAt = 0L
    /** The server answered at least once this session, and what it said about the baby phone then. */
    private var welcomed = false
    private var babyAtWelcome: BabyPhoneStatus = BabyPhoneStatus.Checking
    /**
     * When (this phone's clock) the server said the baby phone, listening until then, went away without a goodbye
     * (no power or network, or the app there ended); null while it listens, or after it stopped on purpose.
     */
    private var goneAt: Long? = null
    /** The monitor screen is open in the foreground, and since when (the first moments count as heard). */
    private var screenShown = false
    private var screenAsked = false
    private var inBackground = false
    /** The monitor screen shows what the nursery hears (and its details), and what the nursery has been asked for. */
    private var hearsShown = false
    private var detailShown = false
    private var hearsAsked = false
    private var detailAsked = false
    private var lostLoggedAt = 0L
    /** When (monotonic) a sealed status of the baby phone last arrived; 0 = not this session. */
    private var heardAt = 0L
    /** When (monotonic) the monitor screen opened: its first moments count as heard. */
    private var screenSinceAt = 0L
    /** When (monotonic) this session started. */
    private var startedElapsed = 0L
    /** When (monotonic) the current alert arrived, and the last noisy status: an alert whose end never came closes. */
    private var alertAt = 0L
    private var lastNoisyAt = 0L
    private var lowBatteryWarned = false
    private var problemWarned: NurseryProblem? = null
    private var alarmOn: AlarmKind? = null
    /** Monotonic: when the last alarm confirmation went to the nursery. */
    private var alarmSentAt = Long.MIN_VALUE / 2
    /** Monotonic: when the last on-demand liveness check went to the server. */
    private var lastCheckSent = Long.MIN_VALUE / 2
    /** Tracks [u.signalUp] && [u.nurseryOnline] transitions so reconnects give the handshake time before checking. */
    private var wasOnline = false
    private var onlineSinceAt = 0L
    private val howlDetector = HowlDetector()
    private val howlLock = Mutex()
    private val howlGuard = HowlGuard()
    private var videoTimer: Job? = null
    private var running = false

    fun start() {
        if (running) return
        running = true
        val p = pairing
        val settings = store.settings
        val now = clock()
        startedElapsed = elapsed()
        if (_ui.value.everConnected) onMonitored()
        _ui.update { it.copy(alertMode = settings.alerts, listenVolume = settings.listenVolume, startedAt = now, stateSince = now) }
        log(NightEvent.Started(now))
        platform.session.startParent(p.babyName)
        store.lastBabyPhone = p.roomId

        val client = SignalClient(
            scope, ws, { api.wsUrl(p.roomId, key(), p.myDeviceId, listening = true) }, elapsed,
            onServerTime = api::learnServerTime,
        )
        // Every message to and from the baby phone is sealed with the pair key.
        val link = PeerLink(scope, client, Role.PARENT) { id -> if (id == p.babyDeviceId) p.pairKey.fromB64u() else null }
        this.link = link
        scope.launch { link.messages.collect(::onMessage) }
        // The channel to the baby phone opened (it connected, or this phone did): tell it this phone monitors it.
        scope.launch { link.ready.collect { if (it == p.babyDeviceId) sayHello() } }
        // Something claiming to be the baby phone couldn't prove it: never trust it.
        scope.launch { link.rejected.collect { if (it == p.babyDeviceId) _ui.update { u -> u.copy(securityProblem = true) } } }
        scope.launch {
            client.state.collect { s ->
                when (s) {
                    is ConnState.Connected -> {
                        iceServers = s.welcome.iceServers
                        _ui.update { it.copy(signalUp = true) }
                    }
                    ConnState.Unpaired -> {
                        _ui.update { it.copy(signalUp = false) }
                        onUnpaired()
                    }
                    else -> _ui.update { it.copy(signalUp = false) }
                }
                refreshConn()
            }
        }
        scope.launch {
            platform.device.online.collect {
                _ui.update { u -> u.copy(networkUp = it) }
                refreshConn()
            }
        }
        // A new network: the socket must prove itself at once (or is replaced), not 20 s later.
        scope.launch { merge(platform.device.online.drop(1), platform.device.networkChanges.drop(1)).collect { client.nudge() } }
        link.start()

        scope.launch {
            while (isActive) {
                tick()
                delay(1_000)
            }
        }
        updateScreen()
        updateHears()
    }

    // ---------- messages ----------

    private suspend fun onMessage(msg: Msg) {
        val babyId = pairing.babyDeviceId
        when (msg) {
            is Welcome -> {
                welcomed = true
                babyAtWelcome = babyPhoneStatus(msg.devices, msg.serverTime, babyId, clock(), pairing.pairedAt)
                saveDevices(msg.devices)
                setNurseryOnline(babyAtWelcome == BabyPhoneStatus.Listening)
            }
            is Presence -> if (msg.id == babyId) {
                // A new session of the baby phone (or none): what was heard from the last one doesn't count for it.
                babyHeard = false
                val listening = msg.online && msg.listening
                // Listening, then gone without a goodbye (which would have come first): it wasn't stopped, it can't
                // be reached. Online but not listening is its pairing screen: open there, just not started.
                goneAt = when {
                    listening -> null
                    !msg.online -> if (_ui.value.nurseryOnline) clock() else goneAt
                    else -> null
                }
                setNurseryOnline(listening)
            }
            is Devices -> {
                saveDevices(msg.devices)
                if (msg.devices.none { it.id == babyId }) onUnpaired()
            }
            is Status -> if (msg.from == babyId) onStatus(msg)
            is Alert -> if (msg.from == babyId) onAlert(msg)
            is AlertEnd -> if (msg.from == babyId) onAlertEnd(msg)
            is Answer -> onAnswer(msg)
            is Ice -> {
                if (msg.session != session) return
                if (remoteSet) peer?.addIceCandidate(msg.candidate, msg.sdpMid, msg.sdpMLineIndex) else pendingIce += msg
            }
            is Hangup -> if (msg.session == session) closeCall(retry = true)
            is Bye -> if (msg.from == babyId) {
                babyHeard = false
                goneAt = null
                nurseryEnded = true
                endedAt = clock()
                // The nursery's own state is gone with its session.
                _ui.update { it.copy(light = NightLight.OFF, cameraOn = false, battery = -1, lowBattery = false, nurseryProblem = null, watching = false, videoActive = false) }
                closeCall(retry = false)
                setNurseryOnline(false)
            }
            else -> Unit
        }
        refreshConn()
    }

    /**
     * The server says this pairing is gone. Monitoring can't go on, and that must not happen in silence: once this
     * session monitored, the connection-lost alarm sounds with a notice saying why.
     */
    private fun onUnpaired() {
        if (_ui.value.unpaired) return
        _ui.update { it.copy(unpaired = true) }
        closeCall(retry = false)
        if (_ui.value.everConnected && running) {
            startAlarm(AlarmKind.CONNECTION_LOST)
            platform.notifier.showAlert(strings.unpairedTitle, strings.unpairedBody, AlarmKind.CONNECTION_LOST)
        }
    }

    private fun saveDevices(devices: List<DeviceInfo>) {
        val list = devices.map { it.copy(online = false, lastSeen = null, stopped = false) }
        pairing = pairing.copy(devices = list)
        store.updatePairings { all -> all.updateParent(roomId) { it.copy(devices = list) } }
    }

    /**
     * The server says the baby phone listens, or not. Only the server says so, and it can't be checked: it decides
     * fast what to wait for, but "Monitoring" needs the baby phone itself ([babyHeard]), so a server that says
     * "listening" while nothing arrives never turns green, and once monitored, ends in the alarm like any silence.
     */
    private fun setNurseryOnline(online: Boolean) {
        if (online) nurseryEnded = false
        _ui.update { it.copy(nurseryOnline = online) }
        if (!online) closeCall(retry = false)
    }

    /**
     * A status the baby phone sealed arrived from its current session: only then is it monitored (a call's sound alone
     * isn't enough: the app there may have stopped working while the call stays up). A new session of it (its
     * presence changes) or its goodbye starts over.
     */
    private var babyHeard = false

    /** The baby phone talks to this one right now (its sealed channel is open): it is in a session. */
    val babyReachable: Boolean get() = channelUp()

    /**
     * Tells the baby phone this one monitors it: its settings (which also make it count this phone as listening), and
     * whether the screen shows it and what it hears.
     */
    private fun sayHello() {
        send(SettingsMsg(_ui.value.alertMode))
        // Whether this phone talks or its alarm rings, also when it stopped meanwhile: an "off" lost in a gap would
        // otherwise hold every new alert at the nursery.
        send(Command(Command.TALK, _ui.value.talking))
        send(Command(Command.ALARM, alarmOn != null))
        if (screenAsked) send(Command(Command.SCREEN, true))
        if (hearsAsked) send(hearsCommand())
    }

    /** Sends [msg] to the baby phone, sealed. False while its channel isn't open (the state is sent again when it opens). */
    private fun send(msg: Msg): Boolean = link?.send(pairing.babyDeviceId, msg) ?: false

    /** The sealed channel to the baby phone is open: calls and commands can go. */
    private fun channelUp(): Boolean = link?.isReady(pairing.babyDeviceId) == true

    private fun onStatus(s: Status) {
        val now = clock()
        val mono = elapsed()
        babyHeard = true
        heardAt = mono
        lastCheckSent = Long.MIN_VALUE / 2
        // A status comes from a running session: whatever said it ended (a goodbye that crossed a reconnect) is past.
        nurseryEnded = false
        if (s.state != SessionState.QUIET) lastNoisyAt = heardAt
        sendingUntilAt = 0L
        torchOffAtMono = if (s.torch && s.torchLeftS > 0) mono + s.torchLeftS * 1000L else 0L
        _ui.update {
            it.copy(
                nurseryOnline = true,
                lastHeardAt = now,
                state = s.state,
                stateSince = if (s.state != it.state) now else it.stateSince,
                level = if (it.call == CallState.LIVE) it.level else s.level,
                battery = s.battery, charging = s.charging, cameraOn = s.camera,
                light = NightLight(s.glowLevel, s.torch),
                nurseryFront = s.front, canFlip = s.canFlip, hasTorch = s.hasTorch,
                torchOffAt = if (s.torch && s.torchLeftS > 0) now + s.torchLeftS * 1000L else 0,
                nurseryProblem = s.problem,
                hears = if (hearsAsked) s.hears else null,
                // Another parent's details reach this phone too: shown only while asked for here.
                top = if (detailAsked) s.top else null,
                sending = 0,
            )
        }
        val low = s.battery in 0..LOW_BATTERY && !s.charging
        _ui.update { it.copy(lowBattery = low) }
        if (low && !lowBatteryWarned) {
            lowBatteryWarned = true
            platform.notifier.showAlert(strings.lowBatteryTitle, strings.lowBatteryBody(s.battery), AlarmKind.WARNING)
            platform.sound.chime(AlarmKind.WARNING)
        }
        if (!low) lowBatteryWarned = false
        // Once per problem: the nursery can't alert, so the parent must not rely on alerts.
        if (s.problem != null && s.problem != problemWarned) {
            platform.notifier.showAlert(strings.problemTitle(s.problem), strings.problemBody(s.problem), AlarmKind.WARNING)
            platform.sound.chime(AlarmKind.WARNING)
        }
        problemWarned = s.problem
    }

    private fun onAlert(a: Alert) {
        val test = a.test
        val current = _ui.value.alert
        // The baby phone sends a running alert again whenever this phone's channel reopens: the same alert, nothing new.
        if (current != null && current.startedAt == a.startedAt && current.test == test) return
        // A test alert never replaces a real one.
        if (test && current != null && !current.test) return
        val now = clock()
        val mono = elapsed()
        alertAt = mono
        _ui.update { it.copy(alert = AlertUi(a.startedAt, test, a.mode), state = SessionState.ALERT, stateSince = now) }
        alertSoundStopped = false
        hearUntil = maxOf(hearUntil, mono + ALERT_LISTEN_MS)
        wantCall(mono + ALERT_LISTEN_MS)
        // A new alert always plays: whoever muted the sound while walking over should hear the next cry.
        // Muted after "I'm going": the parent is in the nursery. Unmuting would make the two phones echo and howl,
        // and an alarm there would wake the baby: a gentle chime and vibration instead, sound stays off.
        val inNursery = !test && mono < mutedUntilAt && _ui.value.goingMute
        if (!test && !inNursery && mutedUntilAt > 0) {
            mutedUntilAt = 0L
            _ui.update { it.copy(mutedUntil = 0, goingMute = false) }
            updatePlayback()
        }
        val snoozed = mono < snoozedUntilAt
        if (!snoozed || test) {
            val name = pairing.babyName
            val title = if (test) strings.testTitle else strings.alertTitle(a.mode, name)
            platform.notifier.showAlert(title, strings.alertBody, if (test) AlarmKind.TEST else AlarmKind.CRY)
            // A test alert sounds exactly like a real one would, so parents hear what they chose.
            if (store.settings.style == AlertStyle.LOUD && !inNursery) startAlarm(if (test) AlarmKind.TEST else AlarmKind.CRY)
            else gentleAlert(platform)
        }
    }

    private fun onAlertEnd(e: AlertEnd) {
        // Crying the baby phone held back (this or another parent's sound played there) and that ended before it
        // went out: no alarm now, but it belongs in the night's log.
        if (e.held) {
            log(NightEvent.Alert(e.startedAt, e.endedAt, e.mode, alerted = false))
            return
        }
        // Crying that started and ended while the two phones couldn't reach each other: over now, so no alarm, but
        // the parent must know it happened (a notice, and the night's log says so).
        if (e.missed) {
            log(NightEvent.Alert(e.startedAt, e.endedAt, e.mode, alerted = false, missed = true))
            platform.notifier.showAlert(strings.missedTitle(e.mode, pairing.babyName), strings.missedBody, AlarmKind.WARNING)
            platform.sound.chime(AlarmKind.WARNING)
            return
        }
        val alert = _ui.value.alert
        // The end of another alert than the one running (an earlier cry's end that waited out a gap, or a test's that
        // overlapped a real cry): it goes in the log, the running alert goes on.
        if (alert == null || alert.startedAt != e.startedAt || alert.test != e.test) {
            if (!e.test) log(NightEvent.Alert(e.startedAt, e.endedAt, e.mode, alerted = true))
            return
        }
        val mono = elapsed()
        if (!alert.test) log(NightEvent.Alert(e.startedAt, e.endedAt, e.mode, alerted = mono >= snoozedUntilAt))
        stopAlarm()
        platform.notifier.clearAlert()
        _ui.update { it.copy(alert = null, state = SessionState.QUIET, stateSince = clock()) }
        // A while longer to hear how things settle, unless the parent stopped the alert's sound.
        if (!alertSoundStopped) {
            hearUntil = maxOf(hearUntil, mono + AFTER_ALERT_MS)
            wantCall(mono + AFTER_ALERT_MS)
        }
    }

    // ---------- user actions ----------

    /** "I'm going": the alarm stops and the nursery sound mutes here, so it doesn't echo once you're in the room. */
    fun acknowledgeAlert() {
        val now = clock()
        val mono = elapsed()
        stopAlarm()
        platform.notifier.clearAlert()
        mutedUntilAt = mono + GOING_MUTE_MS
        _ui.update { it.copy(alert = it.alert?.copy(acknowledged = true), mutedUntil = now + GOING_MUTE_MS, goingMute = true) }
        log(NightEvent.Action(now, "going"))
        updatePlayback()
    }

    /** Mutes or unmutes the nursery's sound on this phone (alarms still sound). A mute ends by itself after a while. */
    fun setSoundMuted(muted: Boolean) {
        val now = clock()
        val mono = elapsed()
        mutedUntilAt = if (muted) mono + MANUAL_MUTE_MS else 0L
        _ui.update { it.copy(mutedUntil = if (muted) now + MANUAL_MUTE_MS else 0, goingMute = false) }
        updatePlayback()
    }

    /** "Quiet 5 min": no alarm sounds for five minutes; alerts are still logged and shown. */
    fun snooze(minutes: Int = 5) {
        val now = clock()
        val mono = elapsed()
        val duration = minutes * 60_000L
        stopAlarm()
        platform.notifier.clearAlert()
        snoozedUntilAt = mono + duration
        _ui.update { it.copy(snoozedUntil = now + duration, alert = it.alert?.copy(acknowledged = true)) }
    }

    fun cancelSnooze() {
        snoozedUntilAt = 0L
        _ui.update { it.copy(snoozedUntil = 0L) }
    }

    fun setMode(mode: ListenMode) {
        // Choosing the mode that is already on changes nothing (stopping an alert's sound is [stopAlertSound]).
        if (mode == _ui.value.mode) return
        val mono = elapsed()
        _ui.update { it.copy(mode = mode) }
        onModeChanged(mode)
        if (mode == ListenMode.LIVE) wantCall(mono) else { wantedUntil = mono; hearUntil = 0 }
        updatePlayback()
    }

    /**
     * "Turn off" on the alert's sound: the nursery plays here during an alert and for a while after it ([alertSound]);
     * this ends that now, until the next alert. The alert itself, its alarm and the log go on.
     */
    fun stopAlertSound() {
        alertSoundStopped = true
        hearUntil = 0
        wantedUntil = elapsed()
        updatePlayback()
    }

    /** What the baby phone alerts for; it keeps it for next time, as does this phone. */
    fun setAlertMode(mode: AlertMode) {
        store.settings = store.settings.copy(alertMode = mode.name)
        _ui.update { it.copy(alertMode = mode) }
        send(SettingsMsg(mode))
    }

    fun setWatching(on: Boolean, pinned: Boolean = false) {
        if (on == _ui.value.watching && pinned == _ui.value.videoPinned) return
        send(Command(Command.VIDEO, on))
        videoTimer?.cancel()
        val now = clock()
        val mono = elapsed()
        val minutes = store.settings.videoAutoStopMinutes
        val duration = minutes * 60_000L
        videoEndsAtMono = if (on && !pinned) mono + duration else 0L
        videoRequestedAtMono = if (on && !_ui.value.watching) mono else if (on) videoRequestedAtMono else 0L
        val endsAt = if (on && !pinned) now + duration else 0L
        _ui.update {
            it.copy(
                watching = on, videoPinned = on && pinned, videoEndsAt = endsAt, videoSound = on && it.videoSound,
                videoActive = if (on) it.videoActive else false,
                videoRequestedAt = if (on && !it.watching) now else if (on) it.videoRequestedAt else 0,
            )
        }
        if (on) {
            log(NightEvent.Action(now, "video"))
            wantCall(mono + 60_000)
            if (!pinned) videoTimer = scope.launch {
                delay(duration)
                setWatching(false)
            }
        }
        updatePlayback()
    }

    /**
     * The speaker button on the video: hear the nursery while watching, or not. In "Alerts only" this turns sound on
     * just for this viewing; in "Hear everything" (or after an alert) turning it off is a mute.
     */
    fun setVideoSound(on: Boolean) {
        val mono = elapsed()
        if (on) {
            mutedUntilAt = 0L
            _ui.update { it.copy(videoSound = it.watching, mutedUntil = 0, goingMute = false) }
        } else {
            _ui.update { it.copy(videoSound = false) }
            if (hearing(mono)) setSoundMuted(true)
        }
        updatePlayback()
    }

    fun setTalking(on: Boolean) {
        if (on == _ui.value.talking) return
        _ui.update { it.copy(talking = on) }
        send(Command(Command.TALK, on))
        if (on) wantCall(elapsed() + 60_000)
        peer?.setTalking(on)
        applyPlaybackGain()
    }

    /**
     * Listening volume on this phone, remembered for next time. Set by hand, it also ends a howl guard's cut: the
     * parent chose how loud it plays (if it howls again, the guard lowers it again).
     */
    fun setListenVolume(volume: Float) {
        val v = volume.coerceIn(app.plainoss.babymonitor.platform.MIN_LISTEN_VOLUME, app.plainoss.babymonitor.platform.MAX_PLAYBACK_GAIN)
        store.settings = store.settings.copy(listenVolume = v)
        howlGuard.restore()
        _ui.update { it.copy(listenVolume = v) }
        applyPlaybackGain()
    }

    /** Back to the parent's volume after the howl guard lowered it (they left the nursery, or want it anyway). */
    fun restoreSound() {
        howlGuard.restore()
        applyPlaybackGain()
    }

    /** The nursery's night light: screen glow brightness (0 = off) and flashlight. */
    fun setLight(light: NightLight) {
        val now = clock()
        val mono = elapsed()
        send(Command(Command.GLOW, light.on, level = light.level, torch = light.torch))
        sendingUntilAt = mono + SEND_TIMEOUT_MS
        _ui.update { it.copy(light = light, sending = now + SEND_TIMEOUT_MS) }
    }

    /** Films with the nursery's other camera. */
    fun flipCamera() {
        val front = !_ui.value.nurseryFront
        send(Command(Command.CAMERA, true, front = front))
        _ui.update { it.copy(nurseryFront = front) }
    }

    /** The app moved to the background or came back; iOS needs the call to stay alive while away. */
    fun setInBackground(background: Boolean) {
        inBackground = background
        if (background && keepCallInBackground) wantCall(elapsed())
        updatePlayback()
        updateHears()
        updateScreen()
    }

    /**
     * The monitor screen is open (or closed). While it is, in the foreground, the baby phone reports every couple of
     * seconds, so a gap shows as "Checking connection…" within seconds and a drop within [SCREEN_STALE_MS].
     */
    fun setScreenShown(shown: Boolean) {
        screenShown = shown
        updateScreen()
    }

    private fun updateScreen() {
        val want = screenShown && !inBackground && running
        if (want == screenAsked) return
        screenAsked = want
        // The baby phone's last quiet status may be up to 15 s old: the first moments count as heard.
        if (want) screenSinceAt = elapsed()
        send(Command(Command.SCREEN, want))
    }

    /**
     * The monitor screen shows (or stops showing) what the nursery hears. The nursery reports it only while asked,
     * and only while this app is in the foreground, so a phone in a pocket causes no traffic.
     */
    fun setHearsShown(shown: Boolean) {
        hearsShown = shown
        updateHears()
    }

    /** The details of what the nursery hears (its top sounds, [ParentUi.top]) are open on top of it, or closed. */
    fun setHearsDetailShown(shown: Boolean) {
        detailShown = shown
        updateHears()
    }

    private fun updateHears() {
        val want = hearsShown && !inBackground && running
        val wantDetail = want && detailShown
        if (want == hearsAsked && wantDetail == detailAsked) return
        hearsAsked = want
        detailAsked = wantDetail
        send(hearsCommand())
        if (!want) _ui.update { it.copy(hears = null) }
        if (!wantDetail) _ui.update { it.copy(top = null) }
    }

    private fun hearsCommand() = Command(Command.HEARS, hearsAsked, detail = detailAsked.takeIf { it })

    /** Plays the alarm briefly; a real alarm that starts meanwhile keeps ringing. */
    fun testAlarm() {
        if (alarmOn != null && alarmOn != AlarmKind.TEST) return
        startAlarm(AlarmKind.TEST)
        scope.launch {
            delay(AppController.TEST_ALARM_MS)
            if (alarmOn == AlarmKind.TEST) stopAlarm()
        }
    }

    // ---------- call management ----------

    private fun wantCall(until: Long) {
        wantedUntil = maxOf(wantedUntil, until)
        if (peer == null && _ui.value.nurseryOnline && channelUp()) scope.launch { openCall() }
        updatePlayback()
    }

    /** Whether the parent should hear the nursery right now. */
    private fun hearing(now: Long): Boolean {
        val u = _ui.value
        return u.mode == ListenMode.LIVE || chosenSound(u) || alertSound(now)
    }

    /** Sound the parent asked for: the video's, or while talking. */
    private fun chosenSound(u: ParentUi) = (u.watching && u.videoSound) || u.talking

    /** Sound only because of an alert: while it lasts and for a while after ([hearUntil]), unless stopped. */
    private fun alertSound(now: Long): Boolean = !alertSoundStopped && (_ui.value.alert != null || now < hearUntil)

    /** Whether a call should run: to hear, to watch or talk (even silently), or (iOS) to stay alive in the background, muted. */
    private fun callWanted(now: Long): Boolean {
        val u = _ui.value
        return hearing(now) || u.watching || u.talking || (inBackground && keepCallInBackground)
    }

    /**
     * How loud the nursery plays: the listening volume, lowered while the howl guard acts, and ducked while talking
     * (half duplex, so the parent's voice doesn't loop back through the nursery).
     */
    private fun applyPlaybackGain() {
        val gain = howlGuard.apply(_ui.value.listenVolume)
        _ui.update { it.copy(loweredVolume = if (howlGuard.active) gain else null) }
        peer?.setPlaybackGain(if (_ui.value.talking) minOf(gain, TALKING_DUCK_GAIN) else gain)
    }

    /** Called on an audio thread with what the nursery sends; a howl lowers this phone's speaker. */
    private fun onReceivedPcm(pcm: ShortArray, count: Int) {
        if (!howlLock.tryLock()) return
        try {
            howlDetector.process(pcm, count) { scope.launch { onHowl() } }
        } finally {
            howlLock.unlock()
        }
    }

    private fun onHowl() {
        val mono = elapsed()
        // Only this phone's own playback can howl here; a muted phone hears another parent's howl.
        if (!hearing(mono) || mono < mutedUntilAt) return
        if (!howlGuard.onHowl(mono)) return
        applyPlaybackGain()
    }

    /** Hear the nursery only when it matters; otherwise the stream stays silent. */
    private fun updatePlayback() {
        val mono = elapsed()
        val hear = hearing(mono)
        peer?.setPlaybackMuted(!hear || mono < mutedUntilAt)
        _ui.update {
            val heard = hear && it.call == CallState.LIVE
            it.copy(hearing = heard, alertSound = heard && it.mode != ListenMode.LIVE && !chosenSound(it))
        }
    }

    private suspend fun openCall() {
        if (peer != null) return
        val id = randomId(8)
        session = id
        remoteSet = false
        pendingIce.clear()
        _ui.update { it.copy(call = CallState.CONNECTING) }
        val newPeer = platform.media.createPeer(
            PeerConfig(PeerRole.PARENT, iceServers),
            object : PeerListener {
                // WebRTC calls these on its own threads: everything happens in this engine's scope.
                override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
                    scope.launch { if (session == id) send(Ice(id, candidate, sdpMid, sdpMLineIndex)) }
                }
                override fun onState(state: PeerState) {
                    scope.launch {
                        if (session != id) return@launch
                        when (state) {
                            PeerState.CONNECTED -> {
                                callRetry = 0
                                _ui.update { it.copy(call = CallState.LIVE) }
                                updatePlayback()
                            }
                            PeerState.FAILED, PeerState.CLOSED -> closeCall(retry = true)
                            PeerState.DISCONNECTED -> _ui.update { it.copy(call = CallState.CONNECTING) }
                            else -> Unit
                        }
                    }
                }
                override fun onRemoteVideo(active: Boolean) {
                    scope.launch { if (session == id) _ui.update { it.copy(videoActive = active, videoHandle = peer?.videoHandle) } }
                }
                override fun onNegotiationNeeded() {
                    scope.launch { if (session == id && remoteSet) sendOffer(id) }
                }
            },
        )
        peer = newPeer
        applyPlaybackGain()
        newPeer.setTalking(_ui.value.talking)
        howlLock.withLock { howlDetector.reset() }
        newPeer.setReceivedAudioSink(::onReceivedPcm)
        sendOffer(id)
        answerTimeout?.cancel()
        answerTimeout = scope.launch {
            delay(ANSWER_TIMEOUT_MS)
            if (session == id && !remoteSet) closeCall(retry = true)
        }
    }

    /** The offer (with its DTLS fingerprint) travels sealed: only the paired baby phone can read and answer it. */
    private suspend fun sendOffer(id: String) {
        val sdp = peer?.offer() ?: return
        send(Offer(sdp, id))
    }

    /** The answer came sealed with the pair key: it is the paired baby phone's, fingerprint and all. */
    private suspend fun onAnswer(a: Answer) {
        if (a.session != session || a.from != pairing.babyDeviceId) return
        peer?.applyAnswer(a.sdp)
        remoteSet = true
        answerTimeout?.cancel()
        pendingIce.forEach { peer?.addIceCandidate(it.candidate, it.sdpMid, it.sdpMLineIndex) }
        pendingIce.clear()
        updatePlayback()
    }

    private fun closeCall(retry: Boolean) {
        val s = session
        peer?.close()
        peer = null
        session = null
        remoteSet = false
        answerTimeout?.cancel()
        if (s != null && _ui.value.signalUp) send(Hangup(s))
        _ui.update { it.copy(call = CallState.OFF, hearing = false, videoActive = false, videoHandle = null, relayed = false, roundTripMs = null) }
        if (retry && running && callWanted(elapsed())) {
            val wait = CALL_RETRY_MS[minOf(callRetry, CALL_RETRY_MS.lastIndex)]
            callRetry++
            scope.launch {
                delay(wait)
                if (peer == null && callWanted(elapsed()) && _ui.value.nurseryOnline && channelUp()) openCall()
            }
        }
    }

    // ---------- every second ----------

    private suspend fun tick() {
        val now = clock()
        val mono = elapsed()
        var u = _ui.value
        // An alert whose end never arrived (the baby phone restarted or lost its connection meanwhile) closes
        // once the nursery reports quiet again for a while; test alerts close on their own.
        u.alert?.let { a ->
            val quietFor = mono - maxOf(alertAt, lastNoisyAt)
            val stale = if (a.test) mono - alertAt > TEST_ALERT_MAX_MS else u.state == SessionState.QUIET && quietFor > ORPHAN_ALERT_MS
            if (stale && u.nurseryOnline) onAlertEnd(AlertEnd(a.startedAt, now, a.mode, test = a.test))
        }
        u = _ui.value
        val link = updateLink()
        when (link) {
            // Only a link that was up can be lost: waiting for a nursery phone that hasn't started isn't an alarm.
            is LinkStatus.Lost -> if (alarmOn == null && mono >= snoozedUntilAt && _ui.value.everConnected) {
                startAlarm(AlarmKind.CONNECTION_LOST)
                // Blame the right phone: without internet here, the baby phone may be fine.
                if (_ui.value.networkUp) platform.notifier.showAlert(strings.lostTitle, strings.lostBody, AlarmKind.CONNECTION_LOST)
                else platform.notifier.showAlert(strings.offlineTitle, strings.offlineBody, AlarmKind.CONNECTION_LOST)
                lostLoggedAt = link.since
            }
            LinkStatus.Ok -> {
                if (alarmOn == AlarmKind.CONNECTION_LOST) {
                    stopAlarm()
                    platform.notifier.clearAlert()
                }
                if (lostLoggedAt > 0) {
                    log(NightEvent.LinkLost(lostLoggedAt, now))
                    lostLoggedAt = 0
                }
            }
            else -> Unit
        }

        // Open or close the call as needed.
        u = _ui.value
        // Ask the server to sweep stale sockets only when a status is overdue (zero cost on healthy nights).
        updateOnlineSince(mono)
        if (wasOnline) {
            val since = maxOf(heardAt, screenSinceAt, onlineSinceAt)
            val checkAfter = if (screenAsked || heardAt < onlineSinceAt) PULSE_GAP_MS else CHECK_AFTER_MS
            if (mono - since >= checkAfter && mono - lastCheckSent >= CHECK_EVERY_MS) {
                lastCheckSent = mono
                this.link?.checkPeer()
            }
        }
        val wanted = callWanted(mono)
        if (wanted && peer == null && u.nurseryOnline && channelUp() && callRetry == 0) openCall()
        if (!wanted && peer != null && mono - wantedUntil > LINGER_MS) closeCall(retry = false)

        // Live level from the call while it runs, plus monotonic deadlines projected onto the wall clock.
        val stats = peer?.currentStats()
        _ui.update {
            it.copy(
                level = stats?.inboundAudioLevel ?: it.level,
                relayed = stats?.relayed ?: it.relayed,
                roundTripMs = stats?.roundTripMs ?: it.roundTripMs,
                mutedUntil = wallDeadline(mutedUntilAt, mono, now, it.mutedUntil),
                snoozedUntil = wallDeadline(snoozedUntilAt, mono, now, it.snoozedUntil),
                sending = wallDeadline(sendingUntilAt, mono, now, it.sending),
                torchOffAt = wallDeadline(torchOffAtMono, mono, now, it.torchOffAt),
                videoEndsAt = wallDeadline(videoEndsAtMono, mono, now, it.videoEndsAt),
                videoRequestedAt = wallPast(videoRequestedAtMono, mono, now, it.videoRequestedAt),
            )
        }
        if (howlGuard.tick(mono)) applyPlaybackGain()
        // The nursery holds new alerts while this alarm rings, and forgets that unless reminded.
        if (alarmOn != null && mono - alarmSentAt >= ALARM_REPEAT_MS) sendAlarm(true)
        updatePlayback()
        updateConn()
    }

    private fun wallDeadline(deadlineMono: Long, mono: Long, now: Long, currentWall: Long): Long = when {
        deadlineMono <= 0L || mono >= deadlineMono -> 0L
        currentWall > 0L && kotlin.math.abs((now + (deadlineMono - mono)) - currentWall) < 1_000L -> currentWall
        else -> now + (deadlineMono - mono)
    }

    private fun wallPast(startMono: Long, mono: Long, now: Long, currentWall: Long): Long = when {
        startMono <= 0L -> 0L
        currentWall > 0L && kotlin.math.abs((now - (mono - startMono)) - currentWall) < 1_000L -> currentWall
        else -> now - (mono - startMono)
    }

    /**
     * Whether the baby phone is heard ([ParentUi.link]): on every tick, and at once when something changes. Only its
     * sealed statuses count, call or no call: a call can stay up while the app on the baby phone no longer works.
     * Measured on the monotonic clock; the times it reports are moved to the wall clock for display.
     */
    private fun updateLink(): LinkStatus {
        val u = _ui.value
        val mono = elapsed()
        // Status arrives at least every 15 s (every 2 s while the screen is open); much longer silence means the baby
        // phone is gone even if the server hasn't noticed its dead socket yet.
        val staleAfter = if (screenAsked) SCREEN_STALE_MS else STALE_MS
        val heard = maxOf(heardAt, screenSinceAt)
        // Whether or not the server noticed yet (it may still list the baby phone, or say it left just now).
        val stale = heardAt > 0 && mono - heard > staleAfter
        // The silence began when the next status was due (not at the last one): the alarm sounds 30 s after that,
        // so a real loss alarms 30–45 s after the baby phone was last heard, while this phone's own brief network
        // change (found within 5–20 s, reconnected at once) recovers before it.
        if (stale) linkMonitor.badSinceAtLeast(heard + if (screenAsked) NurseryEngine.SCREEN_STATUS_MS else NurseryEngine.QUIET_STATUS_MS)
        // Unpaired ends monitoring via onUnpaired() (which sounds the alarm immediately once monitored), so LinkMonitor doesn't also run a 30 s loss timer.
        // No network on this phone means nothing can arrive, even before the old socket notices it's dead.
        val link = linkMonitor.update(mono, u.signalUp && u.networkUp, u.nurseryOnline && babyHeard && !stale, nurseryEnded || u.unpaired).toWall(mono)
        val monitored = !u.everConnected && link == LinkStatus.Ok
        _ui.update { it.copy(link = link, everConnected = it.everConnected || link == LinkStatus.Ok) }
        if (monitored) onMonitored()
        return link
    }

    /** A link status measured on the monotonic clock, with its time on the wall clock. */
    private fun LinkStatus.toWall(mono: Long): LinkStatus = when (this) {
        is LinkStatus.Degraded -> LinkStatus.Degraded(clock() - (mono - since))
        is LinkStatus.Lost -> LinkStatus.Lost(clock() - (mono - since))
        else -> this
    }

    private fun updateOnlineSince(mono: Long) {
        val u = _ui.value
        val onlineNow = u.signalUp && u.nurseryOnline
        if (onlineNow && !wasOnline) onlineSinceAt = mono
        wasOnline = onlineNow
    }

    /** The link and the state it puts this phone in, at once, after the server or the network said something new. */
    private fun refreshConn() {
        updateOnlineSince(elapsed())
        updateLink()
        updateConn()
    }

    /** Decides [ParentUi.conn] from the link and what the server said: on every tick and with [refreshConn]. */
    private fun updateConn() {
        val u = _ui.value
        val link = u.link
        val mono = elapsed()
        val conn = if (u.unpaired) ParentConn.Unpaired else if (!u.networkUp) ParentConn.ThisPhoneOffline(offlineAlarmAt(u)) else when (link) {
            LinkStatus.Ok -> {
                // Green only while something arrives: a gap of a few seconds (with the screen open) turns it amber.
                val heard = maxOf(heardAt, screenSinceAt)
                if (!screenAsked || mono - heard <= PULSE_GAP_MS) ParentConn.Monitoring else ParentConn.Gap
            }
            LinkStatus.Ended -> if (u.everConnected) ParentConn.Stopped(endedAt) else ParentConn.Checking
            is LinkStatus.Lost -> if (u.everConnected) ParentConn.Lost(link.since) else beforeConnected(mono)
            is LinkStatus.Degraded -> if (u.everConnected) ParentConn.Dropped(link.since) else beforeConnected(mono)
        }
        if (!u.everConnected && !toldNotListening) notListening()?.let {
            toldNotListening = true
            onNotListening(it)
        }
        if (conn == u.conn) return
        _ui.update { it.copy(conn = conn) }
        // Waiting for a baby phone that stopped: a chime when it starts again, as the stopped screen promises.
        if (conn is ParentConn.Stopped) waitedForBaby = true
        if (conn == ParentConn.Monitoring && waitedForBaby) {
            waitedForBaby = false
            platform.sound.chime(AlarmKind.CONNECTED)
        }
    }

    /** This session showed the baby phone stopped: it chimes once it is monitored again. */
    private var waitedForBaby = false

    /** Offline mid-session: when the connection-lost alarm sounds (the link to the baby phone counts as dropped). */
    private fun offlineAlarmAt(u: ParentUi): Long? = if (!u.everConnected) null else when (val link = u.link) {
        is LinkStatus.Degraded -> link.since + LOST_AFTER_MS
        is LinkStatus.Lost -> link.since + LOST_AFTER_MS
        else -> null
    }

    /** Not monitored yet this session: checking, unless this phone can't reach the server. */
    private fun beforeConnected(mono: Long): ParentConn =
        if (welcomed || mono - startedElapsed < CHECK_MAX_MS) ParentConn.Checking else ParentConn.ThisPhoneOffline()

    /** [onNotListening] was called. */
    private var toldNotListening = false

    /**
     * Not monitored yet: how the baby phone stands if the server says it isn't listening (null while it does, or before
     * the server answered).
     */
    private fun notListening(): BabyPhoneStatus? = when {
        !welcomed || _ui.value.nurseryOnline || _ui.value.unpaired -> null
        nurseryEnded -> BabyPhoneStatus.NotListening(endedAt)
        else -> goneAt?.let { BabyPhoneStatus.Unreachable(it) } ?: when (val baby = babyAtWelcome) {
            is BabyPhoneStatus.NotListening, is BabyPhoneStatus.Unreachable -> baby
            // Listed as listening in the welcome, then stopped or on its pairing screen: not started there.
            else -> BabyPhoneStatus.NotListening(null)
        }
    }

    private fun startAlarm(kind: AlarmKind) {
        alarmOn = kind
        // Sound and vibration, both repeating until stopAlarm (a phone on silent still buzzes the whole time).
        platform.sound.startAlarm(kind)
        // If this phone is in the nursery, the nursery hears the alarm: it mustn't raise a new alert from it.
        sendAlarm(true)
    }

    private fun stopAlarm() {
        if (alarmOn == null) return
        alarmOn = null
        platform.sound.stopAlarm()
        sendAlarm(false)
    }

    private fun sendAlarm(on: Boolean) {
        alarmSentAt = elapsed()
        send(Command(Command.ALARM, on))
    }

    private fun log(event: NightEvent) {
        store.addNightEvent(event, clock())
        _ui.update { it.copy(events = store.nightEvents().filter { e -> e.at >= it.startedAt }) }
    }

    /**
     * Ends this phone's session: no call, alarm, alert or notification is left, and the link closes. The baby phone
     * keeps listening for the other parent phones ([stopNurseryRemotely] stops it too).
     */
    fun stop() {
        if (!running) {
            scope.cancel()
            return
        }
        running = false
        if (_ui.value.watching) send(Command(Command.VIDEO, false))
        closeCall(retry = false)
        stopAlarm()
        platform.notifier.clearAlert()
        log(NightEvent.Stopped(clock()))
        link?.stop(sayBye = true)
        platform.session.stop()
        scope.cancel()
    }

    companion object {
        /** After "I'm going": time to walk to the nursery and settle the baby. */
        const val GOING_MUTE_MS = 10 * 60_000L
        const val MANUAL_MUTE_MS = 30 * 60_000L
        /** How long to show "Sending…" before giving up waiting for the nursery to confirm. */
        const val SEND_TIMEOUT_MS = 3_000L
        const val LOST_AFTER_MS = 30_000L
        const val TEST_ALERT_MAX_MS = 10_000L
        const val ORPHAN_ALERT_MS = 20_000L
        const val STALE_MS = 40_000L
        /** How long without a sealed status before asking the server to sweep stale sockets. */
        const val CHECK_AFTER_MS = NurseryEngine.QUIET_STATUS_MS + 5_000L
        /** Minimum interval between on-demand server liveness checks while a status is overdue. */
        const val CHECK_EVERY_MS = 10_000L
        /** With the monitor screen open the baby phone reports every 2 s: this long without anything is a drop. */
        const val SCREEN_STALE_MS = 10_000L
        /** With the monitor screen open, this long without anything turns "Monitoring" into "Checking connection…". */
        const val PULSE_GAP_MS = 5_000L
        /** How long a new session waits for the server's first answer before blaming this phone's connection. */
        const val CHECK_MAX_MS = 10_000L
        const val ALERT_LISTEN_MS = 60_000L
        const val AFTER_ALERT_MS = 30_000L
        const val LINGER_MS = 15_000L
        const val ANSWER_TIMEOUT_MS = 15_000L
        const val LOW_BATTERY = 15
        /** How often a ringing alarm is confirmed to the nursery (it forgets after [NurseryEngine.ALARM_HOLD_MS]). */
        const val ALARM_REPEAT_MS = 15_000L
        val CALL_RETRY_MS = listOf(1_000L, 3_000L, 8_000L, 15_000L)
    }
}

/** The gentle alert style: one chime and a double vibration instead of the looping alarm. */
fun gentleAlert(platform: Platform) {
    platform.sound.chime(AlarmKind.CRY)
    platform.device.vibrate(longArrayOf(0, 400, 200, 400))
}
