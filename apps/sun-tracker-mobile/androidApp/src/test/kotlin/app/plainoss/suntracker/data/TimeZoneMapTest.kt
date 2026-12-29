package app.plainoss.suntracker.data

import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.TimeZoneMap
import kotlinx.datetime.TimeZone
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Checks the bundled map (specs/sun-tracker/assets/tzmap.bin) against places that defeat simple guesses. */
class TimeZoneMapTest {
    private val map = TimeZoneMap(File("../../../specs/sun-tracker/assets/tzmap.bin").readBytes())

    private fun zone(lat: Double, lon: Double) = map.zoneAt(GeoPoint(lat, lon))

    @Test
    fun resolvesCitiesInMultiZoneCountries() {
        val cases = mapOf(
            GeoPoint(47.61, -122.33) to "America/Los_Angeles", // Seattle
            GeoPoint(45.52, -122.68) to "America/Los_Angeles", // Portland
            GeoPoint(32.78, -96.80) to "America/Chicago", // Dallas
            GeoPoint(36.16, -86.78) to "America/Chicago", // Nashville
            GeoPoint(35.96, -83.92) to "America/New_York", // Knoxville
            GeoPoint(35.08, -106.65) to "America/Denver", // Albuquerque
            GeoPoint(31.76, -106.49) to "America/Denver", // El Paso
            GeoPoint(33.45, -112.07) to "America/Phoenix", // Phoenix
            GeoPoint(51.05, -114.07) to "America/Edmonton", // Calgary
            GeoPoint(55.79, 49.12) to "Europe/Moscow", // Kazan
            GeoPoint(54.35, 18.65) to "Europe/Warsaw", // Gdańsk
            GeoPoint(38.88, -6.97) to "Europe/Madrid", // Badajoz
            GeoPoint(38.72, -9.14) to "Europe/Lisbon", // Lisbon
            GeoPoint(-31.95, 141.47) to "Australia/Broken_Hill", // NSW town on Adelaide time
            GeoPoint(-23.55, -46.63) to "America/Sao_Paulo",
            GeoPoint(-3.12, -60.02) to "America/Manaus",
            GeoPoint(48.1374, 11.5755) to "Europe/Berlin", // Munich
            GeoPoint(-33.8568, 151.2153) to "Australia/Sydney", // Sydney Opera House, on the water
            GeoPoint(27.72, 85.32) to "Asia/Kathmandu",
            GeoPoint(28.61, 77.21) to "Asia/Kolkata",
        )
        cases.forEach { (point, expected) -> assertEquals(expected, map.zoneAt(point), "at $point") }
    }

    @Test
    fun openOceanUsesNauticalZones() {
        assertNull(map.landZoneAt(GeoPoint(0.0, -30.0)))
        assertEquals("Etc/GMT+2", zone(0.0, -30.0))
        assertEquals("Etc/GMT+8", zone(-35.0, -125.0)) // South Pacific, no land in its tile
        // Water near a coast takes the coastal zone (same clock for any sun use at sea nearby).
        assertEquals("Pacific/Auckland", zone(-40.0, 172.0))
        assertEquals("Etc/GMT", TimeZoneMap.oceanZone(5.0))
        assertEquals("Etc/GMT-12", TimeZoneMap.oceanZone(179.9))
    }

    @Test
    fun handlesTheEdgesOfTheWorld() {
        listOf(90.0 to 0.0, -90.0 to 0.0, 0.0 to 180.0, 0.0 to -180.0, 89.99 to 179.99).forEach { (lat, lon) ->
            TimeZone.of(zone(lat, lon)) // never throws, never out of bounds
        }
    }

    @Test
    fun everyZoneIsKnownToTheTimeZoneDatabase() {
        val unknown = map.zoneIds.filter { runCatching { TimeZone.of(it) }.isFailure }
        assertEquals(emptyList(), unknown)
        assertEquals("2026f", map.release)
    }
}
