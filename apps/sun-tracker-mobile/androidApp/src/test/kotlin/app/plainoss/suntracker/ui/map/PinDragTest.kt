package app.plainoss.suntracker.ui.map

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinDragTest {
    @Test
    fun onlyTouchesNearThePinOrGripPickItUp() {
        val pin = Offset(500f, 800f)
        assertTrue(isOnPin(Offset(510f, 790f), pin, radiusPx = 90f))
        assertTrue(isOnPin(Offset(590f, 800f), pin, radiusPx = 90f))
        assertFalse(isOnPin(Offset(600f, 800f), pin, radiusPx = 90f))
        assertFalse(isOnPin(Offset(500f, 800f), null, radiusPx = 90f))
    }

    @Test
    fun grabbingThePinLiftsItAboveTheFinger() {
        val pin = Offset(500f, 800f)
        assertEquals(Offset(0f, -150f), grabOffset(touch = Offset(505f, 805f), pin = pin, liftPx = 150f))
    }

    @Test
    fun grabbingTheGripKeepsThePinWhereItIsRelativeToTheFinger() {
        val pin = Offset(500f, 800f)
        val grip = Offset(500f, 950f)
        assertEquals(Offset(0f, -150f), grabOffset(touch = grip, pin = pin, liftPx = 150f))
        assertEquals(Offset(-10f, -145f), grabOffset(touch = Offset(510f, 945f), pin = pin, liftPx = 150f))
    }
}
