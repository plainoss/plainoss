package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.noise.ClassifierScores
import app.plainoss.babymonitor.noise.AlertDetector
import app.plainoss.babymonitor.noise.HeardTracker
import app.plainoss.babymonitor.noise.LevelMeter
import app.plainoss.babymonitor.noise.RoomLevel
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.platform.Peer
import app.plainoss.babymonitor.platform.PeerConfig
import app.plainoss.babymonitor.platform.PeerListener
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.platform.PeerState
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.platform.answerOffer
import app.plainoss.babymonitor.protocol.Alert
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.AlertEnd
import app.plainoss.babymonitor.protocol.Answer
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Devices
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.HeardSound
import app.plainoss.babymonitor.protocol.Hangup
import app.plainoss.babymonitor.protocol.Ice
import app.plainoss.babymonitor.protocol.IceServer
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.Offer
import app.plainoss.babymonitor.protocol.PendingDevices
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

data class NurseryUi(
    val connected: Boolean = false,
    /**
     * The parent phones listening right now: connected to the room and monitoring (they talk to this phone). A phone
     * that only checks whether this one listens isn't one.
     */
    val listeners: List<DeviceInfo> = emptyList(),
    val level: Float = 0f,
    val state: SessionState = SessionState.QUIET,
    /** Set while this phone can't hear crying (shown here and reported to the parents). */
    val problem: NurseryProblem? = null,
    val cameraOn: Boolean = false,
    val light: NightLight = NightLight.OFF,
    /** Filming with the front camera. */
    val frontCamera: Boolean = false,
    val parentTalking: Boolean = false,
    val batteryPercent: Int = -1,
    val charging: Boolean = false,
    val startedAt: Long = 0,
    /** What this phone alerts for (the parent phone sets it). */
    val alertMode: AlertMode = AlertMode.CRYING,
    /** The room or this phone was removed on the server. */
    val unpaired: Boolean = false,
)

/**
 * The nursery phone's session: listens, detects crying (the platform's [app.plainoss.babymonitor.noise.SoundClassifier]
 * scores the microphone, [AlertDetector] decides), reports to the parent phones, answers their calls, and carries out
 * their commands (camera, glow, talk-back).
 */
class NurseryEngine(
    parentScope: CoroutineScope,
    private val platform: Platform,
    private val api: SignalBackend,
    private val store: AppStore,
    private val key: () -> DeviceKey,
    private val ws: WsFactory,
    /** Parent phones asking to listen: they may come while this phone listens too. */
    private val requests: ParentRequests,
) {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    /** Wall clock: for what parents show and log (when a cry started). */
    private val clock = platform.device::nowMs
    /** Monotonic: for intervals (heartbeats, how long the microphone has been silent). */
    private val elapsed = platform.device::elapsedMs
    private val room get() = store.pairings.nursery ?: error("no room")

    private val _ui = MutableStateFlow(NurseryUi())
    val ui: StateFlow<NurseryUi> = _ui.asStateFlow()

    private val detector = AlertDetector(store.settings.alerts)
    private val roomLevel = RoomLevel()
    /** What the running alert is for: the mode when it started. */
    private var alertMode = detector.mode
    private val heard = HeardTracker()
    private val levelMeter = LevelMeter()
    private val levelLock = Mutex()

    /** The classifier is running and gets the microphone. */
    @kotlin.concurrent.Volatile private var detecting = false
    /** Samples fed to the classifier (audio thread), and that count when its last scores arrived: a stall shows as a gap. */
    @kotlin.concurrent.Volatile private var samplesFed = 0L
    @kotlin.concurrent.Volatile private var fedAtLastScores = 0L
    @kotlin.concurrent.Volatile private var stalled = false
    /** The microphone couldn't be opened at all. */
    private var micFailed = false
    /** When (monotonic) the microphone last delivered sound: one that goes quiet (its recorder died and retries) shows. */
    @kotlin.concurrent.Volatile private var lastPcmAt = 0L
    private var link: PeerLink? = null
    private var iceServers: List<IceServer> = emptyList()
    private val calls = mutableMapOf<String, Call>()
    private val watchers = mutableSetOf<String>()
    /**
     * Parents whose monitor screen shows what this phone hears ([Command.HEARS]), each with whether it also shows the
     * top sounds ([Command.detail]); only then do statuses carry them.
     */
    private val hearsViewers = mutableMapOf<String, Boolean>()
    /** What the last status told them, and when: changes go out at most every [HEARS_MIN_MS]. */
    private var hearsSent: HearsReport? = null
    private var hearsSentAt = Long.MIN_VALUE / 2

    /** What the statuses tell the parents that show it, if any do. */
    private data class HearsReport(val heard: Heard, val top: List<HeardSound>?)

    private fun hearsReport(): HearsReport? {
        if (hearsViewers.isEmpty()) return null
        return HearsReport(heard.heard, if (true in hearsViewers.values) heard.top else null)
    }
    private val talkers = mutableSetOf<String>()
    /** Parents whose monitor screen is open ([Command.SCREEN]): quiet statuses come every [SCREEN_STATUS_MS]. */
    private val screenViewers = mutableSetOf<String>()
    private var alertStartedAt = 0L
    private var lastStatusSent = Long.MIN_VALUE / 2
    private var lastStateSent: SessionState? = null
    private var running = false

    /** Called once the session has ended, including when a parent phone stopped it. */
    var onStopped: (() -> Unit)? = null

    private inner class Call(val parentId: String, val session: String, val peer: Peer) {
        var remoteSet = false
        /** The media connection is up: only then does the parent's talk-back play here. */
        var live = false
        val pendingIce = mutableListOf<Ice>()
    }

    fun start() {
        if (running) return
        running = true
        val p = room
        _ui.update { it.copy(startedAt = clock(), alertMode = detector.mode, frontCamera = store.settings.frontCamera) }
        platform.media.setCameraFacing(store.settings.frontCamera)
        platform.session.startNursery("")

        val client = SignalClient(
            scope, ws, { api.wsUrl(p.roomId, key(), p.myDeviceId, listening = true) }, elapsed,
            onServerTime = api::learnServerTime,
        )
        // Every message to and from a parent phone is sealed with that phone's pair key.
        val link = PeerLink(scope, client, Role.BABY) { id -> room.parentKeys[id]?.key?.fromB64u() }
        this.link = link
        scope.launch { link.messages.collect(::onMessage) }
        scope.launch {
            // A parent's channel opened: it hears how things stand, what it missed meanwhile, then a cry still going (in
            // that order, so an earlier cry's end never reads as the end of the one going on).
            link.ready.collect { parent ->
                link.send(parent, status())
                undelivered.remove(parent)?.forEach { if (!link.send(parent, it)) keep(parent, it) }
                if (alertStartedAt > 0 && link.send(parent, Alert(alertMode, level = _ui.value.level, startedAt = alertStartedAt))) notAlerted -= parent
            }
        }
        scope.launch {
            client.state.collect { s ->
                _ui.update { it.copy(connected = s is ConnState.Connected, unpaired = s is ConnState.Unpaired) }
                if (s is ConnState.Connected) iceServers = s.welcome.iceServers
            }
        }
        // A new network: the socket must prove itself at once (or is replaced), not 20 s later.
        scope.launch { merge(platform.device.online.drop(1), platform.device.networkChanges.drop(1)).collect { client.nudge() } }
        scope.launch {
            platform.device.battery.collect { b ->
                _ui.update { it.copy(batteryPercent = b.percent, charging = b.charging) }
                sendStatus(force = true)
            }
        }
        link.start()
        // While no parent has the monitor screen open, send quiet statuses on the ping tick so both share one radio wakeup.
        scope.launch {
            client.pings.collect {
                if (screenViewers.isEmpty() && elapsed() - lastStatusSent >= ALIGN_MIN_STATUS_MS) {
                    sendStatus(force = true)
                }
            }
        }

        // The classifier first, so it hears the microphone from its first sample.
        detecting = platform.classifier.start { scores -> scope.launch { onScores(scores) } }
        lastPcmAt = elapsed()
        micFailed = !platform.media.startNurseryMic { pcm, count -> onPcm(pcm, count) }
        updateProblem()

        // Regular status keeps the parents' "last heard" fresh even when nothing changes.
        scope.launch {
            while (isActive) {
                delay(NOISY_STATUS_MS)
                // A held cry goes out once the parent's sound stopped, and never waits longer than MAX_HOLD_MS.
                if (alertHeld && (!alertHold() || elapsed() - heldAt >= MAX_HOLD_MS)) raiseAlert()
                updateProblem()
                sendHearsIfChanged()
                sendStatus(force = false)
            }
        }
    }

    /**
     * The microphone is broken when it couldn't be opened or delivers nothing (its recorder died and keeps retrying);
     * detection when the model didn't load, or audio goes in and no scores come out.
     */
    private fun updateProblem() {
        val micSilent = elapsed() - lastPcmAt > NO_SOUND_MS
        val problem = when {
            micFailed || micSilent -> NurseryProblem.MICROPHONE
            !detecting || stalled -> NurseryProblem.DETECTION
            else -> null
        }
        if (problem == _ui.value.problem) return
        _ui.update { it.copy(problem = problem) }
        sendStatus(force = true)
    }

    private fun onScores(scores: ClassifierScores) {
        if (!running) return
        fedAtLastScores = samplesFed
        stalled = false
        val mono = elapsed()
        // The detector and heard tracker time windows monotonically: a wall clock set back mustn't keep an alert or sound from ending.
        val change = detector.add(scores, roomLevel.takeSeconds(), mono)
        heard.add(scores, mono)
        _ui.update { it.copy(state = detector.state) }
        when (change) {
            AlertDetector.Change.STARTED -> detectionStarted()
            AlertDetector.Change.ENDED -> detectionEnded()
            null -> Unit
        }
        sendHearsIfChanged()
    }

    /**
     * While a parent shows it, what this phone hears (with the top sounds while one shows the details) goes out when
     * it changes, at most every [HEARS_MIN_MS] (a change held back meanwhile goes with the next status loop): the
     * statuses pass through the signalling server.
     */
    private fun sendHearsIfChanged() {
        val report = hearsReport() ?: return
        if (report == hearsSent) return
        if (elapsed() - hearsSentAt < HEARS_MIN_MS) return
        sendStatus(force = true)
    }

    private fun onPcm(pcm: ShortArray, count: Int) {
        // Called from the platform's audio thread.
        lastPcmAt = elapsed()
        if (count <= 0) return
        if (detecting) {
            platform.classifier.feed(pcm, count)
            samplesFed += count
            if (samplesFed - fedAtLastScores > STALL_SAMPLES) stalled = true
        }
        if (!levelLock.tryLock()) return
        try {
            levelMeter.process(pcm, count) { level ->
                roomLevel.addFrame(LevelMeter.dbOf(level))
                _ui.update { it.copy(level = level) }
            }
        } finally {
            levelLock.unlock()
        }
    }

    /** The detector started hearing what it alerts for. */
    private fun detectionStarted() {
        alertMode = detector.mode
        // The classifier hears the room raw, so a parent's talk-back or alarm playing here can sound like crying: hold
        // the alert while they talk or their alarm rings (and briefly after); if the crying is still going then, it goes out.
        if (alertHold()) {
            alertHeld = true
            heldSince = clock()
            heldAt = elapsed()
            return
        }
        raiseAlert()
    }

    private fun detectionEnded() {
        val now = clock()
        // A cry that was held all along still shows up in the parents' night log (without an alarm now it's over).
        if (alertHeld) deliver { AlertEnd(heldSince, now, alertMode, held = true) }
        alertHeld = false
        if (alertStartedAt > 0) {
            val end = AlertEnd(alertStartedAt, now, alertMode)
            // A parent the alert never reached learns of the whole cry afterwards: it must know it happened.
            deliver { parent -> if (parent in notAlerted) end.copy(missed = true) else end }
        }
        notAlerted.clear()
        alertStartedAt = 0
        sendStatus(force = true)
    }

    /** A cry started while [alertHold]: it goes out once the hold ends, if the cry is still going. */
    private var alertHeld = false
    private var heldSince = 0L
    /** When (monotonic) the held alert started being held. */
    private var heldAt = 0L
    private var torchJob: Job? = null
    private var torchOffAt = 0L
    /** Monotonic, like [ringing]. */
    private var holdEndedAt = Long.MIN_VALUE / 2
    /** Parents whose alarm is ringing, with when (monotonic) they last said so. */
    private val ringing = mutableMapOf<String, Long>()

    /**
     * New alerts wait while a parent's own sound plays in the room: their talk-back (only over a call that is up, as
     * only then does it play here) or their ringing alarm.
     */
    private fun alertHold(): Boolean {
        val now = elapsed()
        val talking = talkers.any { calls[it]?.live == true }
        return talking || ringing.values.any { now - it < ALARM_HOLD_MS } || now - holdEndedAt < HOLD_AFTER_MS
    }

    private fun raiseAlert() {
        alertHeld = false
        alertStartedAt = clock()
        val alert = Alert(alertMode, level = _ui.value.level, startedAt = alertStartedAt)
        notAlerted.clear()
        val l = link
        // A monitoring parent whose channel is closed right now gets it when it opens again, if the cry still goes on.
        for (parent in (l?.readyPeers.orEmpty() + monitoring).distinct()) {
            if (l?.send(parent, alert) != true) {
                notAlerted += parent
                l?.sendAlertPushHint(parent)
            }
        }
        sendStatus(force = true)
    }

    /**
     * Parents that monitor this session (they talked to this phone) and didn't say goodbye: a signalling gap (either
     * phone's network) doesn't make them miss a cry.
     */
    private val monitoring = mutableSetOf<String>()
    /** Monitoring parents the running cry's alert hasn't reached. */
    private val notAlerted = mutableSetOf<String>()
    /** Ends of cries a monitoring parent couldn't be sent yet, per parent, oldest first: sent when its channel opens. */
    private val undelivered = mutableMapOf<String, MutableList<AlertEnd>>()

    /** Sends a cry's end to every parent that can hear it now, and keeps it for each monitoring parent that can't. */
    private fun deliver(endFor: (parent: String) -> AlertEnd) {
        val l = link ?: return
        for (parent in (l.readyPeers + monitoring).distinct()) {
            val end = endFor(parent)
            if (!l.send(parent, end)) keep(parent, end)
        }
    }

    private fun keep(parent: String, end: AlertEnd) {
        if (parent !in monitoring) return
        val list = undelivered.getOrPut(parent) { mutableListOf() }
        list += end
        while (list.size > MAX_UNDELIVERED) list.removeAt(0)
    }

    /** Sends [msg] to every parent phone whose channel is open, each sealed with its own key. */
    private fun broadcast(msg: Msg) {
        val l = link ?: return
        l.readyPeers.forEach { l.send(it, msg) }
    }

    /** Lets the parent hear a test alert during setup. */
    fun testAlert() {
        val now = clock()
        broadcast(Alert(test = true, level = 0.9f, startedAt = now))
        scope.launch {
            delay(4_000)
            broadcast(AlertEnd(now, clock(), test = true))
        }
    }

    private fun sendStatus(force: Boolean) {
        if (link == null) return
        val u = _ui.value
        val mono = elapsed()
        val changed = lastStateSent != u.state
        // Quiet nights send a status every 15 s aligned with the heartbeat (the parent treats 40 s of silence as a lost link);
        // noisy 500 ms level updates only go out while a parent has the monitor screen open.
        // While a parent's monitor screen is open it shows a gap within seconds, so quiet statuses come more often.
        val interval = when {
            screenViewers.isNotEmpty() && u.state != SessionState.QUIET -> NOISY_STATUS_MS
            screenViewers.isNotEmpty() -> SCREEN_STATUS_MS
            else -> if (link?.client?.isConnected == true) QUIET_STATUS_MS + ALIGN_MIN_STATUS_MS else QUIET_STATUS_MS
        }
        if (!force && !changed && mono - lastStatusSent < interval) return
        lastStatusSent = mono
        lastStateSent = u.state
        broadcast(status())
    }

    /** How things stand here, for the parents (with what this phone hears while one shows it). */
    private fun status(): Status {
        val u = _ui.value
        val mono = elapsed()
        val hears = hearsReport()
        if (hears != null) {
            hearsSent = hears
            hearsSentAt = mono
        }
        return (
            Status(
                level = u.level, state = u.state, battery = u.batteryPercent, charging = u.charging,
                camera = u.cameraOn, talk = u.parentTalking, since = u.startedAt,
                glowLevel = u.light.level, torch = u.light.torch, front = u.frontCamera,
                canFlip = platform.media.cameras.canFlip, hasTorch = platform.media.cameras.hasTorch,
                torchLeftS = if (u.light.torch && torchOffAt > 0) ((torchOffAt - mono) / 1000).toInt().coerceAtLeast(0) else 0,
                problem = u.problem,
                hears = hears?.heard, top = hears?.top,
            )
        )
    }

    private suspend fun onMessage(msg: Msg) {
        // A parent that talks to this phone (sealed: it is really that phone) is connected and monitors it: it sends
        // its settings as soon as it connects. This also counts a parent whose new session's socket replaced the one
        // that said goodbye, which the server doesn't announce.
        msg.from?.let { from ->
            if (msg !is Bye) monitoring += from
            if (msg !is Bye && (onlineParents.add(from) or engaged.add(from))) refreshParents()
        }
        when (msg) {
            is Welcome -> {
                requests.update(msg.pending)
                forgetGone(msg.devices)
                onlineParents.clear()
                onlineParents += msg.devices.filter { it.role == Role.PARENT && it.listening }.map { it.id }
                engaged.retainAll(onlineParents)
                saveDevices(msg.devices)
                refreshParents()
            }
            is Presence -> when {
                !msg.online -> dropParent(msg.id)
                msg.listening -> { onlineParents += msg.id; refreshParents() }
                // Connected without a session (stopping this phone): not one that listens.
                else -> { onlineParents -= msg.id; engaged -= msg.id; refreshParents() }
            }
            is Devices -> {
                forgetGone(msg.devices)
                saveDevices(msg.devices)
                refreshParents()
            }
            is PendingDevices -> requests.update(msg.devices)
            is Offer -> onOffer(msg)
            is Ice -> {
                val call = calls[msg.from] ?: return
                if (call.session != msg.session) return
                if (call.remoteSet) call.peer.addIceCandidate(msg.candidate, msg.sdpMid, msg.sdpMLineIndex) else call.pendingIce += msg
            }
            is Hangup -> msg.from?.let { if (calls[it]?.session == msg.session) dropParent(it, keepOnline = true) }
            is Bye -> msg.from?.let {
                // Stopped on purpose: nothing more is kept for it.
                monitoring -= it
                notAlerted -= it
                undelivered -= it
                dropParent(it)
            }
            is Command -> onCommand(msg)
            is SettingsMsg -> {
                detector.mode = msg.alertMode
                store.settings = store.settings.copy(alertMode = msg.alertMode.name)
                _ui.update { it.copy(alertMode = msg.alertMode) }
            }
            else -> Unit
        }
    }

    private val onlineParents = mutableSetOf<String>()
    /** Parents that sent something since they connected: monitoring, not just checking on this phone. */
    private val engaged = mutableSetOf<String>()

    /**
     * A parent phone that was in the room and no longer is (it unpaired itself) is forgotten, pair key and all:
     * paired again, it comes back with a new key. One just allowed isn't in the room's list yet and keeps its key.
     */
    private fun forgetGone(devices: List<DeviceInfo>) {
        val gone = room.parents.map { it.id }.filter { id -> devices.none { it.id == id } }
        if (gone.isEmpty()) return
        gone.forEach {
            link?.forget(it)
            monitoring -= it
            notAlerted -= it
            undelivered -= it
        }
        val goneSet = gone.toSet()
        store.updatePairings { all ->
            all.copy(nursery = all.nursery?.let { it.copy(parentKeys = it.parentKeys - goneSet, parentNames = it.parentNames - goneSet) })
        }
    }

    private fun saveDevices(devices: List<DeviceInfo>) =
        store.updatePairings { all -> all.copy(nursery = all.nursery?.copy(devices = devices.map { it.copy(online = false) })) }

    private fun refreshParents() {
        val known = room.devices.associateBy { it.id }
        val listeners = onlineParents.filter { it in engaged }.sorted().map { known[it] ?: DeviceInfo(it, role = Role.PARENT) }
        _ui.update { it.copy(listeners = listeners) }
    }

    private fun dropParent(id: String, keepOnline: Boolean = false) {
        calls.remove(id)?.peer?.close()
        if (!keepOnline) {
            onlineParents -= id
            engaged -= id
            screenViewers -= id
        }
        if (watchers.remove(id)) applyCamera()
        if (talkers.remove(id)) _ui.update { it.copy(parentTalking = talkers.isNotEmpty()) }
        ringing.remove(id)
        // Not a call thing: a parent that only hung up still has its screen open.
        if (!keepOnline) hearsViewers.remove(id)
        refreshParents()
    }

    /** A call from a parent phone; it is authentic, as it came sealed with that phone's pair key. */
    private suspend fun onOffer(offer: Offer) {
        val from = offer.from ?: return
        onlineParents += from
        val existing = calls[from]
        if (existing != null && existing.session == offer.session) {
            // Renegotiation (talk-back on or off) on the running call.
            val sdp = existing.peer.answerOffer(offer.sdp)
            link?.send(from, Answer(sdp, offer.session))
            return
        }
        existing?.peer?.close()
        calls.remove(from)

        val session = offer.session
        lateinit var call: Call
        val peer = platform.media.createPeer(
            PeerConfig(PeerRole.NURSERY, iceServers),
            object : PeerListener {
                // WebRTC calls these on its own threads: everything happens in this engine's scope.
                override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
                    scope.launch { if (calls[from]?.session == session) link?.send(from, Ice(session, candidate, sdpMid, sdpMLineIndex)) }
                }
                override fun onState(state: PeerState) {
                    if (state == PeerState.CONNECTED) scope.launch { if (calls[from] === call) call.live = true }
                    if (state == PeerState.FAILED || state == PeerState.CLOSED) scope.launch {
                        if (calls[from] === call) dropParent(from, keepOnline = true)
                    }
                }
                override fun onRemoteVideo(active: Boolean) = Unit
                override fun onNegotiationNeeded() = Unit
            },
        )
        peer.setPlaybackGain(app.plainoss.babymonitor.platform.TALK_BACK_GAIN)
        call = Call(from, session, peer)
        calls[from] = call
        val sdp = peer.answerOffer(offer.sdp)
        call.remoteSet = true
        call.pendingIce.forEach { peer.addIceCandidate(it.candidate, it.sdpMid, it.sdpMLineIndex) }
        call.pendingIce.clear()
        peer.setVideoSending(from in watchers)
        link?.send(from, Answer(sdp, session))
        refreshParents()
    }

    private fun onCommand(cmd: Command) {
        val from = cmd.from ?: return
        when (cmd.name) {
            Command.VIDEO -> {
                if (cmd.on) watchers += from else watchers -= from
                applyCamera()
            }
            Command.GLOW -> setLight(
                if (!cmd.on) NightLight.OFF
                else NightLight(level = cmd.level ?: store.settings.glowLevel, torch = cmd.torch ?: false),
            )
            Command.CAMERA -> setFrontCamera(cmd.front ?: !_ui.value.frontCamera)
            Command.TALK -> {
                if (cmd.on) talkers += from else talkers -= from
                if (talkers.isEmpty() && _ui.value.parentTalking) holdEndedAt = elapsed()
                _ui.update { it.copy(parentTalking = talkers.isNotEmpty()) }
            }
            Command.ALARM -> if (cmd.on) ringing[from] = elapsed() else if (ringing.remove(from) != null) holdEndedAt = elapsed()
            // Answered by the status below, which then carries what this phone hears.
            Command.HEARS -> if (cmd.on) hearsViewers[from] = cmd.detail == true else hearsViewers -= from
            Command.SCREEN -> if (cmd.on) screenViewers += from else screenViewers -= from
            Command.STOP -> scope.launch { stop() }
        }
        sendStatus(force = true)
    }

    private fun applyCamera() {
        val on = watchers.isNotEmpty()
        calls.values.forEach { it.peer.setVideoSending(it.parentId in watchers) }
        if (on != _ui.value.cameraOn) {
            _ui.update { it.copy(cameraOn = on) }
            platform.session.updateNursery(cameraOn = on)
        }
    }

    /** The night light: screen glow (drawn by the nursery screen) and the flashlight. */
    fun setLight(light: NightLight) {
        val l = NightLight(level = light.level.coerceIn(0f, 1f), torch = light.torch && platform.media.cameras.hasTorch)
        if (l.level > 0f) store.settings = store.settings.copy(glowLevel = l.level)
        if (l.torch != _ui.value.light.torch) platform.media.setTorch(l.torch)
        // The flashlight is for a quick look: it turns itself off after a while.
        torchJob?.cancel()
        torchOffAt = 0
        if (l.torch) {
            torchOffAt = elapsed() + TORCH_MS
            torchJob = scope.launch {
                delay(TORCH_MS)
                setLight(_ui.value.light.copy(torch = false))
            }
        }
        _ui.update { it.copy(light = l) }
        sendStatus(force = true)
    }

    fun setFrontCamera(front: Boolean) {
        val f = front && platform.media.cameras.hasFront || !platform.media.cameras.hasBack
        store.settings = store.settings.copy(frontCamera = f)
        platform.media.setCameraFacing(f)
        _ui.update { it.copy(frontCamera = f) }
        sendStatus(force = true)
    }

    /**
     * Ends the session at once (synchronously, so a session started right after can't be stopped by this one's
     * leftovers): goodbyes go out first, and whatever fails on the way, the room socket closes and nothing keeps running.
     */
    fun stop() {
        if (!running) {
            scope.cancel()
            return
        }
        running = false
        try {
            if (alertStartedAt > 0) broadcast(AlertEnd(alertStartedAt, clock(), alertMode))
            link?.stop(sayBye = true)
            platform.media.stopNurseryMic()
            if (detecting) { detecting = false; platform.classifier.stop() }
            calls.values.forEach { runCatching { it.peer.close() } }
            calls.clear()
            watchers.clear()
            hearsViewers.clear()
            screenViewers.clear()
            if (_ui.value.light.torch) platform.media.setTorch(false)
            platform.session.stop()
        } finally {
            link?.stop(sayBye = false)
            _ui.value = NurseryUi()
            scope.cancel()
            onStopped?.invoke()
        }
    }

    companion object {
        const val QUIET_STATUS_MS = 15_000L
        /** Minimum age before an aligned ping tick triggers a screen-closed status (avoids duplicates right after a forced send). */
        const val ALIGN_MIN_STATUS_MS = 2_000L
        /** Quiet statuses while a parent's monitor screen is open: its "Monitoring" turns amber within seconds of a gap. */
        const val SCREEN_STATUS_MS = 2_000L
        const val NOISY_STATUS_MS = 500L
        /** Alerts stay held this long after the parent's sound stopped (its echo in the room). */
        const val HOLD_AFTER_MS = 1_500L
        /** A ringing alarm holds alerts this long after the parent last confirmed it (it repeats while ringing). */
        const val ALARM_HOLD_MS = 45_000L
        /** However long parents keep their sound going, a held cry goes out after this long. */
        const val MAX_HOLD_MS = 60_000L
        const val TORCH_MS = 2 * 60_000L
        /** Ten seconds of audio fed to the classifier without a result: cry detection has stalled. */
        const val STALL_SAMPLES = 10L * 16_000
        /** Ten seconds without any sound from the microphone: it isn't working. */
        const val NO_SOUND_MS = 10_000L
        /** Cry ends kept per parent while it can't be reached (a few nights' worth of crying is never this many). */
        const val MAX_UNDELIVERED = 20
        /** What the nursery hears goes to a parent's screen at most this often. */
        const val HEARS_MIN_MS = 1_000L
    }
}
