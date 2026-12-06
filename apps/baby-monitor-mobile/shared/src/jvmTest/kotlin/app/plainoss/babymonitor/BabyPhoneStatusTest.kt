package app.plainoss.babymonitor

import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.session.BabyPhoneStatus
import app.plainoss.babymonitor.session.UNREACHABLE_FOR_MS
import app.plainoss.babymonitor.session.babyPhoneStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/** A baby phone's state from the server's device list: listening, not listening, or gone without a stop. */
class BabyPhoneStatusTest {
    private val pairedAt = 1_000_000L
    private val now = pairedAt + 5 * 60 * 60_000L
    /** The server's clock runs a minute behind this phone's. */
    private val serverTime = now - 60_000

    private fun status(baby: DeviceInfo) = babyPhoneStatus(listOf(baby), serverTime, "baby", now, pairedAt)
    private fun baby(online: Boolean = false, listening: Boolean = false, lastSeen: Long? = null, stopped: Boolean = false) =
        DeviceInfo("baby", role = Role.BABY, online = online, listening = listening, lastSeen = lastSeen, stopped = stopped)

    @Test
    fun aSessionThatEndedWithoutAStopNotLongAgoCantBeReached() =
        assertEquals(BabyPhoneStatus.Unreachable(now - 5 * 60_000L), status(baby(lastSeen = serverTime - 5 * 60_000L)))

    @Test
    fun stoppedOnPurposeIsNotListeningHoweverRecent() =
        assertEquals(BabyPhoneStatus.NotListening(now - 60_000L), status(baby(lastSeen = serverTime - 60_000L, stopped = true)))

    @Test
    fun longAgoItIsJustNotListening() {
        val lastSeen = serverTime - UNREACHABLE_FOR_MS - 1
        assertEquals(BabyPhoneStatus.NotListening(lastSeen + 60_000), status(baby(lastSeen = lastSeen)))
    }

    @Test
    fun neverListenedSincePairingIsNotListening() {
        // lastSeen is then when it joined its room: before this phone paired.
        val joined = pairedAt - 30_000L
        assertEquals(BabyPhoneStatus.NotListening(joined), status(baby(lastSeen = joined - 60_000L)))
    }

    @Test
    fun itsPairingScreenIsNotListeningNotUnreachable() =
        assertEquals(BabyPhoneStatus.NotListening(now - 60_000L), status(baby(online = true, lastSeen = serverTime - 60_000L)))

    @Test
    fun listeningIsListening() = assertEquals(BabyPhoneStatus.Listening, status(baby(online = true, listening = true)))
}
