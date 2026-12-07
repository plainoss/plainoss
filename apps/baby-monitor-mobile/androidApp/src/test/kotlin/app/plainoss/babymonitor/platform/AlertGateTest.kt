package app.plainoss.babymonitor.platform

import kotlin.test.Test
import kotlin.test.assertEquals

/** The alert notification never pops up over the app's own alarm screen, and takes over the screen only once. */
class AlertGateTest {
    private val log = mutableListOf<String>()
    private val gate = AlertGate(post = { a, fresh -> log += "post ${a.kind}${if (fresh) " fresh" else ""}" }, cancel = { log += "cancel" })
    private val cry = AlertGate.Alert("Mila is crying", "Tap to listen", AlarmKind.CRY)
    private val lost = AlertGate.Alert("Can't reach the baby phone", "", AlarmKind.CONNECTION_LOST)
    private val battery = AlertGate.Alert("Baby phone battery low", "", AlarmKind.WARNING)

    @Test
    fun inTheBackgroundAnAlarmPostsAtOnceAndTakesOverTheScreen() {
        gate.setVisible(false)
        gate.show(cry)
        assertEquals(listOf("post CRY fresh"), log)
    }

    @Test
    fun whileTheAppIsSeenAnAlarmPostsNothingUntilItGoesAway() {
        gate.setVisible(true)
        gate.show(lost)
        assertEquals(emptyList(), log)
        // Locked or left while it still rings: posted, without turning the screen back on.
        gate.setVisible(false)
        assertEquals(listOf("post CONNECTION_LOST"), log)
        // Back in the app: out of the way again.
        gate.setVisible(true)
        assertEquals(listOf("post CONNECTION_LOST", "cancel"), log)
    }

    @Test
    fun anAlarmThatEndedIsntPostedLater() {
        gate.setVisible(true)
        gate.show(cry)
        gate.clear()
        gate.setVisible(false)
        assertEquals(emptyList(), log)
    }

    @Test
    fun openingTheAppWithdrawsAPostedAlarm() {
        gate.show(cry)
        gate.setVisible(true)
        assertEquals(listOf("post CRY fresh", "cancel"), log)
        // A new alarm while seen: nothing pops up; leaving posts it (it was seen, so no full screen).
        gate.show(lost)
        gate.setVisible(false)
        assertEquals(listOf("post CRY fresh", "cancel", "post CONNECTION_LOST"), log)
    }

    @Test
    fun warningsPostEvenWhileTheAppIsSeen() {
        gate.setVisible(true)
        gate.show(battery)
        gate.setVisible(false)
        gate.setVisible(true)
        assertEquals(listOf("post WARNING fresh"), log)
    }
}
