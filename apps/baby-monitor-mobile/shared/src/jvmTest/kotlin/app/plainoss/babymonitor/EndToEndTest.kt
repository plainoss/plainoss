package app.plainoss.babymonitor

import app.plainoss.babymonitor.night.LinkStatus
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.PeerRole
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.BabyPhoneStatus
import app.plainoss.babymonitor.session.CallState
import app.plainoss.babymonitor.session.NurseryStop
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.NurseryEngine
import app.plainoss.babymonitor.session.REMOTE_STOP_TIMEOUT_MS
import app.plainoss.babymonitor.session.ListenMode
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.PairingError
import app.plainoss.babymonitor.session.PairingFailure
import app.plainoss.babymonitor.session.NightLight
import app.plainoss.babymonitor.platform.CameraInfo
import app.plainoss.babymonitor.testkit.FakePlatform
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.Sounds
import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.Presence
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.PendingDevice
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.session.CodeState
import app.plainoss.babymonitor.session.OpenInvite
import app.plainoss.babymonitor.session.ParentPairingFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Both phones and the signalling server, in memory, through the real pairing flows and session engines. */
class EndToEndTest {

    private fun pairByQr(s: Scenario, name: String = "Mila") = s.pair(name)

    private suspend fun TestScope.startBoth(s: Scenario) {
        pairByQr(s)
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_500)
    }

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

    @Test
    fun pairsByQrAndStoresKeysOnBothPhones() = runTest {
        val s = Scenario(this)
        pairByQr(s)
        val nursery = s.nursery.store.pairings.nursery!!
        val parent = s.parent.store.pairings.parents.single()
        assertEquals(nursery.roomId, parent.roomId)
        assertEquals(nursery.myDeviceId, parent.babyDeviceId)
        assertEquals("Mila", parent.babyName)
        assertEquals("Old Pixel", parent.babyPhoneName)
        assertTrue(parent.pairKey.isNotEmpty())
        assertEquals(PairingVia.QR, parent.via)
        assertEquals(parent.pairKey, nursery.parentKeys.getValue(parent.myDeviceId).key)
        assertEquals(PairingVia.QR, nursery.parentKeys.getValue(parent.myDeviceId).via)
        assertTrue(s.parent.store.pairings.nursery == null, "a parent phone has no room of its own until it is a baby phone")
        // The QR code's secret never reached the server.
        assertTrue(s.server.secretsSeen.isEmpty())
    }

    @Test
    fun aCodeIsMadeOnlyWhenAskedForWithASecretOfItsOwn() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        assertEquals(CodeState.Hidden, ready.code)
        assertTrue(s.server.secretsSeen.isEmpty(), "showing the QR code tells the server nothing")
        flow.showCode()
        runCurrent()
        val shown = assertIs<CodeState.Shown>(assertIs<NurseryPairingState.Ready>(flow.state.value).code)
        assertEquals("482913", shown.code)
        assertTrue(s.server.secretsSeen.single() != ready.invite.secret.b64u(), "the code has its own secret")
        // Both stay open while the screen shows them, renewed before they expire: the same QR code and code.
        advanceTimeBy(30 * 60_000L)
        val later = assertIs<NurseryPairingState.Ready>(flow.state.value)
        assertEquals(ready.invite, later.invite)
        assertEquals(shown, later.code)
        flow.stop()
    }

    @Test
    fun pairsByCodeAndRejectsWrongCodes() = runTest {
        val s = Scenario(this)
        val wrong = assertFailsWith<PairingFailure> { s.parent.parentPairing().joinWithCode("000000", "") }
        assertEquals(PairingError.CODE_WRONG, wrong.error)
        val pairing = s.pair("Theo", byCode = true)
        assertEquals(PairingVia.CODE, pairing.via)
        assertEquals(PairingVia.CODE, s.nursery.store.pairings.nursery!!.parentKeys.getValue(pairing.myDeviceId).via)
        // The code works only once.
        val again = assertFailsWith<PairingFailure> { s.parent.parentPairing().joinWithCode("482913", "") }
        assertEquals(PairingError.CODE_WRONG, again.error)
    }

    @Test
    fun aParentWaitsForApprovalAndGetsInOnlyWhenAllowed() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        var waiting = false
        val join = backgroundScope.async { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") { waiting = true } }
        runCurrent()
        assertTrue(waiting, "the parent phone says it waits for the baby phone")
        val request = s.nursery.parentRequests.requests.value.single()
        assertEquals("Anna's iPhone", request.name)
        assertEquals(PairingVia.QR, request.via)
        // Waiting is not admitted: it can't connect and isn't stored, however long it waits.
        advanceTimeBy(60_000)
        assertFalse(join.isCompleted)
        assertTrue(s.parent.store.pairings.parents.isEmpty())
        assertIs<NurseryPairingState.Ready>(flow.state.value)
        s.nursery.approveParent(request.id)
        runCurrent()
        assertTrue(s.nursery.parentRequests.requests.value.isEmpty())
        advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS)
        runCurrent()
        assertTrue(join.isCompleted)
        assertIs<NurseryPairingState.Paired>(flow.state.value)
        assertEquals(s.room, join.getCompleted().roomId)
        flow.stop()
    }

    @Test
    fun aParentThatLostItsPairingAsksAgainAndBothPhonesMoveOnWithTheNewKey() = runTest {
        val s = Scenario(this)
        val first = s.pair()
        // The parent phone forgets the pairing (a dev build, data restored); the room still has it.
        s.parent.store.forgetPairings()
        advanceTimeBy(60_000)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        val join = backgroundScope.async { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") }
        runCurrent()
        // It asks like a new phone, so the baby phone learns the key of the code it scanned.
        val request = s.nursery.parentRequests.requests.value.single()
        assertEquals(first.myDeviceId, request.id)
        s.nursery.approveParent(request.id)
        runCurrent()
        advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS)
        runCurrent()
        val again = join.getCompleted()
        // The baby phone's screen moves on by itself.
        assertIs<NurseryPairingState.Paired>(flow.state.value)
        assertNotEquals(first.pairKey, again.pairKey)
        assertEquals(again.pairKey, s.nursery.store.pairings.nursery!!.parentKeys.getValue(again.myDeviceId).key)
        flow.stop()
    }

    @Test
    fun aReturningParentApprovedAfterTheBabyPhoneReopenedItsScreenStillMovesItOn() = runTest {
        val s = Scenario(this)
        s.pair()
        s.parent.store.forgetPairings()
        val first = s.nursery.nurseryPairing()
        first.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(first.state.value)
        val join = backgroundScope.async { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") }
        runCurrent()
        // The baby phone leaves the screen and opens it again: the returning parent waits outside the room now.
        first.stop()
        val again = s.nursery.nurseryPairing()
        again.start()
        runCurrent()
        s.nursery.approveParent(s.nursery.parentRequests.requests.value.single().id)
        runCurrent()
        advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS)
        runCurrent()
        assertTrue(join.isCompleted)
        assertIs<NurseryPairingState.Paired>(again.state.value)
        again.stop()
    }

    @Test
    fun aDeniedParentIsToldAndKeepsNothing() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        val join = backgroundScope.async { runCatching { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") } }
        runCurrent()
        s.nursery.denyParent(s.nursery.parentRequests.requests.value.single().id)
        runCurrent()
        assertTrue(s.nursery.parentRequests.requests.value.isEmpty())
        advanceTimeBy(3 * ParentPairingFlow.APPROVAL_POLL_MS)
        val failure = assertIs<PairingFailure>(join.getCompleted().exceptionOrNull())
        assertEquals(PairingError.NOT_APPROVED, failure.error)
        assertTrue(s.parent.store.pairings.parents.isEmpty())
        assertTrue(s.nursery.store.pairings.nursery!!.parentKeys.isEmpty())
        assertIs<NurseryPairingState.Ready>(flow.state.value)
        flow.stop()
    }

    @Test
    fun aParentNobodyAllowsGivesUpWhenItsTimeRunsOut() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        val join = backgroundScope.async { runCatching { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") } }
        runCurrent()
        s.server.expireWaiting()
        runCurrent()
        assertTrue(s.nursery.parentRequests.requests.value.isEmpty(), "the prompt goes with it")
        advanceTimeBy(3 * ParentPairingFlow.APPROVAL_POLL_MS)
        assertEquals(PairingError.NOT_APPROVED, (join.getCompleted().exceptionOrNull() as PairingFailure).error)
        flow.stop()
    }

    @Test
    fun aWaitingPhoneWithoutThePairingSecretIsTurnedDownWithoutAsking() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        // The server (or someone who guessed nothing but a room id) puts a phone on the list.
        s.server.injectPending(s.nursery.store.pairings.nursery!!.roomId, PendingDevice("intruder", "Intruder", "pub", Crypto.randomBytes(32).b64u()))
        runCurrent()
        assertTrue(s.nursery.parentRequests.requests.value.isEmpty())
        assertTrue(s.server.pendingIn(s.nursery.store.pairings.nursery!!.roomId).isEmpty(), "denied on the server too")
        flow.stop()
    }

    @Test
    fun leavingTheWaitingScreenWithdraws() = runTest {
        val s = Scenario(this)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        val join = backgroundScope.launch { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") }
        runCurrent()
        assertEquals(1, s.server.pendingIn(s.nursery.store.pairings.nursery!!.roomId).size)
        join.cancel()
        runCurrent()
        assertTrue(s.server.pendingIn(s.nursery.store.pairings.nursery!!.roomId).isEmpty())
        assertTrue(s.nursery.parentRequests.requests.value.isEmpty())
        flow.stop()
    }

    @Test
    fun twoParentsJoiningTogetherAreBothAdmitted() = runTest {
        val s = Scenario(this)
        val second = AppController(backgroundScope, FakePlatform(s.clock, s.hub, "Ben's phone"), s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = s.server.backend)
        val flow = s.nursery.nurseryPairing()
        flow.start()
        runCurrent()
        flow.showCode()
        runCurrent()
        val ready = assertIs<NurseryPairingState.Ready>(flow.state.value)
        val code = assertIs<CodeState.Shown>(ready.code).code
        val a = backgroundScope.async { s.parent.parentPairing().joinWithScan(ready.invite.link(), "Mila") }
        val b = backgroundScope.async { second.parentPairing().joinWithCode(code, "Mila") }
        runCurrent()
        val requests = s.nursery.parentRequests.requests.value
        assertEquals(setOf("Anna's iPhone", "Ben's phone"), requests.map { it.name }.toSet())
        requests.forEach { s.nursery.approveParent(it.id) }
        runCurrent()
        advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS)
        runCurrent()
        a.await(); b.await()
        flow.stop()
        // Both can monitor: each one's first call opens, sealed with its own key.
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        second.startParent(second.store.pairings.parents.single().roomId)
        runCurrent()
        advanceTimeBy(1_500)
        assertEquals(2, s.nursery.state.value.nursery!!.ui.value.listeners.size)
        s.parent.state.value.parent!!.setWatching(true)
        second.state.value.parent!!.setWatching(true)
        runCurrent()
        assertEquals(CallState.LIVE, s.parent.state.value.parent!!.ui.value.call)
        assertEquals(CallState.LIVE, second.state.value.parent!!.ui.value.call)
    }

    @Test
    fun aRequestWhileListeningShowsANotificationOnTheBabyPhone() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val second = AppController(backgroundScope, FakePlatform(s.clock, s.hub, "Ben's phone"), s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = s.server.backend)
        // A QR code made earlier (say on the home screen's "Add a parent phone"), still open.
        val room = s.nursery.store.pairings.nursery!!.roomId
        val invite = PairingInvite.create(room)
        s.server.backend.openInvite(room, s.nurseryPlatform.keys.getOrCreate(), s.nursery.store.deviceId, "Old Pixel", invite.claimToken)
        s.nursery.store.updatePairings { all ->
            all.copy(nursery = all.nursery!!.copy(invites = all.nursery!!.invites + OpenInvite(invite.claimToken, Pairing.pairKey(room, invite.secret).b64u(), PairingVia.QR, s.clock() + 600_000)))
        }
        val join = backgroundScope.async { second.parentPairing().joinWithScan(invite.link(), "Mila") }
        runCurrent()
        assertEquals("Ben's phone wants to listen", s.nurseryPlatform.notifier.pairingRequest)
        s.nursery.approveParent(s.nursery.parentRequests.requests.value.single().id)
        runCurrent()
        assertNull(s.nurseryPlatform.notifier.pairingRequest)
        advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS)
        runCurrent()
        assertTrue(join.isCompleted)
    }

    @Test
    fun theServerSeesNoMessageContent() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.parent.state.value.parent!!.setHearsShown(true)
        feed(s, Sounds.cry(4_000))
        assertTrue(s.server.relayed.isNotEmpty())
        for (text in s.server.relayed) {
            val obj = Json.parseToJsonElement(text).jsonObject
            assertEquals(setOf("t", "from", "to", "box"), obj.keys, text)
            assertNotNull(s.open(text), "every relayed message opens with the pair key")
        }
        assertTrue(s.server.relayed.none { "crying" in it || "sdp" in it || "alertMode" in it })
        assertTrue(s.server.relayed.mapNotNull { s.open(it) }.any { it is Status && it.hears != null })
    }

    @Test
    fun replayedAndForgedMessagesAreIgnored() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        val nurseryId = s.nursery.store.pairings.nursery!!.myDeviceId
        // A stop command the parent really sent, replayed by the server later: nothing happens.
        parent.setLight(NightLight(level = 0.5f))
        runCurrent()
        val glow = s.server.relayed.last { (s.open(it) as? Command)?.name == Command.GLOW }
        parent.setLight(NightLight.OFF)
        runCurrent()
        val nurseryWs = s.server.connects.size
        s.server.inject(nurseryId, glow)
        runCurrent()
        assertFalse(s.nursery.state.value.nursery!!.ui.value.light.on, "a replay within the connection is refused")
        // After the nursery reconnects, the old message is worthless too.
        s.server.dropSocket(nurseryId, notifyClient = true)
        advanceTimeBy(2_000)
        assertTrue(s.server.connects.size > nurseryWs)
        s.server.inject(nurseryId, glow)
        runCurrent()
        assertFalse(s.nursery.state.value.nursery!!.ui.value.light.on)
        // An unsealed message is dropped by the server and would be by the phone.
        s.server.inject(nurseryId, """{"t":"cmd","from":"${parent.pairing.myDeviceId}","name":"stop_session","on":true}""")
        runCurrent()
        assertNotNull(s.nursery.state.value.nursery)
        // A bye forged without the key doesn't end the parent's monitoring quietly.
        s.server.inject(parent.pairing.myDeviceId, """{"t":"bye","from":"$nurseryId","box":"${Crypto.randomBytes(80).b64u()}"}""")
        runCurrent()
        assertEquals(ParentConn.Monitoring, parent.ui.value.conn)
    }

    @Test
    fun quietNightShowsConnectedAndQuiet() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(5_000))
        val ui = s.parent.state.value.parent!!.ui.value
        assertEquals(LinkStatus.Ok, ui.link)
        assertTrue(ui.nurseryOnline)
        assertEquals(SessionState.QUIET, ui.state)
        assertNull(ui.alert)
        assertEquals(CallState.OFF, ui.call, "alerts-only mode streams nothing while quiet")
        assertEquals(1, s.nursery.state.value.nursery!!.ui.value.listeners.size)
    }

    /**
     * In "Alerts" the nursery plays here only because of an alert: the monitor says so and offers "Turn off", which silences
     * it at once (the alert and its log go on) until the next alert, which plays again.
     */
    @Test
    fun theAlertsSoundCanBeStoppedUntilTheNextAlert() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        val parent = s.parent.state.value.parent!!
        val peer = s.parentPlatform.media.created.single()
        assertTrue(parent.ui.value.alertSound, "playing only because of the alert")
        assertFalse(peer.muted)

        parent.stopAlertSound()
        runCurrent()
        assertTrue(peer.muted, "stopped at once")
        assertFalse(parent.ui.value.alertSound)
        assertFalse(parent.ui.value.hearing)
        assertNotNull(parent.ui.value.alert, "the alert itself goes on")
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm, "and so does its alarm")
        feed(s, Sounds.room(12_000))
        assertNull(parent.ui.value.alert)
        assertTrue(peer.muted, "no sound after the alert either")
        feed(s, Sounds.room(20_000))
        assertEquals(CallState.OFF, parent.ui.value.call, "the call closes")

        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertTrue(parent.ui.value.alertSound, "the next alert plays again")
        assertFalse(s.parentPlatform.media.created.last().muted)
    }

    /** "Play all sounds" isn't sound because of an alert, and choosing "Alerts" again changes nothing. */
    @Test
    fun liveListeningOffersNoStopAndChoosingTheSameModeChangesNothing() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        feed(s, Sounds.room(2_000))
        assertTrue(parent.ui.value.hearing)
        assertFalse(parent.ui.value.alertSound)
        parent.setMode(ListenMode.ALERTS_ONLY)
        feed(s, Sounds.cry(4_000))
        assertTrue(parent.ui.value.alertSound)
        parent.setMode(ListenMode.ALERTS_ONLY)
        runCurrent()
        assertTrue(parent.ui.value.alertSound, "re-choosing Alerts is no hidden stop")
    }

    @Test
    fun cryAlertsTheParentOpensAVerifiedCallAndLogsTheNight() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        val parent = s.parent.state.value.parent!!
        var ui = parent.ui.value
        assertNotNull(ui.alert, "a cry raises an alert")
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm)
        assertTrue(s.parentPlatform.notifier.shown.any { it.first.contains("Mila") })
        // The call opened automatically and the fingerprints checked out.
        assertEquals(CallState.LIVE, ui.call)
        val parentPeer = s.parentPlatform.media.created.single()
        assertFalse(parentPeer.muted, "the parent hears the nursery during an alert")
        assertTrue(s.nurseryPlatform.media.created.single().role == PeerRole.NURSERY)

        parent.acknowledgeAlert()
        assertNull(s.parentPlatform.sound.alarm)
        // "I'm going": the nursery sound mutes here so it doesn't echo once the parent is in the room.
        runCurrent()
        assertTrue(parentPeer.muted, "muted while walking over")
        assertTrue(parent.ui.value.mutedUntil > 0)
        // The nursery boosts talk-back so a parent's voice is clearly audible in the room.
        assertEquals(app.plainoss.babymonitor.platform.TALK_BACK_GAIN, s.nurseryPlatform.media.created.single().gain)
        // Quiet again: the alert ends after the quiet period and is logged.
        feed(s, Sounds.room(12_000))
        ui = parent.ui.value
        assertNull(ui.alert)
        assertTrue(ui.events.any { it is NightEvent.Alert })
    }

    @Test
    fun aNewAlertUnmutesAndTheManualMuteCanBeLifted() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(app.plainoss.babymonitor.session.ListenMode.LIVE)
        runCurrent()
        val peer = s.parentPlatform.media.created.single()
        assertFalse(peer.muted)
        parent.setSoundMuted(true)
        runCurrent()
        assertTrue(peer.muted, "muted by hand")
        parent.setListenVolume(3f)
        assertEquals(3f, peer.gain)
        assertEquals(3f, s.parent.store.settings.listenVolume, "remembered")
        // A cry while muted: the parent hears it.
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertFalse(peer.muted, "a new alert always plays")
        assertEquals(0L, parent.ui.value.mutedUntil)
    }

    @Test
    fun flashlightTurnsItselfOffAfterTwoMinutes() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setLight(NightLight(level = 0f, torch = true))
        runCurrent()
        assertTrue(s.nurseryPlatform.media.torchOn)
        assertTrue(parent.ui.value.torchOffAt > 0, "the parent sees the countdown")
        advanceTimeBy(2 * 60_000L + 1_000)
        assertFalse(s.nurseryPlatform.media.torchOn)
        assertFalse(parent.ui.value.light.on)
    }

    @Test
    fun talkBackDoesNotRaiseAnAlertButACryAfterwardsDoes() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setTalking(true)
        runCurrent()
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        assertNull(parent.ui.value.alert, "held while the parent talks")
        parent.setTalking(false)
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert, "still crying after the talk: the alert goes out")
    }

    /** Plays [pcm] into what the parent phone receives from the nursery, in real time. */
    private fun TestScope.receive(peer: app.plainoss.babymonitor.testkit.FakePeer, pcm: ShortArray, chunkMs: Int = 20) {
        val chunk = Sounds.RATE * chunkMs / 1000
        var i = 0
        while (i < pcm.size) {
            val end = minOf(pcm.size, i + chunk)
            peer.receivedAudio?.invoke(pcm.copyOfRange(i, end), end - i)
            advanceTimeBy(chunkMs.toLong())
            i = end
        }
        runCurrent()
    }

    /** A feedback howl building up: a 1375 Hz tone growing 12 dB a second from −45 dBFS. */
    private fun howl(ms: Int): ShortArray = ShortArray(Sounds.RATE * ms / 1000) { i ->
        val t = i.toDouble() / Sounds.RATE
        val a = Math.pow(10.0, minOf(-6.0, -45 + 12 * t) / 20) * 32767
        (a * kotlin.math.sin(2 * Math.PI * 1375 * t)).toInt().toShort()
    }

    @Test
    fun aHowlLowersOnlyTheParentsSpeakerForAWhile() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        runCurrent()
        val peer = s.parentPlatform.media.created.single()
        assertEquals(1.5f, peer.gain)
        receive(peer, Sounds.room(1_000))
        assertNull(parent.ui.value.loweredVolume)

        receive(peer, howl(2_000))
        var ui = parent.ui.value
        assertEquals(1.5f * 0.2512f, peer.gain, 0.002f, "−12 dB")
        assertEquals(peer.gain, ui.loweredVolume, "the slider shows how loud it really plays")
        assertEquals(1.5f, ui.listenVolume, "the parent's volume setting stays")
        assertEquals(1.5f, s.parent.store.settings.listenVolume)
        assertFalse(peer.muted)
        // Nothing else reacts: no alarm, no notification, no alert, and the nursery plays talk-back as before.
        assertNull(s.parentPlatform.sound.alarm)
        assertTrue(s.parentPlatform.notifier.shown.isEmpty())
        assertNull(ui.alert)
        assertEquals(app.plainoss.babymonitor.platform.TALK_BACK_GAIN, s.nurseryPlatform.media.created.single().gain)

        // "Back up": the parent's volume at once.
        parent.restoreSound()
        assertNull(parent.ui.value.loweredVolume)
        assertEquals(1.5f, peer.gain)

        // It howls again: cut deeper. Dragging the slider then sets the volume and ends the cut.
        receive(peer, howl(2_000))
        assertEquals(1.5f * 0.1259f, peer.gain, 0.002f, "−18 dB the second time")
        parent.setListenVolume(1f)
        assertNull(parent.ui.value.loweredVolume)
        assertEquals(1f, peer.gain)
        assertEquals(1f, s.parent.store.settings.listenVolume, "remembered")

        // Howling once more: lowered, then back by itself after 30 s without a howl and a 10 s ramp, the slider rising with it.
        receive(peer, howl(2_000))
        assertTrue(parent.ui.value.loweredVolume!! < 1f)
        receive(peer, Sounds.room(30_000))
        advanceTimeBy(5_000)
        val rising = parent.ui.value.loweredVolume!!
        assertTrue(rising > 1f * 0.0632f && rising < 1f, "part way back up: $rising")
        assertEquals(rising, peer.gain, 0.001f)
        advanceTimeBy(7_000)
        ui = parent.ui.value
        assertNull(ui.loweredVolume)
        assertEquals(1f, peer.gain)
    }

    @Test
    fun aMutedParentIgnoresAHowl() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        parent.setSoundMuted(true)
        runCurrent()
        val peer = s.parentPlatform.media.created.single()
        receive(peer, howl(2_000))
        assertNull(parent.ui.value.loweredVolume, "this phone isn't playing: another one howls")
        assertEquals(1.5f, peer.gain)
    }

    @Test
    fun afterAnAlarmAlertsOnlyGoesBackToSilence() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertTrue(parent.ui.value.hearing)
        // Nobody taps anything: the alarm rings until the crying stops.
        feed(s, Sounds.room(12_000))
        assertNull(parent.ui.value.alert, "the alert ends when the crying does")
        feed(s, Sounds.room(ParentEngine.AFTER_ALERT_MS.toInt() + ParentEngine.ALERT_LISTEN_MS.toInt()))
        val ui = parent.ui.value
        assertEquals(ListenMode.ALERTS_ONLY, ui.mode)
        assertFalse(ui.hearing, "alerts only: silent again after the alert")
        assertTrue(s.parentPlatform.media.created.last().muted, "nothing plays")
        assertEquals(CallState.OFF, ui.call, "the call closes again")
    }

    @Test
    fun afterImGoingAlertsOnlyLooksNormalAgainButANewCryStillOnlyChimes() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        parent.acknowledgeAlert()
        runCurrent()
        assertTrue(parent.ui.value.soundMuted(s.clock()), "muted while walking over: shown")
        feed(s, Sounds.room(12_000))
        assertNull(parent.ui.value.alert)
        feed(s, Sounds.room(ParentEngine.ALERT_LISTEN_MS.toInt()))
        val ui = parent.ui.value
        assertEquals(ListenMode.ALERTS_ONLY, ui.mode)
        assertFalse(ui.hearing)
        assertFalse(ui.soundMuted(s.clock()), "alerts only looks like itself again: nothing plays anyway")
        // Still within the "I'm going" time: the parent may be in the nursery, so a new cry only chimes.
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertNull(s.parentPlatform.sound.alarm, "no loud alarm in the nursery")
    }

    @Test
    fun theNurseryHoldsNewAlertsWhileTheParentsAlarmRings() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(8_000))
        // The parent's alarm rings in the nursery (here: the 3 s test alarm); the nursery hears it as noise.
        parent.testAlarm()
        runCurrent()
        feed(s, Sounds.cry(2_500))
        assertNull(parent.ui.value.alert, "held while the parent's alarm rings")
        // The alarm stopped: if the noise goes on, the alert goes out.
        feed(s, Sounds.cry(3_000))
        assertNotNull(parent.ui.value.alert)
    }

    @Test
    fun talkBackHoldsAlertsOnlyOverACallThatIsUp() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.hub.connects = false
        val parent = s.parent.state.value.parent!!
        parent.setTalking(true)
        runCurrent()
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert, "a talk command without a live call holds nothing")
    }

    @Test
    fun noParentCanHoldACryForLongerThanAMinute() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(3_000))
        // A parent phone keeps its alarm going on and off (as a misbehaving phone could, for ever).
        val heldFrom = s.clock()
        var alertAt = 0L
        repeat(40) {
            parent.testAlarm()
            feed(s, Sounds.cry(2_000))
            if (alertAt == 0L && parent.ui.value.alert != null) alertAt = s.clock()
        }
        assertTrue(alertAt > 0, "the cry went out in the end")
        assertTrue(alertAt - heldFrom <= NurseryEngine.MAX_HOLD_MS + 3_000, "held ${alertAt - heldFrom} ms")
    }

    @Test
    fun aCryHeldUntilItEndedStillShowsInTheNightLog() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(3_000))
        parent.setTalking(true)
        runCurrent()
        feed(s, Sounds.cry(4_000))
        feed(s, Sounds.room(12_000))
        assertNull(parent.ui.value.alert)
        assertTrue(parent.ui.value.events.any { it is NightEvent.Alert && !it.alerted }, "logged without an alarm")
        assertTrue(s.parentPlatform.sound.alarms.none { it == AlarmKind.CRY })
    }

    @Test
    fun aCryWhileTheParentIsInTheNurseryOnlyChimes() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        parent.acknowledgeAlert()
        assertNull(s.parentPlatform.sound.alarm)
        feed(s, Sounds.room(12_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
        assertNull(s.parentPlatform.sound.alarm, "no loud alarm in the nursery")
        assertTrue(s.parentPlatform.media.created.last().muted, "sound stays off: no howling between the phones")
    }

    @Test
    fun alertWhoseEndWasLostClearsOnceTheNurseryIsQuietAgain() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(7_000))
        feed(s, Sounds.cry(4_500))
        val parent = s.parent.state.value.parent!!
        assertNotNull(parent.ui.value.alert)
        // The nursery drops off while the cry ends, so its "alert ended" never reaches the parent.
        val nurseryId = s.nursery.store.deviceId
        s.server.reachable = false
        s.server.dropSocket(nurseryId, notifyClient = true)
        feed(s, Sounds.room(12_000))
        assertNotNull(parent.ui.value.alert, "still open while the nursery is away")
        s.server.reachable = true
        feed(s, Sounds.room(30_000))
        assertNull(parent.ui.value.alert, "closed after the nursery is back and quiet")
    }

    @Test
    fun testAlertsCloseOnTheirOwn() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val nurseryId = s.nursery.store.deviceId
        s.nursery.state.value.nursery!!.testAlert()
        runCurrent()
        // Lose the end message.
        s.server.dropSocket(nurseryId, notifyClient = true)
        advanceTimeBy(15_000)
        assertNull(s.parent.state.value.parent!!.ui.value.alert)
    }

    @Test
    fun tamperedAnswerIsRefused() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.server.tamperAnswers = true
        s.parent.state.value.parent!!.setWatching(true)
        runCurrent()
        assertTrue(s.parent.state.value.parent!!.ui.value.securityProblem)
        advanceTimeBy(60_000)
        assertTrue(s.parent.state.value.parent!!.ui.value.call != CallState.LIVE, "a forged answer never connects")
    }

    @Test
    fun watchingTurnsTheNurseryCameraOnAndOffAgain() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setWatching(true)
        runCurrent()
        advanceTimeBy(1_100)
        val nurseryUi = s.nursery.state.value.nursery!!.ui.value
        assertTrue(nurseryUi.cameraOn)
        assertTrue(s.nurseryPlatform.session.cameraOn)
        assertTrue(s.nurseryPlatform.media.created.single().videoOn)
        assertTrue(parent.ui.value.videoActive)
        // Auto stop after the default 10 minutes.
        advanceTimeBy(10 * 60_000L + 1_000)
        assertFalse(parent.ui.value.watching)
        assertFalse(s.nursery.state.value.nursery!!.ui.value.cameraOn)
    }

    @Test
    fun watchingKeepsTheListeningMode() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.ALERTS_ONLY)
        parent.setWatching(true)
        runCurrent()
        advanceTimeBy(1_100)
        val peer = s.parentPlatform.media.created.last()
        assertTrue(parent.ui.value.videoActive)
        assertTrue(peer.muted, "watching alone doesn't turn the sound on in Alerts only")
        // The video's speaker button: sound for this viewing only.
        parent.setVideoSound(true)
        assertFalse(peer.muted)
        parent.setVideoSound(false)
        assertTrue(peer.muted)
        parent.setVideoSound(true)
        parent.setWatching(false)
        runCurrent()
        assertTrue(peer.muted, "closing the video goes back to Alerts only at once")
        assertFalse(parent.ui.value.hearing)
        parent.setWatching(true)
        runCurrent()
        assertTrue(peer.muted, "the next viewing starts silent again")
        // Hear everything: watching keeps the sound; the speaker button mutes.
        parent.setMode(ListenMode.LIVE)
        assertFalse(peer.muted)
        parent.setVideoSound(false)
        assertTrue(peer.muted)
        assertTrue(parent.ui.value.mutedUntil > 0)
        parent.setVideoSound(true)
        assertFalse(peer.muted)
    }

    @Test
    fun silentWatchingKeepsTheCallOpen() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.ALERTS_ONLY)
        parent.setWatching(true)
        runCurrent()
        advanceTimeBy(1_100)
        assertTrue(parent.ui.value.videoActive)
        // Well past the call's linger time, the phone locked and unlocked: the video must still run.
        parent.setInBackground(true)
        advanceTimeBy(3 * 60_000L)
        parent.setInBackground(false)
        runCurrent()
        assertTrue(parent.ui.value.watching)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        assertTrue(parent.ui.value.videoActive, "the camera stays on while watching silently")
        assertTrue(s.nursery.state.value.nursery!!.ui.value.cameraOn)
    }

    @Test
    fun glowAndTheAlertModeReachTheNursery() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setLight(NightLight(level = 0.8f, torch = true))
        parent.setAlertMode(AlertMode.ANY_SOUND)
        runCurrent()
        val n = s.nursery.state.value.nursery!!.ui.value
        assertEquals(NightLight(0.8f, torch = true), n.light)
        assertTrue(s.nurseryPlatform.media.torchOn)
        assertEquals(0.8f, s.nursery.store.settings.glowLevel)
        assertEquals(AlertMode.ANY_SOUND, n.alertMode)
        assertEquals(AlertMode.ANY_SOUND, s.nursery.store.settings.alerts)
    }

    @Test
    fun parentSeesTheNightLightAndSwitchesTheNurseryCamera() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        val nursery = s.nursery.state.value.nursery!!
        runCurrent()
        assertTrue(parent.ui.value.canFlip)
        assertTrue(parent.ui.value.hasTorch)
        assertFalse(parent.ui.value.nurseryFront)

        // Turned on at the nursery: the parent shows it.
        nursery.setLight(NightLight(level = 0.3f))
        runCurrent()
        assertEquals(NightLight(0.3f), parent.ui.value.light)

        parent.flipCamera()
        runCurrent()
        assertTrue(nursery.ui.value.frontCamera)
        assertTrue(s.nurseryPlatform.media.frontCamera)
        assertTrue(s.nursery.store.settings.frontCamera, "remembered for the next night")
        assertTrue(parent.ui.value.nurseryFront)

        // Light off turns the flashlight off too.
        parent.setLight(NightLight(level = 0.5f, torch = true))
        runCurrent()
        assertTrue(s.nurseryPlatform.media.torchOn)
        parent.setLight(NightLight.OFF)
        runCurrent()
        assertFalse(s.nurseryPlatform.media.torchOn)
        assertFalse(nursery.ui.value.light.on)
    }

    @Test
    fun aNurseryWithoutTorchIgnoresTheFlashlight() = runTest {
        val s = Scenario(this)
        s.nurseryPlatform.media.cameras = CameraInfo(hasBack = true, hasFront = false, hasTorch = false)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        runCurrent()
        assertFalse(parent.ui.value.canFlip)
        parent.setLight(NightLight(level = 1f, torch = true))
        parent.flipCamera()
        runCurrent()
        val n = s.nursery.state.value.nursery!!.ui.value
        assertEquals(NightLight(1f, torch = false), n.light)
        assertFalse(n.frontCamera)
        assertFalse(s.nurseryPlatform.media.torchOn)
    }

    @Test
    fun lostNurseryRaisesTheAlarmAfterThirtySecondsAndRecovers() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val nurseryId = s.nursery.store.deviceId
        s.server.reachable = false
        s.server.dropSocket(nurseryId, notifyClient = true)
        advanceTimeBy(5_000)
        val parent = s.parent.state.value.parent!!
        assertIs<LinkStatus.Degraded>(parent.ui.value.link)
        assertNull(s.parentPlatform.sound.alarm)
        advanceTimeBy(30_000)
        assertIs<LinkStatus.Lost>(parent.ui.value.link)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
        // Network back: the nursery reconnects on its own and the alarm stops.
        s.server.reachable = true
        advanceTimeBy(20_000)
        assertEquals(LinkStatus.Ok, parent.ui.value.link)
        assertNull(s.parentPlatform.sound.alarm)
        assertTrue(parent.ui.value.events.any { it is NightEvent.LinkLost })
    }

    /**
     * Started right after pairing, before the baby phone was started (it still shows its pairing screen): no session
     * waits for it, the start screen says it isn't listening, without an alarm; Start then monitors it.
     */
    @Test
    fun parentStartedRightAfterPairingGoesBackToTheStartScreenWithoutAlarm() = runTest {
        val s = Scenario(this)
        pairByQr(s)
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(60_000)
        assertNull(s.parent.state.value.parent)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[s.room])
        assertEquals(s.room, s.parent.state.value.homePick)
        assertTrue(s.parentPlatform.sound.alarms.isEmpty(), "no alarm before the nursery was ever connected")
        s.nursery.startNursery()
        advanceTimeBy(1_000)
        s.parent.startParent(s.room)
        advanceTimeBy(3_000)
        val parent = s.parent.state.value.parent!!
        assertEquals(LinkStatus.Ok, parent.ui.value.link)
        assertTrue(parent.ui.value.everConnected)
    }

    @Test
    fun aNurseryThatVanishesSilentlyAlarmsWithinFortySeconds() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(5_000))
        // The socket dies without the server noticing (no presence change): only the missing status tells.
        val nurseryId = s.nursery.store.deviceId
        s.server.reachable = false
        s.server.dropSocketSilently(nurseryId)
        advanceTimeBy(45_000)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
    }

    @Test
    fun aServerThatKeepsSayingTheNurseryIsThereCannotHoldOffTheAlarm() = runTest {
        val s = Scenario(this)
        startBoth(s)
        feed(s, Sounds.room(5_000))
        val nurseryId = s.nursery.store.deviceId
        val parentId = s.parent.store.deviceId
        // The nursery is cut off, and the server pretends otherwise: "it left, it is back", over and over. Nothing
        // sealed by the nursery arrives, so the server's word alone must not look like monitoring.
        s.server.reachable = false
        s.server.dropSocketSilently(nurseryId)
        repeat(9) {
            advanceTimeBy(10_000)
            s.server.inject(parentId, Codec.encode(Presence(nurseryId, false)))
            s.server.inject(parentId, Codec.encode(Presence(nurseryId, true)))
            runCurrent()
        }
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
    }

    @Test
    fun aParentThatUnpairsItselfIsForgottenOnTheBabyPhoneKeyAndAll() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parentId = s.parent.store.deviceId
        assertNotNull(s.nursery.store.pairings.nursery!!.parentKeys[parentId])
        s.parent.forgetBabyPhone(s.room)
        runCurrent()
        val room = s.nursery.store.pairings.nursery!!
        assertTrue(room.parents.isEmpty())
        assertTrue(room.parentKeys.isEmpty(), "no key is kept for a phone that left")
    }

    @Test
    fun stoppingTheNurseryOnPurposeDoesNotAlarm() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.nursery.stopSession()
        runCurrent()
        advanceTimeBy(60_000)
        val parent = s.parent.state.value.parent!!
        assertEquals(LinkStatus.Ended, parent.ui.value.link)
        assertTrue(s.parentPlatform.sound.alarms.none { it == AlarmKind.CONNECTION_LOST })
    }

    /** A second parent phone ("Ben's phone") paired to the same nursery, both sessions running with the first parent's. */
    private suspend fun TestScope.startWithSecondParent(s: Scenario): AppController {
        pairByQr(s)
        val platform = FakePlatform(s.clock, s.hub, "Ben's phone")
        val second = AppController(backgroundScope, platform, s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = s.server.backend)
        s.pair("Mila", parent = second)
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        second.startParent(second.store.pairings.parents.single().roomId)
        runCurrent()
        advanceTimeBy(1_500)
        return second
    }

    @Test
    fun stopOnAParentStopsOnlyThatPhone() = runTest {
        val s = Scenario(this)
        val second = startWithSecondParent(s)
        val parentId = s.parent.store.deviceId
        assertEquals(2, s.nursery.state.value.nursery!!.ui.value.listeners.size)

        s.parent.stopSession()
        runCurrent()
        // This phone stopped at once: no session, service, notification or link; the offer is up.
        assertNull(s.parent.state.value.parent)
        assertNull(s.parentPlatform.session.running)
        assertNull(s.parentPlatform.notifier.current)
        assertFalse(s.server.isOnline(parentId))
        val stopped = assertNotNull(s.parent.state.value.parentStopped)
        assertEquals(NurseryStop.LISTENING, stopped.nursery)
        assertEquals(s.clock() + AppController.STOP_OFFER_MS, stopped.offerUntil)
        assertTrue(s.parent.store.nightEvents().last() is NightEvent.Stopped, "the night is logged as stopped")

        // The nursery keeps listening for the other parent phone, and a cry reaches only that one.
        advanceTimeBy(1_000)
        assertEquals(1, s.nursery.state.value.nursery!!.ui.value.listeners.size)
        feed(s, Sounds.room(2_000))
        feed(s, Sounds.cry(4_000))
        assertNotNull(second.state.value.parent!!.ui.value.alert)
        assertNull(s.parentPlatform.sound.alarm)
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
        assertTrue(s.parentPlatform.notifier.shown.isEmpty())

        // Left alone, the offer ends and nothing runs on this phone.
        advanceTimeBy(AppController.STOP_OFFER_MS)
        assertNull(s.parent.state.value.parentStopped)
        assertNull(s.parent.state.value.parent)
        assertFalse(s.server.isOnline(parentId))
        assertNull(s.parentPlatform.session.running)
        assertTrue(s.parentPlatform.media.created.none { !it.closed }, "no call left open")
        assertNotNull(s.nursery.state.value.nursery, "the nursery still listens")
        // Too late for "Stop it too": nothing happens.
        s.parent.stopNurseryToo()
        advanceTimeBy(1_000)
        assertNotNull(s.nursery.state.value.nursery)
        assertFalse(s.server.isOnline(parentId))
    }

    @Test
    fun stopItTooStopsTheNurseryWithinTheWindow() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parentId = s.parent.store.deviceId
        s.parent.stopSession()
        advanceTimeBy(5_000)
        s.parent.stopNurseryToo()
        runCurrent()
        assertNull(s.nursery.state.value.nursery)
        assertNull(s.nurseryPlatform.session.running)
        assertEquals(NurseryStop.STOPPED, s.parent.state.value.parentStopped?.nursery)
        // The brief link is closed again: no session or alarm here either.
        assertFalse(s.server.isOnline(parentId))
        assertNull(s.parent.state.value.parent)
        assertNull(s.parentPlatform.session.running)
        // "Both phones stopped" stays a moment, past the original window, then goes.
        advanceTimeBy(AppController.STOP_RESULT_MS - 1)
        assertNotNull(s.parent.state.value.parentStopped)
        advanceTimeBy(2)
        assertNull(s.parent.state.value.parentStopped)
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
    }

    @Test
    fun testAlarmStopsByItselfEvenWithoutASession() = runTest {
        val s = Scenario(this)
        // From the "Paired" screen or settings: no session, and the screen may close at once.
        s.parent.testAlarm()
        runCurrent()
        assertEquals(AlarmKind.TEST, s.parentPlatform.sound.alarm)
        advanceTimeBy(AppController.TEST_ALARM_MS + 1)
        assertNull(s.parentPlatform.sound.alarm, "the test alarm stops on its own")
    }

    @Test
    fun testAlarmDuringASessionNeverStopsARealAlarm() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        s.parent.testAlarm()
        runCurrent()
        assertEquals(AlarmKind.TEST, s.parentPlatform.sound.alarm)
        advanceTimeBy(AppController.TEST_ALARM_MS + 1)
        assertNull(s.parentPlatform.sound.alarm)
        feed(s, Sounds.room(3_000))
        feed(s, Sounds.cry(4_000))
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm)
        // A test now doesn't replace or end the real alarm.
        s.parent.testAlarm()
        advanceTimeBy(AppController.TEST_ALARM_MS + 1)
        assertEquals(AlarmKind.CRY, s.parentPlatform.sound.alarm)
        assertNotNull(parent.ui.value.alert)
    }

    @Test
    fun startingAgainDuringTheOfferMonitorsAgain() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.parent.stopSession()
        advanceTimeBy(2_000)
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_500)
        assertNull(s.parent.state.value.parentStopped)
        val parent = assertNotNull(s.parent.state.value.parent)
        assertEquals(LinkStatus.Ok, parent.ui.value.link)
        assertEquals("parent", s.parentPlatform.session.running)
        // The offer's timer doesn't end the new session.
        advanceTimeBy(AppController.STOP_OFFER_MS)
        assertNotNull(s.parent.state.value.parent)
        feed(s, Sounds.cry(4_000))
        assertNotNull(parent.ui.value.alert)
    }

    @Test
    fun stopItTooSaysSoWhenTheNurseryIsOffline() = runTest {
        val s = Scenario(this)
        startBoth(s)
        // The nursery phone lost its connection (the server noticed).
        s.server.dropSocket(s.nursery.store.deviceId)
        s.parent.stopSession()
        runCurrent()
        s.parent.stopNurseryToo()
        runCurrent()
        assertEquals(NurseryStop.UNREACHABLE, s.parent.state.value.parentStopped?.nursery)
        assertFalse(s.server.isOnline(s.parent.store.deviceId))
        advanceTimeBy(AppController.STOP_UNREACHABLE_MS + 1)
        assertNull(s.parent.state.value.parentStopped)
    }

    @Test
    fun startWhileStopItTooRunsDoesNotHang() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parentId = s.parent.store.deviceId
        s.parent.stopSession()
        runCurrent()
        // "Stop it too" is still trying (the room isn't reachable yet) when the parent taps Start again.
        s.server.reachable = false
        s.parent.stopNurseryToo()
        runCurrent()
        assertEquals(NurseryStop.STOPPING, s.parent.state.value.parentStopped?.nursery)
        s.parent.startParent(s.room)
        s.server.reachable = true
        advanceTimeBy(REMOTE_STOP_TIMEOUT_MS + 3_000)
        // The short stop connection finished first; the new session then connected (not stuck) and heard that the
        // baby phone stopped: back on the start screen, which says so.
        assertFalse(s.server.isListening(s.nursery.store.deviceId, s.room))
        assertNull(s.parent.state.value.parent)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[s.room])
        assertNull(s.parent.state.value.parentStopped)
        assertFalse(s.server.isOnline(parentId), "no connection left behind")
    }

    @Test
    fun stopItTooGivesUpWhenTheServerCantBeReached() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.parent.stopSession()
        runCurrent()
        // This phone lost its internet: the room can't be reached.
        s.server.reachable = false
        s.parent.stopNurseryToo()
        runCurrent()
        assertEquals(NurseryStop.STOPPING, s.parent.state.value.parentStopped?.nursery)
        advanceTimeBy(REMOTE_STOP_TIMEOUT_MS + 1)
        assertEquals(NurseryStop.UNREACHABLE, s.parent.state.value.parentStopped?.nursery)
        assertNotNull(s.nursery.state.value.nursery, "the nursery keeps listening")
        advanceTimeBy(AppController.STOP_UNREACHABLE_MS + 1)
        assertNull(s.parent.state.value.parentStopped)
    }

    @Test
    fun liveModeKeepsACallOpenAndLowBatteryWarns() = runTest {
        val s = Scenario(this)
        startBoth(s)
        val parent = s.parent.state.value.parent!!
        parent.setMode(ListenMode.LIVE)
        advanceTimeBy(2_000)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        assertFalse(s.parentPlatform.media.created.last().muted)
        s.nurseryPlatform.device.battery.value = app.plainoss.babymonitor.platform.Battery(12, false)
        advanceTimeBy(1_000)
        assertTrue(parent.ui.value.lowBattery)
        assertTrue(s.parentPlatform.notifier.shown.any { it.second == AlarmKind.WARNING })
    }

    @Test
    fun testAlertFromTheNurserySoundsOnTheParent() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.nursery.state.value.nursery!!.testAlert()
        runCurrent()
        assertEquals(AlarmKind.TEST, s.parentPlatform.sound.alarm)
        advanceTimeBy(5_000)
        assertNull(s.parent.state.value.parent!!.ui.value.alert)
    }

    @Test
    fun unpairingTheNurseryUnpairsTheParent() = runTest {
        val s = Scenario(this)
        startBoth(s)
        s.nursery.deleteNurseryRoom()
        runCurrent()
        advanceTimeBy(2_000)
        assertNull(s.nursery.store.pairings.nursery)
        val parent = s.parent.state.value.parent!!
        assertTrue(parent.ui.value.unpaired)
        assertEquals(ParentConn.Unpaired, parent.ui.value.conn)
        // Monitoring ended without the user asking: never in silence.
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
        assertTrue(s.parentPlatform.notifier.shown.any { it.first == "Not monitoring" })
        // "Pair again" forgets it.
        s.parent.forgetBabyPhone(parent.roomId)
        assertNull(s.parent.state.value.parent)
        assertTrue(s.parent.store.pairings.parents.isEmpty())
    }

    @Test
    fun startingListeningAlwaysDefaultsToAlertsOnly() = runTest {
        val s = Scenario(this)
        // Legacy persisted settings with listenMode="LIVE" must decode cleanly and still default new sessions to ALERTS_ONLY.
        s.parentPlatform.storage.put("settings_v1", """{"listenMode":"LIVE"}""")
        startBoth(s)
        val first = s.parent.state.value.parent!!
        assertEquals(ListenMode.ALERTS_ONLY, first.ui.value.mode)
        assertFalse(first.ui.value.hearing)
        assertEquals(CallState.OFF, first.ui.value.call)

        // Switching to LIVE during the session works, then stopping and starting again goes back to ALERTS_ONLY.
        first.setMode(ListenMode.LIVE)
        advanceTimeBy(2_000)
        assertEquals(ListenMode.LIVE, first.ui.value.mode)
        assertEquals(CallState.LIVE, first.ui.value.call)
        assertTrue(first.ui.value.hearing)

        s.parent.stopSession()
        runCurrent()
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_500)
        val second = s.parent.state.value.parent!!
        assertEquals(ListenMode.ALERTS_ONLY, second.ui.value.mode)
        assertFalse(second.ui.value.hearing)
        assertEquals(CallState.OFF, second.ui.value.call)
    }
}
