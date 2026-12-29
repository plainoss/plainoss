package app.plainoss.tuner.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoteTest {
    @Test
    fun noteNames() {
        assertEquals(NoteName(4, 2), NoteName.of(40))
        assertEquals(NoteName(9, 4), NoteName.of(69))
        assertEquals(NoteName(11, 0), NoteName.of(23))
        assertEquals(NoteName(0, -1), NoteName.of(0))
        assertTrue(NoteName.of(61).isSharp)
        assertFalse(NoteName.of(60).isSharp)
    }

    @Test
    fun naming() {
        assertEquals("E2", NoteNaming.English.name(40))
        assertEquals("H3", NoteNaming.German.name(59))
        assertEquals("B3", NoteNaming.English.name(59))
        assertEquals("La4", NoteNaming.Solfege.name(69))
    }

    @Test
    fun pitches() {
        assertEquals(440.0, Pitches.hz(69))
        assertEquals(82.4069, Pitches.hz(40), 1e-4)
        assertEquals(432.0, Pitches.hz(69, a4 = 432.0))
        assertEquals(40.0, Pitches.midi(Pitches.hz(40)), 1e-9)
        assertEquals(40, Pitches.nearest(83.5))
        assertEquals(100.0, Pitches.cents(Pitches.hz(70), Pitches.hz(69)), 1e-9)
        assertEquals(-5.0, Pitches.cents(Pitches.hz(39.95), Pitches.hz(40)), 1e-9)
    }
}
