package app.plainoss.suntracker.ui.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinDragTest {
    @Test
    fun onlyTouchesNearThePinOrGripPickItUp() {
        val pin = PointF(500f, 800f)
        assertTrue(PinDragMath.isOnPin(PointF(510f, 790f), pin, radiusPx = 90f))
        assertTrue(PinDragMath.isOnPin(PointF(590f, 800f), pin, radiusPx = 90f))
        assertFalse(PinDragMath.isOnPin(PointF(600f, 800f), pin, radiusPx = 90f))
        assertFalse(PinDragMath.isOnPin(PointF(500f, 800f), null, radiusPx = 90f))
    }

    @Test
    fun grabbingThePinLiftsItAboveTheFinger() {
        val pin = PointF(500f, 800f)
        assertEquals(PointF(0f, -150f), PinDragMath.grabOffset(touch = PointF(505f, 805f), pin = pin, liftPx = 150f))
    }

    @Test
    fun grabbingTheGripKeepsThePinWhereItIsRelativeToTheFinger() {
        val pin = PointF(500f, 800f)
        val grip = PointF(500f, 950f)
        assertEquals(PointF(0f, -150f), PinDragMath.grabOffset(touch = grip, pin = pin, liftPx = 150f))
        assertEquals(PointF(-10f, -145f), PinDragMath.grabOffset(touch = PointF(510f, 945f), pin = pin, liftPx = 150f))
    }
}
