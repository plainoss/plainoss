package app.plainoss.babymonitor

import app.plainoss.babymonitor.net.ApiException
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.protocol.DevicesResponse
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.BabyPhoneStatus
import app.plainoss.babymonitor.session.CallState
import app.plainoss.babymonitor.session.ListenMode
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.NurseryStop
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.UNREACHABLE_FOR_MS
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.RunningSession
import app.plainoss.babymonitor.testkit.FakePlatform
import app.plainoss.babymonitor.testkit.FakeServer
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.pairPhones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What "listening" and "monitoring" mean, however starts, stops, looks, launches and reconnects interleave: a launch
 * never connects by itself, only a running session counts as listening, a dead phone stops counting once liveness
 * expires (45 s), and two sockets of one phone never fight. Phones and server (with the Worker's presence rules) in memory.
 */
class SessionRacesTest {

    private fun TestScope.pair(s: Scenario, baby: AppController = s.nursery, parent: AppController = s.parent): String =
        pairPhones(backgroundScope, { advanceTimeBy(it); runCurrent() }, baby, parent, "Mila").roomId

    /** The same phone after its process was ended and started again: same storage, new controller. */
    private fun TestScope.relaunch(s: Scenario, platform: FakePlatform, backend: SignalBackend = s.server.backend) =
        AppController(backgroundScope, platform, s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = backend)

    private fun AppController.conn() = state.value.parent!!.ui.value.conn

    /** One run of the app on a phone: its controller, and the process it lives in. */
    private class Proc(val app: AppController, val process: Job)

    /** Starts the app on [platform] (the phone's storage and pairings stay across runs) in a process of its own. */
    private fun TestScope.launchApp(s: Scenario, platform: FakePlatform, backend: SignalBackend = s.server.backend): Proc {
        val process = Job(backgroundScope.coroutineContext[Job])
        val app = AppController(CoroutineScope(backgroundScope.coroutineContext + process), platform, s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = backend)
        return Proc(app, process)
    }

    /** The phone's network vanishes and its process dies: nothing more of it reaches anyone, and nothing of it runs. */
    private fun Scenario.kill(p: Proc) {
        server.dropSocketSilently(p.app.store.deviceId)
        p.process.cancel()
    }
    private val Scenario.babyId get() = nursery.store.deviceId
    private val Scenario.parentId get() = parent.store.deviceId

    // ---------- launch ----------

    @Test
    fun aLaunchNeverConnectsAndStartsAtTheChoiceEvenAfterASessionDied() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        val parentRun = launchApp(s, s.parentPlatform)
        babyRun.app.startNursery()
        parentRun.app.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, parentRun.app.conn())
        // Both processes die mid-session (no Stop): the server finds their sockets silent.
        val diedAt = s.clock()
        s.kill(babyRun)
        s.kill(parentRun)
        advanceTimeBy(5 * 60_000L)
        val connects = s.server.connects.size
        val parent = relaunch(s, s.parentPlatform)
        val baby = relaunch(s, s.nurseryPlatform)
        advanceTimeBy(60_000)
        // Nothing connected, nothing runs, both at the mode screen...
        assertEquals(connects, s.server.connects.size, "a launch connects nothing")
        for (app in listOf(parent, baby)) {
            assertNull(app.state.value.mode)
            assertNull(app.state.value.parent)
            assertNull(app.state.value.nursery)
        }
        // ...which says that the session ended without a Stop, and when it was last alive.
        val note = assertNotNull(parent.state.value.interrupted)
        assertEquals(PhoneMode.PARENT, note.mode)
        assertEquals(room, note.roomId)
        assertTrue(note.aliveAt in diedAt - AppController.ALIVE_EVERY_MS..diedAt)
        assertEquals(PhoneMode.BABY, baby.state.value.interrupted?.mode)
        // The note goes once read; a session started again replaces it.
        parent.dismissInterrupted()
        assertNull(parent.state.value.interrupted)
        assertNull(relaunch(s, s.parentPlatform).state.value.interrupted)
        baby.startNursery()
        runCurrent()
        assertNull(baby.state.value.interrupted)
        assertTrue(s.server.isListening(s.babyId, room))
    }

    @Test
    fun aStoppedSessionLeavesNoNote() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        s.parent.stopSession()
        s.nursery.stopSession()
        runCurrent()
        assertNull(relaunch(s, s.parentPlatform).state.value.interrupted)
        assertNull(relaunch(s, s.nurseryPlatform).state.value.interrupted)
    }

    @Test
    fun onlyTheSystemRestartingAJustEndedSessionsServiceResumesIt() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        val first = launchApp(s, s.parentPlatform)
        first.app.startParent(room)
        advanceTimeBy(2_000)
        s.kill(first)
        // The system ended the process: its restart of the parent service moments later continues the same session.
        advanceTimeBy(5_000)
        val run = launchApp(s, s.parentPlatform)
        val restarted = run.app
        assertEquals(AppController.Resume.NOTHING, restarted.resumeAfterSystemRestart(PhoneMode.BABY), "not the session that ran")
        assertEquals(AppController.Resume.RESUMED, restarted.resumeAfterSystemRestart(PhoneMode.PARENT))
        assertEquals(room, restarted.state.value.parent?.roomId)
        assertNull(restarted.state.value.interrupted)
        // A restart long after (or with nothing running before) resumes nothing.
        s.kill(run)
        advanceTimeBy(AppController.RESUME_WINDOW_MS + AppController.ALIVE_EVERY_MS)
        val late = relaunch(s, s.parentPlatform)
        // A session ran and can't go on: it stopped by itself, which the service says loudly.
        assertEquals(AppController.Resume.STOPPED, late.resumeAfterSystemRestart(PhoneMode.PARENT))
        assertNull(late.state.value.parent)
        assertNotNull(late.state.value.interrupted, "said on the mode screen instead")
        late.dismissInterrupted()
        assertEquals(AppController.Resume.NOTHING, relaunch(s, s.parentPlatform).resumeAfterSystemRestart(PhoneMode.PARENT))
    }

    // ---------- listening means a running session ----------

    @Test
    fun aBabyPhoneOnItsPairingScreenIsNotListeningAndNeverLooksMonitored() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        // The baby phone shows its pairing screen (to add another parent phone): connected, not listening.
        val pairing = s.nursery.nurseryPairing()
        pairing.start()
        runCurrent()
        assertTrue(s.server.isOnline(s.babyId, room))
        assertFalse(s.server.isListening(s.babyId, room))
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room], "not Listening")
        s.parent.watchBabyPhones(false)
        s.parent.startParent(room)
        advanceTimeBy(5_000)
        // Back on the start screen, which says it isn't listening.
        assertNull(s.parent.state.value.parent)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room])
        assertTrue(s.parentPlatform.sound.chimes.isEmpty())
        // It starts listening: its session's socket replaces the pairing one; Start now monitors it.
        s.nursery.startNursery()
        advanceTimeBy(1_500)
        assertEquals(1, s.server.openSockets(s.babyId, room), "one socket per phone and room")
        assertTrue(s.server.isListening(s.babyId, room))
        s.parent.startParent(room)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    /**
     * Start is only offered while the baby phone listens, but it can stop in the second before the server's answer:
     * this phone is then back on the start screen, which says it isn't listening (no alarm, nothing was monitored).
     */
    @Test
    fun aBabyPhoneThatStopsRightAfterStartSendsThisPhoneBackToTheStartScreen() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[room])
        s.parent.watchBabyPhones(false)
        // Start is tapped, and at the same moment the baby phone is stopped there.
        s.parent.startParent(room)
        s.nursery.stopSession()
        val stoppedAt = s.clock()
        advanceTimeBy(1_500)
        assertNull(s.parent.state.value.parent)
        assertEquals(room, s.parent.state.value.homePick)
        val off = assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room])
        assertTrue(off.since == null || off.since!! >= stoppedAt - 1_000, "since it stopped: ${off.since}")
        // A look at the baby phones that left before can't bring back "Listening".
        s.parent.watchBabyPhones(true)
        advanceTimeBy(60_000)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room])
        s.parent.watchBabyPhones(false)
        assertTrue(s.parentPlatform.sound.alarms.isEmpty(), "nothing was monitored: no alarm")
        assertTrue(s.parentPlatform.sound.chimes.isEmpty())
    }

    /** Switching to a baby phone not known to listen shows it on the start screen; the pick lasts until a start. */
    @Test
    fun switchingToABabyPhoneNotKnownToListenShowsTheStartScreen() = runTest {
        val s = Scenario(this)
        val home = pair(s)
        val away = pair(s, baby = relaunch(s, FakePlatform(s.clock, s.hub, "Tablet")))
        s.nursery.startNursery()
        s.parent.startParent(home)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        // Nothing asked about the other one yet.
        assertNull(s.parent.state.value.babyPhones[away])
        s.parent.switchBabyPhone(away)
        runCurrent()
        assertNull(s.parent.state.value.parent)
        assertNull(s.parent.state.value.parentStopped, "switching is not a Stop")
        assertEquals(away, s.parent.state.value.homePick)
        // Starting the first again clears the pick: next time the start screen picks itself.
        s.parent.startParent(home)
        runCurrent()
        assertNull(s.parent.state.value.homePick)
    }

    @Test
    fun theServersWordAloneNeverTurnsMonitoringGreen() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        runCurrent()
        // The baby phone's socket is there (the server says it listens), but nothing of the baby phone gets through.
        s.kill(babyRun)
        s.parent.startParent(room)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Checking, s.parent.conn())
        assertTrue(s.parentPlatform.sound.chimes.isEmpty())
        assertFalse(s.parent.state.value.parent!!.ui.value.everConnected)
        // The parent's `check` sweeps the silent baby socket once LIVENESS_MS expires: it was listening and went away
        // without being stopped, so it can't be reached (not "isn't listening": nobody needs to start it). Nothing
        // was monitored, so no alarm; but this is long after Start, when the parent may have put the phone away:
        // the session that ends says so, with a warning, rather than vanishing.
        val goneBy = s.clock()
        advanceTimeBy(2 * FakeServer.LIVENESS_MS)
        assertNull(s.parent.state.value.parent, "back on the start screen")
        val unreachable = assertIs<BabyPhoneStatus.Unreachable>(s.parent.state.value.babyPhones[room])
        assertTrue(unreachable.since in goneBy..s.clock())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
        assertEquals(listOf(AlarmKind.WARNING), s.parentPlatform.sound.chimes)
        assertEquals(listOf("Not monitoring" to AlarmKind.WARNING), s.parentPlatform.notifier.shown)
    }

    @Test
    fun thePairingScreensSocketClosesInTheBackgroundAndWithTheScreen() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        assertTrue(s.server.isOnline(s.babyId, room))
        s.nursery.setInBackground(true)
        runCurrent()
        assertFalse(s.server.isOnline(s.babyId, room), "closed at once in the background")
        s.nursery.setInBackground(false)
        runCurrent()
        assertTrue(s.server.isOnline(s.babyId, room), "a fresh socket in the foreground")
        flow.stop()
        runCurrent()
        assertFalse(s.server.isOnline(s.babyId, room))
        // A pairing screen can't open next to the phone's own session: they would replace each other.
        s.nursery.startNursery()
        runCurrent()
        s.nursery.nurseryPairing().start()
        runCurrent()
        assertEquals(1, s.server.openSockets(s.babyId, room))
        assertTrue(s.server.isListening(s.babyId, room))
        assertTrue(s.nursery.state.value.nursery!!.ui.value.connected)
    }

    @Test
    fun aPairingThatFailsLeavesNoSocketBehind() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val failing = object : SignalBackend by s.server.backend {
            var fail = false
            override suspend fun openInvite(roomId: String, key: DeviceKey, deviceId: String, name: String, claimToken: String): Long {
                if (fail) throw ApiException(503, "unavailable", "")
                return s.server.backend.openInvite(roomId, key, deviceId, name, claimToken)
            }
        }
        val baby = relaunch(s, s.nurseryPlatform, failing)
        val flow = baby.nurseryPairing()
        flow.start()
        runCurrent()
        assertTrue(s.server.isOnline(s.babyId, room))
        // Renewing the invite fails: the screen says so, and nothing waits in the room any more.
        failing.fail = true
        advanceTimeBy(15 * 60_000L)
        assertIs<NurseryPairingState.Failed>(flow.state.value)
        assertFalse(s.server.isOnline(s.babyId, room))
    }

    // ---------- dead phones ----------

    @Test
    fun aBabyPhoneThatDiesStopsCountingOnceLivenessExpiresEvenIfNothingElseHappens() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        // Paired earlier in the evening: a session that ends now isn't the moment it joined its room.
        advanceTimeBy(10 * 60_000L)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        runCurrent()
        // The baby phone loses its network; TCP would take many minutes to notice.
        val diedAt = s.clock()
        s.kill(babyRun)
        advanceTimeBy(FakeServer.LIVENESS_MS + 1_000)
        assertFalse(s.server.isOnline(s.babyId, room))
        s.parent.watchBabyPhones(true)
        runCurrent()
        // It went away without being stopped: "can't reach", since it was last heard of.
        val gone = assertIs<BabyPhoneStatus.Unreachable>(s.parent.state.value.babyPhones[room])
        assertTrue(gone.since <= diedAt + 10_000, "since it was last heard of")
        s.parent.watchBabyPhones(false)
        // Starting now: the same, at once, from the server's welcome, back on the start screen.
        s.parent.startParent(room)
        advanceTimeBy(1_000)
        assertNull(s.parent.state.value.parent)
        assertEquals(BabyPhoneStatus.Unreachable(gone.since), s.parent.state.value.babyPhones[room])
        // Much later it is just not listening: it may have been closed on purpose since.
        advanceTimeBy(UNREACHABLE_FOR_MS)
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertEquals(BabyPhoneStatus.NotListening(gone.since), s.parent.state.value.babyPhones[room])
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun aMonitoredBabyPhoneThatDiesSilentlyStillAlarmsOnTime() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        val babyRun = launchApp(s, s.nurseryPlatform)
        babyRun.app.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        s.kill(babyRun)
        // Quiet statuses every 15 s, a drop after 40 s of silence, the alarm 30 s after the last status: the server
        // noticing (and saying so) in between doesn't delay it.
        advanceTimeBy(45_000)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
        // The alarm's vibration is the sound platform's, repeating with it: no one-off buzz from the engine.
        assertTrue(s.parentPlatform.device.vibrations.isEmpty())
        // Parent's on-demand "check" frame sweeps the dead baby socket once LIVENESS_MS (45 s) passes, with no periodic server alarm.
        advanceTimeBy(10_000)
        assertTrue(s.server.presenceLog.any { it == "${s.parentId}: ${s.babyId} false false" }, s.server.presenceLog.toString())
    }

    // ---------- one socket per phone and room ----------

    @Test
    fun stopAndStartInOneTickLeaveTheNewSessionRunning() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        runCurrent()
        s.nursery.stopSession()
        s.nursery.startNursery()
        runCurrent()
        val nursery = assertNotNull(s.nursery.state.value.nursery)
        assertEquals("nursery", s.nurseryPlatform.session.running, "the old stop didn't end the new foreground service")
        assertNotNull(s.nursery.store.session)
        assertTrue(s.server.isListening(s.babyId, room))
        assertTrue(nursery.ui.value.connected)
        // The same for a parent phone, with its old socket's close arriving only after the new one connected.
        s.server.deferClientCloses = true
        s.parent.startParent(room)
        advanceTimeBy(1_500)
        s.parent.stopSession()
        s.parent.startParent(room)
        advanceTimeBy(1_500)
        s.server.deliverClientCloses()
        advanceTimeBy(1_500)
        assertEquals("parent", s.parentPlatform.session.running)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.server.isListening(s.parentId, room))
        assertEquals(1, s.server.openSockets(s.parentId, room))
        // The baby phone still counts it as listening: the old session's goodbye didn't win over the new session.
        assertEquals(listOf("Anna's iPhone"), nursery.ui.value.listeners.map { it.name })
        advanceTimeBy(60_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    @Test
    fun aReplacedSocketsLateCloseSaysNothingToTheOthers() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.server.deferClientCloses = true
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(1_500)
        // The baby phone's network changes: it reconnects before the server heard of the old socket's end.
        s.server.dropSocket(s.babyId, notifyClient = true)
        advanceTimeBy(2_000)
        s.server.deliverClientCloses()
        runCurrent()
        assertTrue(s.server.isListening(s.babyId, room))
        s.parent.watchBabyPhones(true)
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        // The baby phone stops on purpose; its new session starts before its old socket's close reached the server.
        s.nursery.stopSession()
        s.nursery.startNursery()
        runCurrent()
        s.server.deliverClientCloses()
        advanceTimeBy(3_000)
        assertTrue(s.server.isListening(s.babyId, room))
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        s.parent.watchBabyPhones(false)
    }

    // ---------- looks that answer late ----------

    @Test
    fun aLookThatLeftBeforeStopItTooCantUndoIt() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        s.parent.stopSession()
        runCurrent()
        assertNotNull(s.parent.state.value.parentStopped)
        // A look leaves now (the baby phone still listens) and answers 3 s later.
        s.server.devicesDelayMs = 3_000
        s.parent.watchBabyPhones(true)
        runCurrent()
        s.parent.stopNurseryToo()
        advanceTimeBy(1_000)
        assertEquals(NurseryStop.STOPPED, s.parent.state.value.parentStopped?.nursery)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room])
        advanceTimeBy(3_000)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room], "the late look said Listening")
        // The next look sees it as it is.
        advanceTimeBy(AppController.BABY_PHONES_REFRESH_MS + 3_000)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[room])
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun aLateUnpairedAnswerCantDropABabyPhoneWhoseSessionStartedMeanwhile() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        runCurrent()
        val unpairedLate = object : SignalBackend by s.server.backend {
            var lie = true
            override suspend fun devices(roomId: String, key: DeviceKey, deviceId: String): DevicesResponse {
                if (!lie) return s.server.backend.devices(roomId, key, deviceId)
                delay(2_000)
                throw ApiException(401, "unpaired", "")
            }
        }
        val parent = relaunch(s, s.parentPlatform, unpairedLate)
        parent.watchBabyPhones(true)
        runCurrent()
        parent.startParent(room)
        advanceTimeBy(5_000)
        assertEquals(listOf(room), parent.store.pairings.parents.map { it.roomId })
        assertEquals(room, parent.state.value.parent?.roomId)
        parent.watchBabyPhones(false)
    }

    @Test
    fun noOfferToStopABabyPhoneThatDoesntTalkToThisOne() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.nurseryPairing().start()
        runCurrent()
        s.parent.startParent(room)
        advanceTimeBy(2_000)
        s.parent.stopSession()
        runCurrent()
        assertNull(s.parent.state.value.parentStopped)
    }

    @Test
    fun theRemembersSessionIsKeptAliveWhileItRuns() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        s.parent.startParent(room)
        runCurrent()
        val first = assertNotNull(s.parent.store.session)
        assertEquals(RunningSession(PhoneMode.PARENT, room, first.startedAt, first.startedAt, monitored = true), first)
        advanceTimeBy(3 * AppController.ALIVE_EVERY_MS + 1)
        assertNotEquals(first.aliveAt, s.parent.store.session!!.aliveAt)
        s.parent.stopSession()
        runCurrent()
        assertNull(s.parent.store.session)
    }

    @Test
    fun systemRestartKeepsActiveLiveModeWhileFreshStartDefaultsToAlertsOnly() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        val first = launchApp(s, s.parentPlatform)
        first.app.startParent(room)
        advanceTimeBy(2_000)
        val firstEngine = first.app.state.value.parent!!
        assertEquals(ListenMode.ALERTS_ONLY, firstEngine.ui.value.mode)
        firstEngine.setMode(ListenMode.LIVE)
        advanceTimeBy(2_000)
        assertEquals(ListenMode.LIVE.name, first.app.store.session?.listenMode)

        // OS kills and restarts the service moments later: the active LIVE mode is preserved and opens the call.
        s.kill(first)
        advanceTimeBy(5_000)
        val restarted = launchApp(s, s.parentPlatform).app
        assertEquals(AppController.Resume.RESUMED, restarted.resumeAfterSystemRestart(PhoneMode.PARENT))
        val resumedEngine = restarted.state.value.parent!!
        assertEquals(ListenMode.LIVE, resumedEngine.ui.value.mode)
        advanceTimeBy(2_000)
        assertEquals(CallState.LIVE, resumedEngine.ui.value.call)
        assertTrue(resumedEngine.ui.value.hearing)

        // Stopping and starting a new session manually defaults back to ALERTS_ONLY.
        restarted.stopSession()
        runCurrent()
        restarted.startParent(room)
        advanceTimeBy(2_000)
        assertEquals(ListenMode.ALERTS_ONLY, restarted.state.value.parent!!.ui.value.mode)
    }

    @Test
    fun legacySessionJsonWithoutListenModeResumesInAlertsOnly() = runTest {
        val s = Scenario(this)
        val room = pair(s)
        s.nursery.startNursery()
        advanceTimeBy(1_000)
        val now = s.clock()
        s.parentPlatform.storage.put(
            "session_v1",
            """{"mode":"PARENT","roomId":"$room","startedAt":$now,"aliveAt":$now,"monitored":true}""",
        )
        val restarted = launchApp(s, s.parentPlatform).app
        assertEquals(AppController.Resume.RESUMED, restarted.resumeAfterSystemRestart(PhoneMode.PARENT))
        assertEquals(ListenMode.ALERTS_ONLY, restarted.state.value.parent!!.ui.value.mode)
    }
}
