package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.data.MapStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class MapStylesTest {
    @Test
    fun streetsIsTheReadableDefault() {
        assertEquals(MapStyle.Streets, MapStyle.Default)
        assertEquals(MapStyle.Dark, MapStyle.fromName("Dark"))
        assertEquals(null, MapStyle.fromName("Unknown"))
    }

    @Test
    fun offersStreetsDarkAndSatellite() {
        assertEquals(listOf(MapStyle.Streets, MapStyle.Dark, MapStyle.Satellite), MapStyles.available)
        assertEquals(MapStyle.Satellite, MapStyles.resolve(MapStyle.Satellite))
    }

    @Test
    fun retiredOrMissingChoicesFallBackToStreets() {
        // "Light" was a MapLibre-only style; a saved "Light" now reads back as null.
        assertEquals(MapStyle.Streets, MapStyles.resolve(MapStyle.fromName("Light")))
        assertEquals(MapStyle.Streets, MapStyles.resolve(null))
    }
}
