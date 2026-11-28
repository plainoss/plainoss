package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.data.MapStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MapStylesTest {
    @Test
    fun streetsIsTheReadableDefault() {
        assertEquals(MapStyle.Streets, MapStyle.Default)
        assertEquals(MapStyle.Dark, MapStyle.fromName("Dark"))
        assertEquals(null, MapStyle.fromName("Unknown"))
        assertNotEquals(MapStyles.url(MapStyle.Light), MapStyles.url(MapStyle.Dark))
    }

    @Test
    fun googleOffersStreetsDarkAndSatellite() {
        assertEquals(listOf(MapStyle.Streets, MapStyle.Dark, MapStyle.Satellite), MapStyles.available(MapBackend.Google))
        // A saved "Light" choice falls back to Streets on Google, which is already light.
        assertEquals(MapStyle.Streets, MapStyles.resolve(MapStyle.Light, MapBackend.Google))
        assertEquals(MapStyle.Satellite, MapStyles.resolve(MapStyle.Satellite, MapBackend.Google))
    }

    @Test
    fun mapLibreOffersSatelliteOnlyWhenImageryIsConfigured() {
        val styles = MapStyles.available(MapBackend.MapLibre)
        assertTrue(MapStyle.Light in styles)
        if (MapStyles.satelliteTiles.isBlank()) {
            assertFalse(MapStyle.Satellite in styles)
            assertEquals(MapStyle.Streets, MapStyles.resolve(MapStyle.Satellite, MapBackend.MapLibre))
        } else {
            assertEquals(MapStyle.Satellite, MapStyles.resolve(MapStyle.Satellite, MapBackend.MapLibre))
            assertEquals(MapStyles.url(MapStyle.Streets), MapStyles.url(MapStyle.Satellite))
        }
    }
}
