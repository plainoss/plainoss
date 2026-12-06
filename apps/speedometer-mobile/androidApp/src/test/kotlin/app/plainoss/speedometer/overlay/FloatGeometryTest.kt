package app.plainoss.speedometer.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FloatGeometryTest {
    /** A 1080 × 2400 portrait phone with a 100 px status bar and a 60 px gesture bar. */
    private val portrait = Area(0, 100, 1080, 2340)
    private val margin = 10
    private val w = 300
    private val h = 140

    @Test
    fun restsOnEitherSideEdge() {
        assertEquals(FloatPoint(10, 110), FloatGeometry.place(FloatFractions(0f, 0f), w, h, portrait, margin))
        val bottomRight = FloatGeometry.place(FloatFractions(1f, 1f), w, h, portrait, margin)
        assertEquals(1080 - 10 - 300, bottomRight.x)
        assertEquals(2340 - 10 - 140, bottomRight.y)
    }

    @Test
    fun defaultIsRightEdgeUpperThirdBelowTheStatusBar() {
        val p = FloatGeometry.place(FloatFractions.Default, w, h, portrait, margin)
        assertEquals(FloatSide.Right, FloatFractions.Default.side)
        assertEquals(1080 - 10 - 300, p.x)
        assertTrue(p.y > portrait.top)
        assertTrue(p.y < portrait.top + portrait.height / 3)
    }

    @Test
    fun fractionsRoundTripThroughPixels() {
        val start = FloatFractions(1f, 0.37f)
        val p = FloatGeometry.place(start, w, h, portrait, margin)
        val back = FloatGeometry.fractions(p, w, h, portrait, margin)
        assertEquals(1f, back.x)
        assertEquals(0.37f, back.y, 0.001f)
    }

    @Test
    fun fractionsKeepTheSameSpotAfterRotation() {
        val landscape = Area(80, 0, 2340, 1020)
        val f = FloatFractions(0f, 0.5f)
        val p = FloatGeometry.place(f, w, h, landscape, margin)
        assertEquals(80 + 10, p.x)
        assertEquals(10 + ((1020 - 20 - 140) * 0.5f).toInt(), p.y)
        assertEquals(f, FloatGeometry.fractions(p, w, h, landscape, margin))
    }

    @Test
    fun savedFractionsAreClampedOrDefaulted() {
        assertEquals(FloatFractions.Default, FloatFractions.of(null, 0.4f))
        assertEquals(FloatFractions.Default, FloatFractions.of(Float.NaN, 0.4f))
        assertEquals(FloatFractions(1f, 0f), FloatFractions.of(3f, -2f))
    }

    @Test
    fun snapsToTheNearestSide() {
        val left = FloatGeometry.snap(FloatPoint(200, 900), w, h, 0f, 0f, portrait, margin, 2000f)
        assertEquals(FloatPoint(10, 900), left)
        val right = FloatGeometry.snap(FloatPoint(600, 900), w, h, 0f, 0f, portrait, margin, 2000f)
        assertEquals(FloatPoint(1080 - 10 - 300, 900), right)
    }

    @Test
    fun flingPicksTheSideItPointsTo() {
        // Centre is on the right, but a fast fling to the left wins.
        val p = FloatGeometry.snap(FloatPoint(600, 900), w, h, -3000f, 0f, portrait, margin, 2000f)
        assertEquals(10, p.x)
        // A mostly vertical fling does not change sides.
        val q = FloatGeometry.snap(FloatPoint(600, 900), w, h, -2100f, 6000f, portrait, margin, 2000f)
        assertEquals(1080 - 10 - 300, q.x)
    }

    @Test
    fun snapClampsIntoTheUsableArea() {
        val top = FloatGeometry.snap(FloatPoint(0, -400), w, h, 0f, 0f, portrait, margin, 2000f)
        assertEquals(110, top.y)
        val flung = FloatGeometry.snap(FloatPoint(0, 2000), w, h, 0f, 9000f, portrait, margin, 2000f)
        assertEquals(2340 - 10 - 140, flung.y)
    }

    @Test
    fun closeTargetHitTest() {
        assertTrue(FloatGeometry.overTarget(540f, 2200f, 540f, 2240f, 64f))
        assertTrue(FloatGeometry.overTarget(540f + 64f, 2240f, 540f, 2240f, 64f))
        assertFalse(FloatGeometry.overTarget(540f + 65f, 2240f, 540f, 2240f, 64f))
    }

    @Test
    fun dragKeepsAtLeastHalfOnScreen() {
        val display = Area(0, 0, 1080, 2400)
        assertEquals(FloatPoint(-150, 0), FloatGeometry.clampDrag(FloatPoint(-900, -50), w, h, display))
        assertEquals(FloatPoint(1080 - 150, 2400 - 140), FloatGeometry.clampDrag(FloatPoint(5000, 5000), w, h, display))
    }

    @Test
    fun tinyAreaDoesNotDivideByZero() {
        val tiny = Area(0, 0, 400, 150)
        val p = FloatGeometry.place(FloatFractions(1f, 0.8f), w, h, tiny, margin)
        assertEquals(10, p.y)
        assertEquals(0f, FloatGeometry.fractions(p, w, h, tiny, margin).y)
    }
}
