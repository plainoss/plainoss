package app.plainoss.babymonitor

import app.plainoss.babymonitor.session.BabyPhoneStatus.Checking
import app.plainoss.babymonitor.session.BabyPhoneStatus.Listening
import app.plainoss.babymonitor.session.BabyPhoneStatus.NotListening
import app.plainoss.babymonitor.session.BabyPhoneStatus.Unknown
import app.plainoss.babymonitor.session.preselectBabyPhone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which baby phone the parent's start screen offers before the parent picks one. */
class BabyPhoneChoiceTest {
    private val paired = listOf("home", "tablet", "anna")

    @Test
    fun theOnlyOneListeningWinsOverTheOneUsedLast() =
        assertEquals("tablet", preselectBabyPhone(paired, mapOf("home" to NotListening(null), "tablet" to Listening, "anna" to NotListening(null)), last = "home"))

    @Test
    fun withSeveralListeningTheOneUsedLast() =
        assertEquals("anna", preselectBabyPhone(paired, mapOf("home" to Listening, "tablet" to Listening, "anna" to Listening), last = "anna"))

    @Test
    fun withNoneListeningTheOneUsedLast() =
        assertEquals("tablet", preselectBabyPhone(paired, mapOf("home" to NotListening(null), "tablet" to NotListening(5L), "anna" to Unknown), last = "tablet"))

    @Test
    fun whileTheStatesComeInTheOneUsedLastThenTheOneThatTurnsOutListening() {
        assertEquals("home", preselectBabyPhone(paired, mapOf("home" to Checking, "tablet" to Checking, "anna" to Checking), last = "home"))
        assertEquals("home", preselectBabyPhone(paired, emptyMap(), last = "home"))
        assertEquals("anna", preselectBabyPhone(paired, mapOf("home" to NotListening(null), "tablet" to Checking, "anna" to Listening), last = "home"))
    }

    @Test
    fun withNoHistoryTheFirstPaired() {
        assertEquals("home", preselectBabyPhone(paired, mapOf("home" to Listening, "tablet" to Listening), last = null))
        assertEquals("home", preselectBabyPhone(paired, emptyMap(), last = null))
        // One used last but forgotten since.
        assertEquals("home", preselectBabyPhone(paired, emptyMap(), last = "gone"))
    }

    @Test
    fun nothingPairedNothingOffered() = assertNull(preselectBabyPhone(emptyList(), emptyMap(), last = "home"))
}
