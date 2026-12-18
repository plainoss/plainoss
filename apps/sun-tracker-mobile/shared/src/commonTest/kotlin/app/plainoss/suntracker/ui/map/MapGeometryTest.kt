package app.plainoss.suntracker.ui.map

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapGeometryTest {
    private val center = PointF(100f, 100f)

    private fun assertNear(expected: PointF, actual: PointF, tolerance: Float = 0.01f) {
        assertTrue(abs(expected.x - actual.x) < tolerance && abs(expected.y - actual.y) < tolerance, "expected $expected but was $actual")
    }

    @Test
    fun polarPointsNorthUpAndEastRight() {
        assertNear(PointF(100f, 50f), MapGeometry.polar(center, 50f, 0.0))
        assertNear(PointF(150f, 100f), MapGeometry.polar(center, 50f, 90.0))
        assertNear(PointF(100f, 150f), MapGeometry.polar(center, 50f, 180.0))
    }

    @Test
    fun polarRemovesCameraBearing() {
        // With the map turned so east is up, east points to the top of the screen.
        assertNear(PointF(100f, 50f), MapGeometry.polar(center, 50f, 90.0, bearing = 90.0))
    }

    @Test
    fun clipKeepsInsideSegments() {
        val rect = BoundsF(0f, 0f, 200f, 200f)
        val (a, b) = assertNotNull(MapGeometry.clip(PointF(10f, 10f), PointF(50f, 60f), rect))
        assertEquals(PointF(10f, 10f), a)
        assertEquals(PointF(50f, 60f), b)
    }

    @Test
    fun clipCutsLongShadowsAtTheEdge() {
        val rect = BoundsF(0f, 0f, 200f, 200f)
        val (_, b) = assertNotNull(MapGeometry.clip(PointF(100f, 100f), PointF(100f, -5000f), rect))
        assertNear(PointF(100f, 0f), b)
    }

    @Test
    fun clipDropsSegmentsOutside() {
        assertNull(MapGeometry.clip(PointF(-50f, -50f), PointF(-10f, -90f), BoundsF(0f, 0f, 200f, 200f)))
    }

    @Test
    fun zoomDoublesScaleEachLevel() {
        val z1 = MapGeometry.zoomForLength(10.0, 100.0, 48.0)
        val z2 = MapGeometry.zoomForLength(5.0, 100.0, 48.0)
        assertEquals(1.0, z2 - z1, 1e-9)
    }

    @Test
    fun zoomMatchesGoogleMapsScale() {
        // At the equator, zoom 0 shows the 40 075 km world in 256 dp.
        assertEquals(10.0, MapGeometry.zoomForLength(40_075_016.686 / 1024.0, 256.0, 0.0), 1e-6)
    }

    @Test
    fun zoomIsClamped() {
        assertEquals(MapGeometry.MAX_ZOOM, MapGeometry.zoomForLength(0.001, 100.0, 0.0))
        assertEquals(MapGeometry.MIN_ZOOM, MapGeometry.zoomForLength(1e9, 1.0, 0.0))
    }

    @Test
    fun ringFitsTheVisibleArea() {
        val visible = BoundsF(0f, 100f, 400f, 500f)
        assertEquals(120f, MapGeometry.ringRadius(PointF(200f, 220f), visible, 50f, 300f))
        assertEquals(50f, MapGeometry.ringRadius(PointF(10f, 300f), visible, 50f, 300f))
        assertEquals(150f, MapGeometry.ringRadius(PointF(200f, 300f), visible, 50f, 150f))
    }

    @Test
    fun spacedIndicesSkipCrowdedLabels() {
        val points = listOf(PointF(0f, 0f), PointF(5f, 0f), PointF(30f, 0f), PointF(40f, 0f), PointF(80f, 0f))
        assertEquals(listOf(0, 2, 4), MapGeometry.spacedIndices(points, 20f))
    }

    @Test
    fun windIndices() {
        assertEquals(0, MapGeometry.windIndex(0.0)) // north
        assertEquals(0, MapGeometry.windIndex(350.0))
        assertEquals(1, MapGeometry.windIndex(40.0)) // north-east
        assertEquals(4, MapGeometry.windIndex(181.0)) // south
        assertEquals(6, MapGeometry.windIndex(-90.0)) // west
    }

    @Test
    fun sideElevationAt45DegreesCastsShadowAsLongAsThePole() {
        val e = assertNotNull(MapGeometry.sideElevation(45.0, 400f, 200f))
        val pole = e.groundY - e.poleTop.y
        assertEquals(pole, e.shadowTipX - e.poleBase.x, 0.01f)
        assertEquals(false, e.clipped)
        assertNear(PointF(e.shadowTipX, e.groundY), e.rayEnd)
        assertTrue(e.sun.x < e.poleBase.x && e.sun.y < e.poleTop.y)
    }

    @Test
    fun sideElevationClipsLowSun() {
        val e = assertNotNull(MapGeometry.sideElevation(3.0, 120f, 80f))
        assertTrue(e.clipped)
        assertTrue(e.rayEnd.y < e.groundY)
    }

    @Test
    fun sideElevationNeedsTheSunUp() {
        assertNull(MapGeometry.sideElevation(-2.0, 120f, 80f))
    }
}
