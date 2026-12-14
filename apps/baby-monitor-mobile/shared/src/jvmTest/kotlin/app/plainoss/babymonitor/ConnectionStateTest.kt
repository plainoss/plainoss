package app.plainoss.babymonitor

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CallState
import app.plainoss.babymonitor.session.ListenMode
import app.plainoss.babymonitor.session.NightLight
import app.plainoss.babymonitor.session.NurseryEngine
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.signal.PeerLink
import app.plainoss.babymonitor.signal.SignalClient
import app.plainoss.babymonitor.testkit.FakePlatform
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.Sounds
import app.plainoss.babymonitor.testkit.pairPhones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The connection's state stays true however the network, the server, the clocks and the threads behave: late
 * upgrades never take over a session, WebRTC's threads never touch the sealed channel, a resumed parent can still
 * alarm, brief network changes recover before the alarm while real losses alarm on time, crying during a gap is
 * reported, and clocks that jump change nothing.
 */
class ConnectionStateTest {

    private fun TestScope.pair(s: Scenario): String =
        pairPhones(backgroundScope, { advanceTimeBy(it); runCurrent() }, s.nursery, s.parent, "Mila").roomId

    private class Proc(val app: AppController, val process: Job)

    private fun TestScope.launchApp(s: Scenario, platform: FakePlatform): Proc {
        val process = Job(backgroundScope.coroutineContext[Job])
        val backend = s.server.backendFor(platform.device::nowMs)
        val app = AppController(CoroutineScope(backgroundScope.coroutineContext + process), platform, s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = backend)
        return Proc(app, process)
    }

    private fun Scenario.kill(p: Proc) {
        server.dropSocketSilently(p.app.store.deviceId)
        p.process.cancel()
    }

    private fun AppController.conn() = state.value.parent!!.ui.value.conn
    private val Scenario.babyId get() = nursery.store.deviceId
    private val Scenario.parentId get() = parent.store.deviceId

    private fun TestScope.feed(s: Scenario, pcm: ShortArray, chunkMs: Int = 100) {
        val chunk = Sounds.RATE * chunkMs / 1000
        var i = 0
        while (i < pcm.size) {
            val end = minOf(pcm.size, i + chunk)
            s.nurseryPlatform.media.feed(pcm.copyOfRange(i, end))
            advanceTimeBy(chunkMs.toLong())
            i = end
        }
        runCurrent()
    }

    private fun TestScope.monitoring(s: Scenario): String {
        val room = pair(s)
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        return room
    }

    // ---------- 1: a late upgrade never replaces the session ----------

    @Test
    fun thePairingScreensLateUpgradeCantTakeOverTheSessionStartedAfterIt() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        // The pairing screen's upgrade is held up on the way; the user leaves the screen and starts listening.
        s.server.holdUpgrades = true
        val pairing = s.nursery.nurseryPairing()
        pairing.start()
        runCurrent()
        advanceTimeBy(1_000)
        pairing.stop()
        s.server.holdUpgrades = false
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        // Now the old upgrade arrives: signed before the session's socket, and outside a session. Refused.
        s.server.deliverUpgrades()
        advanceTimeBy(60_000)
        assertTrue(s.server.refusals.any { it.startsWith("${s.babyId}: superseded") }, s.server.refusals.toString())
        assertTrue(s.server.isListening(s.babyId, room))
        assertTrue(s.nursery.state.value.nursery!!.ui.value.connected)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    @Test
    fun anAttemptGivenUpOnThatArrivesLateCantReplaceTheOneThatFollowed() = runTest {
        val s = Scenario(this)
        val room = monitoring(s)
        // The parent's network changes: its next attempt hangs (held on the way), it gives up and tries again.
        s.server.holdUpgrades = true
        s.server.dropSocket(s.parentId, notifyClient = true)
        advanceTimeBy(21_000)
        s.server.holdUpgrades = false
        advanceTimeBy(5_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        // The abandoned upgrades reach the server only now.
        s.server.deliverUpgrades()
        advanceTimeBy(60_000)
        assertTrue(s.server.refusals.any { it.startsWith("${s.parentId}: superseded") }, s.server.refusals.toString())
        assertTrue(s.server.isListening(s.parentId, room))
        assertEquals(1, s.server.openSockets(s.parentId, room))
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    // ---------- 2: WebRTC's threads ----------

    @Test
    fun peerCallbacksOnWebRtcsThreadsNeverTouchTheSealedChannelFromThere() = runTest {
        val s = Scenario(this)
        s.hub.callbacksOnOwnThread = true
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        advanceTimeBy(3_000)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        parent.setWatching(true)
        advanceTimeBy(3_000)
        assertTrue(parent.ui.value.videoActive)
        assertTrue(s.server.offThreadSends.isEmpty(), "sent from WebRTC's thread: ${s.server.offThreadSends}")
        assertTrue(s.server.relayed.any { it.contains("\"t\":\"ice\"") }, "the candidates still went out")
    }

    // ---------- 3: a resumed parent still alarms ----------

    @Test
    fun aParentSessionResumedAfterTheSystemEndedItStillSoundsTheAlarm() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        val first = launchApp(s, s.parentPlatform)
        first.app.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, first.app.conn())
        assertTrue(first.app.store.session!!.monitored, "remembered that it monitored")
        // The system ends the parent app; the baby phone dies too while it is gone.
        s.kill(first)
        s.kill(babyRun)
        advanceTimeBy(5_000)
        val restarted = launchApp(s, s.parentPlatform).app
        assertEquals(AppController.Resume.RESUMED, restarted.resumeAfterSystemRestart(PhoneMode.PARENT))
        advanceTimeBy(45_000)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm, "armed as before")
    }

    // ---------- 5: a brief network change recovers before the alarm; a real loss alarms on time ----------

    @Test
    fun aNetworkChangeOnTheParentRecoversWithinSecondsWithoutAnAlarm() = runTest {
        val s = Scenario(this)
        val room = monitoring(s)
        // Wi-Fi to mobile data: the old socket goes nowhere and nobody is told; the network callback fires.
        val connects = s.server.connects.size
        s.server.dropSocketSilently(s.parentId)
        s.parentPlatform.device.changeNetwork()
        advanceTimeBy(8_000)
        assertEquals(connects + 1, s.server.connects.size, "a new socket within seconds, not after the heartbeat gives up")
        assertTrue(s.server.isListening(s.parentId, room))
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        advanceTimeBy(60_000)
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    @Test
    fun aSilentPathLossOnTheParentRecoversBeforeTheAlarm() = runTest {
        val s = Scenario(this)
        val room = monitoring(s)
        // Statuses come every 15 s; the path dies right before the next one would have come.
        advanceTimeBy(13_000)
        val connects = s.server.connects.size
        s.server.dropSocketSilently(s.parentId)
        advanceTimeBy(22_000)
        assertEquals(connects + 1, s.server.connects.size, "found within 20 s and reconnected")
        assertTrue(s.server.isListening(s.parentId, room))
        advanceTimeBy(60_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty(), "no false alarm")
    }

    @Test
    fun aBabyPhoneWhoseAppStoppedWorkingAlarmsEvenWhileTheCallStaysUp() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        advanceTimeBy(3_000)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        // The app on the baby phone hangs and its socket goes silent, but its WebRTC call (another thread) stays up.
        s.kill(babyRun)
        advanceTimeBy(46_000)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
    }

    // ---------- 6: a cry during a gap ----------

    @Test
    fun aCryThatStartsAndEndsWhileTheParentIsUnreachableIsReportedOnceItIsBack() = runTest {
        val s = Scenario(this)
        monitoring(s)
        feed(s, Sounds.room(2_000))
        // The parent's connection breaks (the server notices, the parent doesn't yet).
        s.server.dropSocket(s.parentId)
        feed(s, Sounds.cry(4_000))
        feed(s, Sounds.room(12_000))
        val parent = s.parent.state.value.parent!!
        assertNull(parent.ui.value.alert, "nothing got through meanwhile")
        // The parent finds its socket dead and reconnects: it hears of the whole cry.
        advanceTimeBy(15_000)
        val cry = parent.ui.value.events.filterIsInstance<NightEvent.Alert>().single()
        assertTrue(cry.missed)
        assertTrue(cry.endedAt > cry.at)
        assertTrue(s.parentPlatform.notifier.shown.any { it.second == AlarmKind.WARNING && "Mila" in it.first }, s.parentPlatform.notifier.shown.toString())
        assertTrue(AlarmKind.WARNING in s.parentPlatform.sound.chimes)
    }

    /**
     * A cry alerts, the parent's connection breaks, that cry ends and a new one starts: once back, the parent hears of
     * the first one's end without it ending the second (its alarm rings on), and the second isn't announced twice.
     */
    @Test
    fun anEarlierCrysEndAfterAGapDoesntSilenceTheCryGoingOn() = runTest {
        val s = Scenario(this)
        monitoring(s)
        feed(s, Sounds.room(2_000))
        feed(s, Sounds.cry(4_000))
        val parent = s.parent.state.value.parent!!
        val first = assertNotNull(parent.ui.value.alert).startedAt
        s.server.dropSocket(s.parentId)
        feed(s, Sounds.room(12_000)) // the first cry ends meanwhile
        feed(s, Sounds.cry(6_000)) // and a second one starts
        advanceTimeBy(15_000)
        feed(s, Sounds.cry(3_000))
        val alert = assertNotNull(parent.ui.value.alert, "the second cry still alerts")
        assertTrue(alert.startedAt > first)
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm, "its alarm rings")
        assertTrue(parent.ui.value.events.filterIsInstance<NightEvent.Alert>().any { it.at == first }, "the first one is in the log")
    }

    // ---------- 7: clocks ----------

    @Test
    fun theWallClockJumpingForwardChangesNothing() = runTest {
        val s = Scenario(this)
        monitoring(s)
        // The user (or the network) sets the parent's clock an hour ahead.
        s.parentPlatform.device.wallOffsetMs = 60 * 60_000L
        advanceTimeBy(5_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
        // And back: silence still shows on time.
        s.parentPlatform.device.wallOffsetMs = -60 * 60_000L
        advanceTimeBy(60_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    @Test
    fun aPhoneWhoseClockIsOffLearnsTheServersTimeAndConnects() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nurseryPlatform.device.wallOffsetMs = 20 * 60_000L
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(3_000)
        assertTrue(s.server.refusals.any { it == "${s.babyId}: clock skew" }, s.server.refusals.toString())
        assertTrue(s.server.isListening(s.babyId, room))
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    @Test
    fun nurseryIntervalsAndCountdownsIgnoreWallClockJumps() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        val nursery = s.nursery.state.value.nursery!!
        // Parent's monitor screen is closed -> quiet status every 15 s; open -> every 2 s.
        parent.setScreenShown(false)
        parent.setHearsShown(true)
        runCurrent()
        // Jump the nursery wall clock backward an hour: statuses, hears throttle, HeardTracker hold, and torch countdown must still advance normally.
        s.nurseryPlatform.device.wallOffsetMs = -60 * 60_000L
        s.nurseryPlatform.classifier.hears = { 0f }
        s.nurseryPlatform.classifier.alsoHears = { mapOf(0 to 0.8f) } // Speech
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.TALKING, parent.ui.value.hears)
        // Switching back to quiet: HeardTracker holds for 3 s, then clears despite the negative wall offset; HEARS_MIN_MS still allows sending after 1 s.
        s.nurseryPlatform.classifier.alsoHears = { emptyMap() }
        feed(s, Sounds.room(4_000))
        assertEquals(Heard.QUIET, parent.ui.value.hears, "HeardTracker cleared after 3 s despite backward wall-clock jump")

        // Torch countdown: jump wall clock forward 30 min after starting torch; torchLeftS in Status must still reflect ~2 min remaining.
        nursery.setLight(NightLight(torch = true))
        runCurrent()
        s.nurseryPlatform.device.wallOffsetMs = 30 * 60_000L
        advanceTimeBy(23_000) // crosses aligned 15 s QUIET_STATUS_MS tick at t = 30 s
        val lastStatus = s.server.relayed.mapNotNull { s.open(it) as? Status }.last { it.torch }
        assertTrue(lastStatus.torchLeftS in 95..110, "torchLeftS=${lastStatus.torchLeftS} should reflect monotonic ~98 s left")

        // Screen-open status interval (2 s) keeps working after a backward jump too.
        parent.setScreenShown(true)
        runCurrent()
        val beforeScreenStatuses = s.server.relayed.count { s.open(it) is Status }
        s.nurseryPlatform.device.wallOffsetMs = -2 * 60 * 60_000L
        advanceTimeBy(5_000)
        val afterScreenStatuses = s.server.relayed.count { s.open(it) is Status }
        assertTrue(afterScreenStatuses - beforeScreenStatuses >= 2, "screen-open 2 s status kept firing despite backward clock jump")
    }

    @Test
    fun parentDeadlinesAndHowlGuardIgnoreWallClockJumps() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        // 1. Sending timeout: while the nursery hasn't confirmed yet, jump forward 10 min -> ui.sending stays > now for SEND_TIMEOUT_MS, then jump backward 10 min -> clears after 3 s.
        s.server.reachable = false
        s.server.dropSocketSilently(s.babyId)
        parent.setLight(NightLight(level = 0.5f))
        assertTrue(parent.ui.value.sending > s.parentPlatform.device.nowMs())
        s.parentPlatform.device.wallOffsetMs = 10 * 60_000L
        advanceTimeBy(1_000)
        assertTrue(parent.ui.value.sending > s.parentPlatform.device.nowMs(), "Sending... must not expire prematurely on forward clock jump")
        s.parentPlatform.device.wallOffsetMs = -10 * 60_000L
        advanceTimeBy(ParentEngine.SEND_TIMEOUT_MS + 1_000L)
        assertEquals(0L, parent.ui.value.sending, "Sending... must expire after SEND_TIMEOUT_MS despite backward clock jump")
        s.server.reachable = true
        s.parentPlatform.device.wallOffsetMs = 0L
        advanceTimeBy(25_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())

        // 2. Manual mute + howl guard in LIVE mode across forward/backward jumps.
        parent.setMode(ListenMode.LIVE)
        runCurrent()
        val peer = s.parentPlatform.media.created.single()
        parent.setSoundMuted(true)
        runCurrent()
        assertTrue(peer.muted)
        s.parentPlatform.device.wallOffsetMs = 2 * 60 * 60_000L
        advanceTimeBy(5_000)
        assertTrue(peer.muted, "manual mute must survive +2 h wall jump")
        parent.setSoundMuted(false)
        runCurrent()
        assertFalse(peer.muted)

        // Howl guard cuts gain, then recovers after HOLD_MS + RAMP_MS even with wall-clock jumps.
        val howl = ShortArray(Sounds.RATE * 2) { i ->
            val t = i.toDouble() / Sounds.RATE
            val a = Math.pow(10.0, minOf(-6.0, -45 + 12 * t) / 20) * 32767
            (a * kotlin.math.sin(2 * Math.PI * 1375 * t)).toInt().toShort()
        }
        var idx = 0
        val chunk = Sounds.RATE / 50
        while (idx < howl.size) {
            val end = minOf(howl.size, idx + chunk)
            peer.receivedAudio?.invoke(howl.copyOfRange(idx, end), end - idx)
            advanceTimeBy(20)
            idx = end
        }
        runCurrent()
        assertNotNull(parent.ui.value.loweredVolume, "howl guard cut volume")
        // Jump +1 h: hold/ramp must NOT skip immediately to full volume.
        s.parentPlatform.device.wallOffsetMs = 60 * 60_000L
        advanceTimeBy(5_000)
        assertNotNull(parent.ui.value.loweredVolume, "howl guard must hold for 30 s despite +1 h jump")
        // Jump -1 h and advance past HOLD_MS + RAMP_MS (40 s): must still recover on time.
        s.parentPlatform.device.wallOffsetMs = -60 * 60_000L
        advanceTimeBy(40_000)
        assertNull(parent.ui.value.loweredVolume, "howl guard must finish ramp despite -1 h jump")

        // 3. After-alert call linger in ALERTS_ONLY across backward clock jump.
        parent.setMode(ListenMode.ALERTS_ONLY)
        advanceTimeBy(ParentEngine.LINGER_MS + 2_000L)
        assertEquals(CallState.OFF, parent.ui.value.call)
        feed(s, Sounds.room(2_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        feed(s, Sounds.room(12_000))
        assertNull(parent.ui.value.alert)
        s.parentPlatform.device.wallOffsetMs = -60 * 60_000L
        advanceTimeBy(ParentEngine.AFTER_ALERT_MS + ParentEngine.ALERT_LISTEN_MS + ParentEngine.LINGER_MS)
        assertEquals(CallState.OFF, parent.ui.value.call, "post-alert call must close after linger despite backward jump")

        // 4. ALARM_REPEAT_MS during a cry alarm + snooze (5 min) across forward and backward jumps.
        feed(s, Sounds.room(2_000))
        feed(s, Sounds.cry(4_000))
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm)
        val alarmMsgsBefore = s.server.relayed.count { (s.open(it) as? Command)?.let { c -> c.name == Command.ALARM && c.on } == true }
        // Alarm repeat keeps firing every 15 s despite a -1 h jump.
        s.parentPlatform.device.wallOffsetMs = -60 * 60_000L
        advanceTimeBy(ParentEngine.ALARM_REPEAT_MS + 2_000L)
        val alarmMsgsAfter = s.server.relayed.count { (s.open(it) as? Command)?.let { c -> c.name == Command.ALARM && c.on } == true }
        assertTrue(alarmMsgsAfter > alarmMsgsBefore, "ALARM_REPEAT_MS must still fire after backward clock jump")

        parent.snooze(5)
        assertNull(s.parentPlatform.sound.alarm)
        // Jump forward +1 h: snooze must still hold for the remaining 5 min, even on a lost link!
        s.server.reachable = false
        s.server.dropSocket(s.babyId, notifyClient = true)
        s.parentPlatform.device.wallOffsetMs = 60 * 60_000L
        advanceTimeBy(45_000)
        assertNull(s.parentPlatform.sound.alarm, "snooze must not expire early on +1 h wall jump")
        assertTrue(parent.ui.value.snoozedUntil > s.parentPlatform.device.nowMs())
    }

    // ---------- 8 ----------

    @Test
    fun aStatusAfterAGoodbyeMeansTheBabyPhoneListens() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        // The baby phone's app restarts: its new socket replaces the old one (nothing to announce), its old session's
        // goodbye arrives, and then the new session's status.
        s.kill(babyRun)
        val nursery = s.nursery.store.pairings.nursery!!
        val key = nursery.parentKeys.getValue(s.parentId).key.fromB64u()!!
        val client = SignalClient(backgroundScope, s.server, { s.server.backend.wsUrl(room, s.nurseryPlatform.keys.getOrCreate(), s.babyId, true) }, s.clock)
        val link = PeerLink(backgroundScope, client, Role.BABY) { if (it == s.parentId) key else null }
        link.start()
        advanceTimeBy(1_000)
        assertTrue(link.isReady(s.parentId))
        link.send(s.parentId, Bye())
        advanceTimeBy(1_000)
        assertIs<ParentConn.Stopped>(s.parent.conn())
        link.send(s.parentId, Status(level = 0.1f))
        advanceTimeBy(1_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    // ---------- hypothesis b: a microphone that goes quiet ----------

    @Test
    fun aMicrophoneThatStopsDeliveringIsReportedAndClearsWhenItIsBack() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        s.nurseryPlatform.media.micDelivers = false
        advanceTimeBy(12_000)
        assertEquals(NurseryProblem.MICROPHONE, s.nursery.state.value.nursery!!.ui.value.problem)
        assertEquals(NurseryProblem.MICROPHONE, parent.ui.value.nurseryProblem)
        assertNotNull(s.parentPlatform.notifier.shown.firstOrNull { it.second == AlarmKind.WARNING })
        s.nurseryPlatform.media.micDelivers = true
        advanceTimeBy(3_000)
        assertNull(s.nursery.state.value.nursery!!.ui.value.problem)
        assertNull(parent.ui.value.nurseryProblem)
    }

    @Test
    fun noisyStatusesWaitForAnOpenMonitorScreen() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        parent.setScreenShown(false)
        runCurrent()
        val beforeClosed = s.server.relayed.count { s.open(it) is Status }
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        val afterClosed = s.server.relayed.count { s.open(it) is Status }
        assertTrue(afterClosed - beforeClosed <= 3, "locked screen shouldn't stream 500 ms statuses: sent ${afterClosed - beforeClosed}")

        parent.setScreenShown(true)
        runCurrent()
        val beforeOpen = s.server.relayed.count { s.open(it) is Status }
        feed(s, Sounds.cry(3_000))
        val afterOpen = s.server.relayed.count { s.open(it) is Status }
        assertTrue(afterOpen - beforeOpen >= 5, "open screen streams 500 ms statuses while noisy: sent ${afterOpen - beforeOpen}")
    }

    @Test
    fun quietStatusesAlignWithHeartbeats() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        parent.setScreenShown(false)
        runCurrent()
        val before = s.server.relayed.count { s.open(it) is Status }
        advanceTimeBy(60_000)
        val after = s.server.relayed.count { s.open(it) is Status }
        assertEquals(4, after - before, "60 s of quiet monitoring sends 4 aligned 15 s statuses")
        assertEquals(0, s.server.checkCount, "healthy quiet monitoring sends no check frames")
    }

    @Test
    fun onDemandCheckThrottlesAfterTimeoutAndSweepsSilentNursery() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        val parent = s.parent.state.value.parent!!
        parent.setScreenShown(false)
        runCurrent()
        s.kill(babyRun)
        advanceTimeBy(18_000)
        assertEquals(0, s.server.checkCount, "no check before CHECK_AFTER_MS")
        advanceTimeBy(3_000)
        assertEquals(1, s.server.checkCount, "first check once status is overdue")
        advanceTimeBy(6_000)
        assertEquals(1, s.server.checkCount, "throttled by CHECK_EVERY_MS")
        advanceTimeBy(5_000)
        assertEquals(2, s.server.checkCount, "second check after CHECK_EVERY_MS")
        advanceTimeBy(16_000)
        assertFalse(s.server.isOnline(s.babyId, room), "check swept the silent baby socket after LIVENESS_MS")
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
    }

    @Test
    fun reconnectingAfterLongOfflineDoesNotEmitSpuriousCheck() = runTest {
        val s = Scenario(this)
        monitoring(s)
        val parent = s.parent.state.value.parent!!
        parent.setScreenShown(false)
        runCurrent()
        // Parent loses internet for 25 s (> CHECK_AFTER_MS) while nursery keeps running; reconnects cleanly.
        s.server.reachable = false
        s.server.dropSocket(s.parentId, notifyClient = true)
        advanceTimeBy(25_000)
        s.server.reachable = true
        s.parentPlatform.device.changeNetwork()
        advanceTimeBy(3_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertEquals(0, s.server.checkCount, "reconnect handshake must not emit a spurious check")
    }
}
