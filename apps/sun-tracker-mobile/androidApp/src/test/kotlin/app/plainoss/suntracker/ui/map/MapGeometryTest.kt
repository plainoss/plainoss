package app.plainoss.suntracker.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapGeometryTest {
    private val center = Offset(100f, 100f)

    private fun assertNear(expected: Offset, actual: Offset, tolerance: Float = 0.01f) {
        assertTrue(abs(expected.x - actual.x) < tolerance && abs(expected.y - actual.y) < tolerance, "expected $expected but was $actual")
    }

    @Test
    fun polarPointsNorthUpAndEastRight() {
        assertNear(Offset(100f, 50f), MapGeometry.polar(center, 50f, 0.0))
        assertNear(Offset(150f, 100f), MapGeometry.polar(center, 50f, 90.0))
        assertNear(Offset(100f, 150f), MapGeometry.polar(center, 50f, 180.0))
    }

    @Test
    fun polarRemovesCameraBearing() {
        // With the map turned so east is up, east points to the top of the screen.
        assertNear(Offset(100f, 50f), MapGeometry.polar(center, 50f, 90.0, bearing = 90.0))
    }

    @Test
    fun clipKeepsInsideSegments() {
        val rect = Rect(0f, 0f, 200f, 200f)
        val (a, b) = assertNotNull(MapGeometry.clip(Offset(10f, 10f), Offset(50f, 60f), rect))
        assertEquals(Offset(10f, 10f), a)
        assertEquals(Offset(50f, 60f), b)
    }

    @Test
    fun clipCutsLongShadowsAtTheEdge() {
        val rect = Rect(0f, 0f, 200f, 200f)
        val (_, b) = assertNotNull(MapGeometry.clip(Offset(100f, 100f), Offset(100f, -5000f), rect))
        assertNear(Offset(100f, 0f), b)
    }

    @Test
    fun clipDropsSegmentsOutside() {
        assertNull(MapGeometry.clip(Offset(-50f, -50f), Offset(-10f, -90f), Rect(0f, 0f, 200f, 200f)))
    }

    @Test
    fun zoomDoublesScaleEachLevel() {
        val z1 = MapGeometry.zoomForLength(10.0, 100.0, 48.0)
        val z2 = MapGeometry.zoomForLength(5.0, 100.0, 48.0)
        assertEquals(1.0, z2 - z1, 1e-9)
    }

    @Test
    fun zoomMatchesMapLibreScale() {
        // At the equator, zoom 0 shows the 40 075 km world in 512 dp.
        assertEquals(10.0, MapGeometry.zoomForLength(40_075_016.686 / 1024.0, 512.0, 0.0), 1e-6)
    }

    @Test
    fun zoomIsClamped() {
        assertEquals(MapGeometry.MAX_ZOOM, MapGeometry.zoomForLength(0.001, 100.0, 0.0))
        assertEquals(MapGeometry.MIN_ZOOM, MapGeometry.zoomForLength(1e9, 1.0, 0.0))
    }

    @Test
    fun ringFitsTheVisibleArea() {
        val visible = Rect(0f, 100f, 400f, 500f)
        assertEquals(120f, MapGeometry.ringRadius(Offset(200f, 220f), visible, 50f, 300f))
        assertEquals(50f, MapGeometry.ringRadius(Offset(10f, 300f), visible, 50f, 300f))
        assertEquals(150f, MapGeometry.ringRadius(Offset(200f, 300f), visible, 50f, 150f))
    }

    @Test
    fun spacedIndicesSkipCrowdedLabels() {
        val points = listOf(Offset(0f, 0f), Offset(5f, 0f), Offset(30f, 0f), Offset(40f, 0f), Offset(80f, 0f))
        assertEquals(listOf(0, 2, 4), MapGeometry.spacedIndices(points, 20f))
    }

    @Test
    fun windNames() {
        assertEquals("north", MapGeometry.windName(0.0))
        assertEquals("north", MapGeometry.windName(350.0))
        assertEquals("north-east", MapGeometry.windName(40.0))
        assertEquals("south", MapGeometry.windName(181.0))
        assertEquals("west", MapGeometry.windName(-90.0))
    }

    @Test
    fun sideElevationAt45DegreesCastsShadowAsLongAsThePole() {
        val e = assertNotNull(MapGeometry.sideElevation(45.0, 400f, 200f))
        val pole = e.groundY - e.poleTop.y
        assertEquals(pole, e.shadowTipX - e.poleBase.x, 0.01f)
        assertEquals(false, e.clipped)
        assertNear(Offset(e.shadowTipX, e.groundY), e.rayEnd)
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
