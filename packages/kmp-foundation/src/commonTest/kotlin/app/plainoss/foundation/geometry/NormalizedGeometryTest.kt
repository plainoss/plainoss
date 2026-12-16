package app.plainoss.foundation.geometry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NormalizedGeometryTest {
    @Test
    fun pointClampDistanceAndLerp() {
        val a = NormPoint(-0.2f, 1.5f).clamped()
        assertEquals(NormPoint(0f, 1f), a)

        val origin = NormPoint(0f, 0f)
        val diagonal = NormPoint(0.3f, 0.4f)
        assertEquals(0.5f, origin.distanceTo(diagonal), 1e-5f)
        assertEquals(NormPoint(0.15f, 0.2f), origin.lerp(diagonal, 0.5f))
    }

    @Test
    fun rectContainsAndOverlaps() {
        val rectA = NormRect(0.1f, 0.2f, 0.5f, 0.6f)
        val rectB = NormRect(0.4f, 0.5f, 0.8f, 0.9f)
        val rectC = NormRect(0.6f, 0.2f, 0.9f, 0.6f)

        assertTrue(rectA.contains(rectA.center))
        assertTrue(rectA.overlaps(rectB))
        assertFalse(rectA.overlaps(rectC))
        assertEquals(0.4f, rectA.width, 1e-5f)
        assertEquals(0.4f, rectA.height, 1e-5f)
    }

    @Test
    fun segmentAndArcSampling() {
        val seg = NormSegment(NormPoint(0f, 0f), NormPoint(1f, 0f))
        assertEquals(1f, seg.length, 1e-5f)
        assertEquals(NormPoint(0.5f, 0f), seg.midpoint)

        val arc = NormArc(NormPoint(0.5f, 0.5f), radius = 0.25f, startAngleDeg = 0f, sweepAngleDeg = 90f)
        val pts = arc.samplePoints(steps = 2)
        assertEquals(3, pts.size)
        assertEquals(0.75f, pts.first().x, 1e-5f)
        assertEquals(0.5f, pts.first().y, 1e-5f)
        assertEquals(0.5f, pts.last().x, 1e-5f)
        assertEquals(0.75f, pts.last().y, 1e-5f)
    }
}
