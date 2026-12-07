package app.plainoss.babymonitor

import app.plainoss.babymonitor.night.LinkStatus
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.AlertUi
import app.plainoss.babymonitor.session.NoticeAction
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.session.NoticeTone
import app.plainoss.babymonitor.session.NurseryUi
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.session.nurseryNotice
import app.plainoss.babymonitor.session.parentNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The ongoing notifications: readable at a glance from the lock screen, with the right buttons. */
class StatusNoticeTest {
    private val s = NoticeStrings()
    private val now = 10 * 60_000L
    /** Minutes since the clock's zero as "m:ss"-ish text, enough to check which time is shown. */
    private val time: (Long) -> String = { "t${it / 60_000}" }
    private val ok = ParentUi(conn = ParentConn.Monitoring, link = LinkStatus.Ok, everConnected = true, signalUp = true, nurseryOnline = true)

    private fun parent(u: ParentUi, name: String = "Mila") = parentNotice(u, name, now, s, time)

    @Test
    fun quietNightShowsNameQuietSinceAndNurseryBattery() {
        val n = parent(ok.copy(stateSince = 3 * 60_000L, battery = 64))
        assertEquals("Mila · all quiet", n.title)
        assertEquals("Quiet since t3 · Nursery 64%", n.text)
        assertEquals(NoticeTone.CALM, n.tone)
        assertEquals(listOf(NoticeAction.STOP), n.actions, "nothing to mute while the sound is off")
        assertEquals(0L, n.chronometerAt)
    }

    @Test
    fun withoutANameTheTitleStillReadsWell() {
        assertEquals("All quiet in the nursery", parent(ok, name = "").title)
        assertEquals("Your baby is crying", parent(ok.copy(alert = AlertUi(now, test = false)), name = "").title)
    }

    @Test
    fun lowOrChargingNurseryBattery() {
        assertEquals("Nursery 80% · charging", parent(ok.copy(battery = 80, charging = true)).text)
        val low = parent(ok.copy(battery = 9, lowBattery = true))
        assertEquals("Nursery battery low: 9%", low.text)
        assertEquals(NoticeTone.ATTENTION, low.tone)
    }

    @Test
    fun hearingOffersMuteAndAMuteOffersUnmuteUntilItExpires() {
        val live = parent(ok.copy(hearing = true))
        assertEquals("Listening live", live.text)
        assertEquals(listOf(NoticeAction.MUTE, NoticeAction.STOP), live.actions)

        val muted = parent(ok.copy(hearing = true, mutedUntil = now + 30 * 60_000L))
        assertEquals("Sound muted here until t40", muted.text)
        assertEquals(listOf(NoticeAction.UNMUTE, NoticeAction.STOP), muted.actions)

        val expired = parent(ok.copy(hearing = true, mutedUntil = now - 1))
        assertEquals(listOf(NoticeAction.MUTE, NoticeAction.STOP), expired.actions)
    }

    @Test
    fun pausedAlertsAreShownFirst() {
        val n = parent(ok.copy(snoozedUntil = now + 5 * 60_000L, stateSince = 60_000L))
        assertEquals("Alerts paused until t15 · Quiet since t1", n.text)
        assertEquals(NoticeTone.ATTENTION, n.tone)
    }

    @Test
    fun anAlertCountsUpAndOffersGoingAndPause() {
        val n = parent(ok.copy(alert = AlertUi(now - 65_000, test = false), hearing = true, state = SessionState.ALERT))
        assertEquals("Mila is crying", n.title)
        assertEquals("You're hearing the nursery", n.text)
        assertEquals(NoticeTone.ALARM, n.tone)
        assertEquals(now - 65_000, n.chronometerAt)
        assertFalse(n.countDown)
        assertEquals(listOf(NoticeAction.GOING, NoticeAction.PAUSE, NoticeAction.STOP), n.actions)
    }

    @Test
    fun afterImGoingTheSoundIsOffUntilAndCanBeUnmuted() {
        val n = parent(
            ok.copy(alert = AlertUi(now, test = false, acknowledged = true), mutedUntil = now + ParentEngine.GOING_MUTE_MS),
        )
        assertEquals("On your way · sound off here until t20", n.text)
        assertEquals(NoticeTone.ATTENTION, n.tone)
        assertEquals(listOf(NoticeAction.UNMUTE, NoticeAction.STOP), n.actions)
    }

    @Test
    fun aNurseryThatCantHearCryingComesBeforeEverythingButTheLink() {
        val n = parent(ok.copy(nurseryProblem = NurseryProblem.MICROPHONE, battery = 64))
        assertEquals("The baby phone can't use its microphone", n.title)
        assertEquals("No alerts until it can. Allow the microphone there, then start it again.", n.text)
        assertEquals(NoticeTone.ALARM, n.tone)
        assertEquals("The baby phone can't detect sounds", parent(ok.copy(nurseryProblem = NurseryProblem.DETECTION)).title)
    }

    @Test
    fun stirringWithoutAlert() {
        val n = parent(ok.copy(state = SessionState.STIRRING, stateSince = now))
        assertEquals("Some sound in the nursery", n.title)
        assertFalse(n.text.contains("Quiet since"))
    }

    @Test
    fun checkingAtTheStartIsCalm() {
        val n = parent(ParentUi())
        assertEquals("Looking for the baby phone…", n.title)
        assertEquals("Usually takes a second.", n.text)
        assertEquals(NoticeTone.CALM, n.tone)
    }

    @Test
    fun aBabyPhoneThatIsOffOrStoppedSaysSinceWhenWithoutAlarm() {
        val off = parent(ParentUi(conn = ParentConn.Off(since = 4 * 60_000L)))
        assertEquals("The baby phone isn't listening", off.title)
        assertEquals("Not listening · since t4", off.text)
        assertEquals(NoticeTone.ATTENTION, off.tone)
        assertEquals("Not listening", parent(ParentUi(conn = ParentConn.Off(null))).text)

        val stopped = parent(ok.copy(conn = ParentConn.Stopped(at = 3 * 60_000L)))
        assertEquals("The baby phone stopped listening", stopped.title)
        assertEquals("Someone stopped it on the baby phone at t3. No alarm.", stopped.text)
        assertEquals(NoticeTone.ATTENTION, stopped.tone)
        assertEquals(listOf(NoticeAction.STOP), stopped.actions)
    }

    @Test
    fun aBabyPhoneThatWentAwayBeforeMonitoringCantBeReachedWithoutAlarm() {
        val n = parent(ParentUi(conn = ParentConn.Unreachable(since = 4 * 60_000L)))
        assertEquals("Can't reach the baby phone", n.title)
        assertEquals("Since t4 · check its Wi‑Fi and power", n.text)
        assertEquals(NoticeTone.ATTENTION, n.tone)
        assertEquals(listOf(NoticeAction.STOP), n.actions)
    }

    @Test
    fun thisPhoneOfflineBlamesThisPhone() {
        val n = parent(ParentUi(conn = ParentConn.ThisPhoneOffline(), networkUp = false))
        assertEquals("This phone is offline", n.title)
        assertEquals(NoticeTone.ATTENTION, n.tone)
    }

    @Test
    fun aDroppedLinkCountsDownToTheAlarm() {
        val since = now - 12_000
        val n = parent(ok.copy(conn = ParentConn.Dropped(since), link = LinkStatus.Degraded(since)))
        assertEquals("Lost the baby phone", n.title)
        assertTrue(n.countDown)
        assertEquals(since + ParentEngine.LOST_AFTER_MS, n.chronometerAt)
        assertEquals(NoticeTone.ATTENTION, n.tone)
    }

    @Test
    fun aLostLinkSaysSinceWhenAndCanBePaused() {
        val n = parent(ok.copy(conn = ParentConn.Lost(2 * 60_000L)))
        assertEquals("Can't reach the baby phone", n.title)
        assertEquals("Since t2 · check its Wi‑Fi and power", n.text)
        assertEquals(NoticeTone.ALARM, n.tone)
        assertEquals(listOf(NoticeAction.PAUSE, NoticeAction.STOP), n.actions)

        val paused = parent(ok.copy(conn = ParentConn.Lost(0), snoozedUntil = now + 60_000))
        assertEquals("Alerts paused until t11", paused.text)
        assertEquals(listOf(NoticeAction.STOP), paused.actions)
    }

    @Test
    fun aShortGapStillReadsAsMonitoring() {
        assertEquals("Mila · all quiet", parent(ok.copy(conn = ParentConn.Gap)).title)
    }

    @Test
    fun nurserySaysWhetherAParentIsThere() {
        val base = NurseryUi(connected = true)
        val one = listOf(DeviceInfo("p1", name = "Anna's iPhone"))
        assertEquals("No parent phone listening", nurseryNotice(base, "Mila", s).text)
        assertEquals("Listening for Mila", nurseryNotice(base, "Mila", s).title)
        assertEquals("Listening in the nursery", nurseryNotice(base, "", s).title)
        assertEquals("Listened to by Anna's iPhone", nurseryNotice(base.copy(listeners = one), "Mila", s).text)
        assertEquals("Listened to by Anna's iPhone, Parent phone", nurseryNotice(base.copy(listeners = one + DeviceInfo("p2")), "Mila", s).text)
        assertEquals("Camera on · a parent is watching", nurseryNotice(base.copy(listeners = one, cameraOn = true), "Mila", s).text)
        assertEquals("Parent is talking", nurseryNotice(base.copy(listeners = one, cameraOn = true, parentTalking = true), "Mila", s).text)
        val offline = nurseryNotice(NurseryUi(connected = false), "Mila", s)
        assertEquals("No connection · reconnecting…", offline.title)
        assertEquals(NoticeTone.ATTENTION, offline.tone)
        val first = nurseryNotice(NurseryUi(connected = false), "Mila", s, everConnected = false)
        assertEquals("Connecting to the internet…", first.text)
        assertEquals(NoticeTone.CALM, first.tone)
        assertEquals(NoticeTone.ALARM, nurseryNotice(base.copy(problem = NurseryProblem.MICROPHONE), "Mila", s).tone)
        val detection = nurseryNotice(base.copy(listeners = one, problem = NurseryProblem.DETECTION), "Mila", s)
        assertEquals("Can't detect sounds · restart the app", detection.text)
        assertEquals(NoticeTone.ALARM, detection.tone)
        assertEquals(listOf(NoticeAction.STOP), nurseryNotice(base, "Mila", s).actions)
    }
}
