package app.plainoss.babymonitor

import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.BabyPhoneStatus
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.testkit.FakePlatform
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.pairPhones
import app.plainoss.babymonitor.net.ApiException
import app.plainoss.babymonitor.net.SignalBackend
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.protocol.DevicesResponse
import app.plainoss.babymonitor.session.ProbeResult
import app.plainoss.babymonitor.session.probeBabyPhone
import app.plainoss.babymonitor.testkit.Sounds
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
 * Where a parent phone stands, decided fast from the server's answer; several baby phones per parent phone; roles that
 * swap; and who listens, as the baby phone sees it. Phones and server in memory, through the real flows and engines.
 */
class BabyPhonesTest {

    /** Pairs [parent] with [baby]'s room (made on first use) by QR, as on the real screens, with Allow on the baby phone. */
    private fun TestScope.pair(baby: AppController, parent: AppController, name: String = "Mila"): String =
        pairPhones(backgroundScope, { advanceTimeBy(it); runCurrent() }, baby, parent, name).roomId

    private fun TestScope.phone(s: Scenario, name: String) =
        AppController(backgroundScope, FakePlatform(s.clock, s.hub, name), s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = s.server.backend)

    private fun AppController.conn() = state.value.parent!!.ui.value.conn

    @Test
    fun startingABabyPhoneThatIsOffGoesBackToTheStartScreenWithinASecondWithSinceWhenAndNoAlarm() = runTest {
        val s = Scenario(this)
        val pairedAt = s.clock()
        pair(s.nursery, s.parent)
        advanceTimeBy(60 * 60_000L)
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_000)
        // No session waits for it: the start screen shows this baby phone, last connected while it showed its QR code.
        assertNull(s.parent.state.value.parent)
        assertNull(s.parent.store.session, "nothing runs, so nothing was interrupted")
        assertEquals(s.room, s.parent.state.value.homePick)
        assertEquals(BabyPhoneStatus.NotListening(pairedAt), s.parent.state.value.babyPhones[s.room])
        assertTrue(s.parentPlatform.sound.alarms.isEmpty(), "nothing was monitored: no alarm")
        assertTrue(s.parentPlatform.sound.chimes.isEmpty())
        // It comes on: the start screen offers Start; nothing starts without the tap.
        s.nursery.startNursery()
        s.parent.watchBabyPhones(true)
        advanceTimeBy(2_000)
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[s.room])
        assertNull(s.parent.state.value.parent)
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun aBabyPhoneStoppedOnPurposeSaysSoLiveAndOnTheNextStart() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Monitoring, s.parent.conn())

        // Stopped on the baby phone while monitoring: said at once, no alarm.
        val stoppedAt = s.clock()
        s.nursery.stopSession()
        runCurrent()
        assertEquals(ParentConn.Stopped(stoppedAt), s.parent.conn())
        advanceTimeBy(60_000)
        assertTrue(s.parentPlatform.sound.alarms.none { it == AlarmKind.CONNECTION_LOST })
        // "Stop here too": nothing to offer about a baby phone that doesn't listen.
        s.parent.stopSession()
        runCurrent()
        assertNull(s.parent.state.value.parent)
        assertNull(s.parent.state.value.parentStopped)

        // Next time the server remembers since when it isn't listening: back on the start screen, which says so.
        advanceTimeBy(10 * 60_000L)
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_000)
        assertNull(s.parent.state.value.parent)
        assertEquals(BabyPhoneStatus.NotListening(stoppedAt), s.parent.state.value.babyPhones[s.room])
    }

    @Test
    fun losingInternetMidSessionBlamesThisPhoneAndStillSoundsTheAlarm() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        runCurrent()
        s.parent.startParent(s.room)
        advanceTimeBy(2_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
        s.parentPlatform.device.online.value = false
        s.server.reachable = false
        advanceTimeBy(1_000)
        val conn = s.parent.conn()
        assertTrue(conn is ParentConn.ThisPhoneOffline && conn.alarmAt != null, "offline mid-session counts down to the alarm: $conn")
        assertTrue(s.parentPlatform.sound.alarms.none { it == AlarmKind.CONNECTION_LOST })
        advanceTimeBy(ParentEngine.LOST_AFTER_MS)
        assertTrue(s.parentPlatform.sound.alarms.any { it == AlarmKind.CONNECTION_LOST }, "the alarm sounds without internet too")
        assertEquals("This phone is offline", s.parentPlatform.notifier.current, "it blames this phone, not the baby phone")
        s.parentPlatform.device.online.value = true
        s.server.reachable = true
        advanceTimeBy(20_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    @Test
    fun withoutInternetThisPhoneIsBlamedAtOnce() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        runCurrent()
        s.parentPlatform.device.online.value = false
        s.server.reachable = false
        s.parent.startParent(s.room)
        runCurrent()
        assertEquals(ParentConn.ThisPhoneOffline(), s.parent.conn())
        // The phone thinks it is online but can't reach the service: checking for a while, then this phone again.
        s.parentPlatform.device.online.value = true
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals(ParentConn.Checking, s.parent.conn())
        advanceTimeBy(10_000)
        assertEquals(ParentConn.ThisPhoneOffline(), s.parent.conn())
        assertTrue(s.parentPlatform.sound.alarms.isEmpty())
        s.server.reachable = true
        advanceTimeBy(20_000)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    @Test
    fun monitoringIsGreenOnlyWhileSomethingArrives() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        advanceTimeBy(1_500)
        val parent = s.parent.state.value.parent!!
        assertTrue(s.parentPlatform.sound.chimes.isEmpty(), "no chime when it was listening from the start")
        parent.setScreenShown(true)
        // Quiet: with the screen open the baby phone reports every 2 s, so it stays green.
        repeat(10) {
            advanceTimeBy(1_000)
            assertEquals(ParentConn.Monitoring, parent.ui.value.conn, "green after ${it + 1} s of a quiet room")
        }
        // The baby phone's connection dies without anyone noticing: amber within seconds, a drop within 10 s.
        s.server.reachable = false
        s.server.dropSocketSilently(s.nursery.store.deviceId)
        advanceTimeBy(6_000)
        assertEquals(ParentConn.Gap, parent.ui.value.conn)
        assertNull(s.parentPlatform.sound.alarm)
        advanceTimeBy(5_000)
        val dropped = assertIs<ParentConn.Dropped>(parent.ui.value.conn)
        // The alarm counts from the last thing heard.
        advanceTimeBy(dropped.alarmAt - s.clock() + 1_000)
        assertIs<ParentConn.Lost>(parent.ui.value.conn)
        assertEquals(AlarmKind.CONNECTION_LOST, s.parentPlatform.sound.alarm)
    }

    @Test
    fun withTheScreenClosedQuietStatusesEvery15sStayGreen() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        advanceTimeBy(1_500)
        val parent = s.parent.state.value.parent!!
        repeat(30) {
            advanceTimeBy(1_000)
            assertEquals(ParentConn.Monitoring, parent.ui.value.conn)
        }
    }

    @Test
    fun theBabyPhoneSeesWhoListensNotWhoCould() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        s.nursery.startNursery()
        runCurrent()
        val nursery = s.nursery.state.value.nursery!!
        assertTrue(nursery.ui.value.listeners.isEmpty())
        // Looking at the list of baby phones connects briefly: that isn't listening.
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[s.room])
        assertTrue(nursery.ui.value.listeners.isEmpty(), "a parent phone checking isn't one listening")
        s.parent.watchBabyPhones(false)
        // Monitoring is.
        s.parent.startParent(s.room)
        advanceTimeBy(1_500)
        assertEquals(listOf("Anna's iPhone"), nursery.ui.value.listeners.map { it.name })
        s.parent.stopSession()
        runCurrent()
        assertTrue(nursery.ui.value.listeners.isEmpty())
        // A baby phone started again while the parent phone waits for it (stopped there mid-session) counts it again.
        s.parent.startParent(s.room)
        advanceTimeBy(1_500)
        s.nursery.stopSession()
        runCurrent()
        assertIs<ParentConn.Stopped>(s.parent.conn())
        s.nursery.startNursery()
        advanceTimeBy(1_500)
        assertEquals(1, s.nursery.state.value.nursery!!.ui.value.listeners.size)
    }

    /**
     * The start screen waits for the baby phone it offers: the baby phones are asked every 5 s while it isn't listening
     * (every 15 s once it is), so Start shows within seconds of it starting; nothing starts by itself.
     */
    @Test
    fun whileTheStartScreenWaitsForABabyPhoneItIsAskedEvery5s() = runTest {
        val s = Scenario(this)
        val home = pair(s.nursery, s.parent)
        s.parent.watchBabyPhones(true)
        s.parent.awaitBabyPhone(home)
        runCurrent()
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[home])
        advanceTimeBy(1_000)
        s.nursery.startNursery()
        runCurrent()
        advanceTimeBy(AppController.BABY_PHONE_WAIT_MS)
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[home], "within 5 s")
        assertNull(s.parent.state.value.parent, "no automatic start")
        // Listening: back to every 15 s.
        val before = s.server.devicesRequests
        advanceTimeBy(AppController.BABY_PHONES_REFRESH_MS - 2_000)
        assertEquals(before, s.server.devicesRequests, "not asked again before 15 s")
        advanceTimeBy(2_000)
        assertTrue(s.server.devicesRequests > before)
        // Stopped there: seen at the next regular look, then asked every 5 s again.
        s.nursery.stopSession()
        advanceTimeBy(AppController.BABY_PHONES_REFRESH_MS)
        assertIs<BabyPhoneStatus.NotListening>(s.parent.state.value.babyPhones[home])
        val waiting = s.server.devicesRequests
        advanceTimeBy(2 * AppController.BABY_PHONE_WAIT_MS)
        assertEquals(waiting + 2, s.server.devicesRequests, "asked every 5 s")
        assertNull(s.parent.state.value.parent)
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun aParentPhoneListsSeveralBabyPhonesAndSwitchesWithoutStop() = runTest {
        val s = Scenario(this)
        val tablet = phone(s, "Tablet at home")
        val home = pair(s.nursery, s.parent, "Mila")
        val away = pair(tablet, s.parent, "Mila")
        val parents = s.parent.store.pairings.parents
        assertEquals(listOf(home, away), parents.map { it.roomId })
        assertEquals(listOf("Old Pixel", "Tablet at home"), parents.map { it.babyPhoneName })

        // One listening, one stopped earlier.
        tablet.startNursery()
        runCurrent()
        tablet.stopSession()
        runCurrent()
        val tabletStoppedAt = s.clock()
        s.nursery.startNursery()
        advanceTimeBy(60_000)
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[home])
        assertEquals(BabyPhoneStatus.NotListening(tabletStoppedAt), s.parent.state.value.babyPhones[away])

        // Monitoring the first, then switching: no Stop in between, no "Stop it too" offer.
        s.parent.startParent(home)
        advanceTimeBy(1_500)
        tablet.startNursery()
        advanceTimeBy(AppController.BABY_PHONES_REFRESH_MS)
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[away])
        assertFalse(home in s.parent.state.value.babyPhones, "the one being monitored isn't probed (its own session knows)")
        s.parent.switchBabyPhone(away)
        advanceTimeBy(1_500)
        val parent = assertNotNull(s.parent.state.value.parent)
        assertEquals(away, parent.roomId)
        assertEquals(ParentConn.Monitoring, parent.ui.value.conn)
        assertNull(s.parent.state.value.parentStopped)
        assertEquals(1, tablet.state.value.nursery!!.ui.value.listeners.size)
        assertTrue(s.nursery.state.value.nursery!!.ui.value.listeners.isEmpty())
        assertEquals(away, s.parent.store.lastBabyPhone)
        // A cry on the one not monitored doesn't alert.
        Sounds.cry(4_000).asList().chunked(Sounds.RATE / 10).forEach { s.nurseryPlatform.media.feed(it.toShortArray()); advanceTimeBy(100) }
        assertNull(parent.ui.value.alert)
        s.parent.watchBabyPhones(false)
    }

    /**
     * Looking at the baby phones never touches a session: a look is a plain request, not a connection, so however the
     * looks and session starts interleave (switching back and forth while the list refreshes), the server only ever sees
     * the sessions' own connections, and none is replaced.
     */
    @Test
    fun looksAtTheBabyPhonesNeverReplaceASession() = runTest {
        val s = Scenario(this)
        val tablet = phone(s, "Tablet at home")
        val home = pair(s.nursery, s.parent)
        val away = pair(tablet, s.parent)
        s.nursery.startNursery(); tablet.startNursery()
        runCurrent()
        val me = s.parent.store.deviceId
        val before = s.server.connects.count { it.endsWith("/$me") }
        s.parent.watchBabyPhones(true)
        var sessions = 0
        repeat(6) { i ->
            // Start right while looks are being made, in both rooms.
            s.parent.refreshBabyPhones()
            if (i == 0) s.parent.startParent(home) else s.parent.switchBabyPhone(if (i % 2 == 0) home else away)
            sessions++
            s.parent.refreshBabyPhones()
            advanceTimeBy(AppController.BABY_PHONES_REFRESH_MS + 1_000)
            val parent = s.parent.state.value.parent!!
            assertEquals(ParentConn.Monitoring, parent.ui.value.conn, "session $i is still connected")
            assertTrue(s.server.isOnline(me, parent.roomId))
        }
        assertEquals(sessions, s.server.connects.count { it.endsWith("/$me") } - before, "only the sessions connected")
        assertTrue(s.server.devicesRequests > 0, "the looks went out as requests")
        val other = if (s.parent.state.value.parent!!.roomId == home) away else home
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[other])
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun withoutInternetNoBabyPhoneIsKnownUntilThisPhoneIsBack() = runTest {
        val s = Scenario(this)
        val home = pair(s.nursery, s.parent)
        s.nursery.startNursery()
        runCurrent()
        s.parentPlatform.device.online.value = false
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertEquals(BabyPhoneStatus.Checking, s.parent.state.value.babyPhones[home])
        s.parentPlatform.device.online.value = true
        runCurrent()
        assertEquals(BabyPhoneStatus.Listening, s.parent.state.value.babyPhones[home])
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun aForgottenOrUnpairedBabyPhoneLeavesTheList() = runTest {
        val s = Scenario(this)
        val tablet = phone(s, "Tablet at home")
        val home = pair(s.nursery, s.parent)
        val away = pair(tablet, s.parent)
        s.parent.forgetBabyPhone(home)
        runCurrent()
        assertEquals(listOf(away), s.parent.store.pairings.parents.map { it.roomId })
        // The tablet unpairs everyone: the next look finds the pairing gone and drops it.
        tablet.deleteNurseryRoom()
        runCurrent()
        s.parent.watchBabyPhones(true)
        runCurrent()
        assertTrue(s.parent.store.pairings.parents.isEmpty())
        assertTrue(s.parent.state.value.pairings.parents.isEmpty())
        s.parent.watchBabyPhones(false)
    }

    @Test
    fun thePartnersPhoneBecomesABabyPhoneAndBothKeepTheirPairings() = runTest {
        val s = Scenario(this)
        val home = pair(s.nursery, s.parent)
        // On vacation the parent phone becomes a baby phone (its own room), and the old baby phone listens to it.
        val vacation = pair(s.parent, s.nursery)
        assertEquals(vacation, s.parent.store.pairings.nursery!!.roomId)
        assertEquals(listOf(home), s.parent.store.pairings.parents.map { it.roomId }, "the parent pairing stays")
        s.parent.startNursery()
        s.nursery.startParent(vacation)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Monitoring, s.nursery.conn())
        // In real time, as a microphone delivers it: a cry must go on for a while to alert.
        Sounds.cry(4_500).asList().chunked(Sounds.RATE / 10).forEach { s.parentPlatform.media.feed(it.toShortArray()); advanceTimeBy(100) }
        assertNotNull(s.nursery.state.value.parent!!.ui.value.alert, "the swapped roles work end to end")

        // Back home: each switches back from the mode screen, with nothing to pair again.
        s.parent.stopSession()
        s.nursery.stopSession()
        runCurrent()
        s.nursery.setMode(PhoneMode.BABY)
        s.parent.setMode(PhoneMode.PARENT)
        s.nursery.startNursery()
        s.parent.startParent(home)
        advanceTimeBy(1_500)
        assertEquals(ParentConn.Monitoring, s.parent.conn())
    }

    /** The fake server, except that the next [refusals] looks are answered as [error]. */
    private class Flaky(val real: SignalBackend, var refusals: Int, val error: ApiException) : SignalBackend by real {
        override suspend fun devices(roomId: String, key: DeviceKey, deviceId: String): DevicesResponse {
            if (refusals > 0) { refusals--; throw error }
            return real.devices(roomId, key, deviceId)
        }
    }

    @Test
    fun aPairingIsDroppedOnlyWhenTheServerSaysUnpairedTwice() = runTest {
        val s = Scenario(this)
        pair(s.nursery, s.parent)
        val pairing = s.parent.store.pairings.parents.single()
        val key = { s.parentPlatform.keys.getOrCreate() }
        val unpaired = ApiException(401, "unpaired", "")
        assertIs<ProbeResult.Found>(probeBabyPhone(Flaky(s.server.backend, 1, unpaired), key, pairing, s.clock), "once is checked again")
        assertEquals(ProbeResult.Unpaired, probeBabyPhone(Flaky(s.server.backend, 2, unpaired), key, pairing, s.clock))
        // A 404 or 403 without the server's own answer (a proxy, a captive portal) means nothing.
        for (status in listOf(403, 404)) {
            val other = ApiException(status, "http_$status", "<html>")
            assertEquals(ProbeResult.Found(BabyPhoneStatus.Unknown), probeBabyPhone(Flaky(s.server.backend, 2, other), key, pairing, s.clock))
        }
    }
}
