package app.plainoss.speedometer.core

import kotlin.test.Test
import kotlin.test.assertEquals

class GeoTest {
    @Test
    fun oneDegreeOfLatitude() {
        assertEquals(111_195.0, Geo.distanceM(48.0, 11.0, 49.0, 11.0), 1.0)
        assertEquals(0.0, Geo.distanceM(48.0, 11.0, 48.0, 11.0), 1e-9)
    }

    @Test
    fun bearings() {
        assertEquals(0.0, Geo.bearingDeg(48.0, 11.0, 49.0, 11.0), 1e-9)
        assertEquals(90.0, Geo.bearingDeg(0.0, 0.0, 0.0, 1.0), 1e-9)
        assertEquals(180.0, Geo.bearingDeg(49.0, 11.0, 48.0, 11.0), 1e-9)
        assertEquals(270.0, Geo.bearingDeg(0.0, 1.0, 0.0, 0.0), 1e-9)
    }

    @Test
    fun destinationRoundTrips() {
        val p = Geo.destination(48.137, 11.575, 37.0, 1_234.0)
        assertEquals(1_234.0, Geo.distanceM(48.137, 11.575, p.lat, p.lon), 1e-3)
        assertEquals(37.0, Geo.bearingDeg(48.137, 11.575, p.lat, p.lon), 0.01)
    }

    @Test
    fun normalizesAndNamesCompassPoints() {
        assertEquals(350.0, Geo.normalizeDeg(-10.0), 1e-9)
        assertEquals(10.0, Geo.normalizeDeg(370.0), 1e-9)
        assertEquals(0, Geo.compassIndex(350.0))
        assertEquals(2, Geo.compassIndex(90.0))
        assertEquals(4, Geo.compassIndex(90.0, 16))
        assertEquals(3, Geo.compassIndex(260.0, 4))
    }
}
