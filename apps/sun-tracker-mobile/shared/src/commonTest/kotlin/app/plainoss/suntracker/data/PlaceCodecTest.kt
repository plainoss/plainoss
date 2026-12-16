package app.plainoss.suntracker.data

import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaceCodecTest {
    private val munich = Place("Munich", "Marienplatz, Bavaria", GeoPoint(48.1374, 11.5755), "Europe/Berlin")

    @Test
    fun roundTripsPlaces() {
        val sydney = Place("Sydney", "NSW, Australia", GeoPoint(-33.8568, 151.2153), "Australia/Sydney")
        assertEquals(listOf(munich, sydney), PlaceCodec.decodeList(PlaceCodec.encodeList(listOf(munich, sydney))))
    }

    @Test
    fun stripsSeparatorsFromNames() {
        val messy = munich.copy(name = "Odd\tname\nhere", detail = "  spaced  ")
        val decoded = PlaceCodec.decode(PlaceCodec.encode(messy))
        assertEquals("Odd name here", decoded?.name)
        assertEquals("spaced", decoded?.detail)
    }

    @Test
    fun ignoresCorruptRows() {
        assertNull(PlaceCodec.decode("only\tthree\tfields"))
        assertNull(PlaceCodec.decode("A\tB\tnot-a-number\t11.5\tEurope/Berlin"))
        assertNull(PlaceCodec.decode("A\tB\t95\t11.5\tEurope/Berlin"))
        assertNull(PlaceCodec.decode("A\tB\t48\t11.5\t "))
        assertEquals(listOf(munich), PlaceCodec.decodeList("garbage\n${PlaceCodec.encode(munich)}\n"))
        assertEquals(emptyList(), PlaceCodec.decodeList(null))
    }
}
