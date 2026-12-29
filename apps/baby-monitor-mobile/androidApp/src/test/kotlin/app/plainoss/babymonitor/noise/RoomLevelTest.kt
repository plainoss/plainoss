package app.plainoss.babymonitor.noise

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RoomLevelTest {
    private val room = RoomLevel()

    /** [seconds] of 20 ms frames, each second's frames from [frame] (its index 0–49). */
    private fun play(seconds: Int, frame: (Int) -> Float) = repeat(seconds) { repeat(RoomLevel.FRAMES_PER_S) { i -> room.addFrame(frame(i)) } }

    @Test
    fun aSoundLouderThanTheRoomStandsOut() {
        play(30) { -55f }
        assertEquals(0f, room.takeSeconds().last(), 0.01f, "a steady room is at its usual level")
        play(1) { if (it < 10) -55f else -30f } // a dog barks, with a pause in it
        assertEquals(25f, room.takeSeconds().last(), 0.01f)
        assertTrue(room.takeSeconds().isEmpty(), "each second is handed out once")
    }

    @Test
    fun aSilentRoomCountsAsTheQuietestUsualLevel() {
        play(30) { -70f }
        assertEquals(RoomLevel.QUIETEST_DB, room.usualDb)
        play(1) { -50f }
        assertEquals(10f, room.takeSeconds().last(), 0.01f, "a soft rustle in a silent room is only 10 dB above")
    }

    @Test
    fun aFanTurnedOnBecomesTheUsualLevelWithinMinutes() {
        play(60) { -58f }
        play(1) { -38f }
        assertEquals(20f, room.takeSeconds().last(), 0.01f, "the fan stands out at first")
        play(150) { -38f }
        room.takeSeconds()
        play(1) { -38f }
        assertEquals(0f, room.takeSeconds().last(), 0.01f, "two and a half minutes later it is the room's usual level")
    }

    @Test
    fun cryingWithPausesDoesNotBecomeTheUsualLevel() {
        play(60) { -58f }
        // Ten minutes of crying: loud, with a breath in every second.
        play(600) { if (it < 8) -56f else -25f }
        play(1) { if (it < 8) -56f else -25f }
        assertTrue(room.takeSeconds().last() >= 30f, "still well above the room")
        assertTrue(assertNotNull(room.usualDb) < -50f)
    }

    @Test
    fun nothingIsComparedWhileWarmingUp() {
        play(RoomLevel.WARMUP_S) { if (it < 25) -60f else -20f }
        assertTrue(room.takeSeconds().isEmpty())
        play(1) { if (it < 25) -60f else -20f }
        assertTrue(room.takeSeconds().last() > 30f)
    }
}
