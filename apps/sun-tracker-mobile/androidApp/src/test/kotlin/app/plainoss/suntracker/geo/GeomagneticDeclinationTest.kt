package app.plainoss.suntracker.geo

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeomagneticDeclinationTest {
    @Test
    fun matchesOfficialNoaaWmm2025TestValues() {
        data class Case(val year: Double, val altKm: Double, val lat: Double, val lon: Double, val expectedDeg: Double)
        val cases = listOf(
            Case(2025.0, 28.0, 89.0, -121.0, -99.77),
            Case(2025.0, 65.0, 43.0, 93.0, 0.50),
            Case(2025.0, 51.0, -33.0, 109.0, -5.49),
            Case(2025.0, 39.0, -59.0, -8.0, -15.75),
            Case(2025.0, 3.0, -50.0, -103.0, 27.96),
            Case(2025.5, 69.0, 38.0, -144.0, 12.93),
            Case(2025.5, 22.0, -37.0, 140.0, 9.28),
            Case(2025.5, 44.0, 33.0, -118.0, 11.10),
            Case(2026.0, 74.0, -57.0, 3.0, -22.51),
            Case(2026.0, 46.0, -24.0, -122.0, 14.01),
        )
        for (c in cases) {
            val actual = GeomagneticDeclination.declinationDegrees(
                latitude = c.lat,
                longitude = c.lon,
                decimalYear = c.year,
                altitudeKm = c.altKm,
            )
            assertEquals(c.expectedDeg, actual, 0.02, "Mismatch at $c")
        }
    }

    @Test
    fun knownCitiesHaveExpectedDeclinationSignAndMagnitude() {
        val mid2026 = LocalDateTime(2026, 7, 1, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()

        // San Francisco (~12.7°E), New York (~12.7°W), London (~1.5°E), Tokyo (~8.1°W),
        // Sydney (~12.8°E), Sao Paulo (~21.9°W), Cape Town (~25.4°W).
        val sf = GeomagneticDeclination.declinationDegrees(37.7749, -122.4194, mid2026)
        assertTrue(sf in 11.5..14.0, "San Francisco declination was $sf")

        val nyc = GeomagneticDeclination.declinationDegrees(40.7128, -74.0060, mid2026)
        assertTrue(nyc in -14.0..-11.5, "New York declination was $nyc")

        val london = GeomagneticDeclination.declinationDegrees(51.5074, -0.1278, mid2026)
        assertTrue(london in 0.5..3.0, "London declination was $london")

        val tokyo = GeomagneticDeclination.declinationDegrees(35.6762, 139.6503, mid2026)
        assertTrue(tokyo in -9.5..-6.5, "Tokyo declination was $tokyo")

        val sydney = GeomagneticDeclination.declinationDegrees(-33.8688, 151.2093, mid2026)
        assertTrue(sydney in 11.5..14.0, "Sydney declination was $sydney")

        val saoPaulo = GeomagneticDeclination.declinationDegrees(-23.5505, -46.6333, mid2026)
        assertTrue(saoPaulo in -23.5..-20.0, "Sao Paulo declination was $saoPaulo")

        val capeTown = GeomagneticDeclination.declinationDegrees(-33.9249, 18.4241, mid2026)
        assertTrue(capeTown in -27.5..-23.5, "Cape Town declination was $capeTown")
    }
}
