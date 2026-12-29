package app.plainoss.speedometer.trip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripCodecTest {
    private val trip = TripSummary(
        startEpochMs = 1_764_590_400_000,
        endEpochMs = 1_764_594_000_000,
        durationMs = 3_540_000,
        movingMs = 3_000_000,
        distanceM = 41_234.56,
        maxMps = 33.33,
        maxAtOffsetMs = 1_800_000,
        altMinM = 512.3,
        altMaxM = 618.0,
        limitMps = 13.89,
        series = listOf(
            SeriesPoint(0, 0.0, 1.2, 0.85),
            SeriesPoint(6_000, 1.1, 2.1, 1.8),
            SeriesPoint(18_000, 20.0, 33.33, 25.5),
        ),
        overLimit = listOf(OverLimitSegment(1_200_000, 1_260_000), OverLimitSegment(2_000_000, 2_000_500)),
    )

    @Test
    fun roundTrips() {
        val text = TripCodec.encode(trip)
        assertTrue(text.startsWith("speedometer-trip 1\n"))
        assertEquals(trip, TripCodec.decode(text))
    }

    @Test
    fun roundTripsOptionalFieldsAbsent() {
        val bare = trip.copy(maxAtOffsetMs = null, altMinM = null, altMaxM = null, limitMps = null, series = emptyList(), overLimit = emptyList())
        assertEquals(bare, TripCodec.decode(TripCodec.encode(bare)))
    }

    @Test
    fun quantizesToCentimetres() {
        val noisy = trip.copy(distanceM = 1_000.123456, series = listOf(SeriesPoint(0, 1.23456, 9.87654, 5.55555, count = 7)))
        val decoded = assertNotNull(TripCodec.decode(TripCodec.encode(noisy)))
        assertEquals(1_000.12, decoded.distanceM)
        assertEquals(SeriesPoint(0, 1.23, 9.88, 5.56), decoded.series.single())
        assertEquals(TripCodec.encode(decoded), TripCodec.encode(TripCodec.decode(TripCodec.encode(decoded))!!))
    }

    @Test
    fun storesNoCoordinates() {
        val keys = TripCodec.encode(trip).lines().drop(1).filter { it.isNotEmpty() }.map { it.substringBefore('=') }.toSet()
        assertEquals(
            setOf("start", "end", "duration", "moving", "distance", "max", "maxAt", "altMin", "altMax", "limit", "series", "over"),
            keys,
        )
    }

    @Test
    fun toleratesFutureVersions() {
        val future = """
            speedometer-trip 2
            start=1764590400000
            end=1764594000000
            weather=sunny
            duration=3540000
            moving=3000000
            distance=41234.56
            max=33.33
            series=0:0:120:85:1:extra,6000:110:210:180:4:more
            over=1200000-1260000
            vehicle=bike
        """.trimIndent()
        val decoded = assertNotNull(TripCodec.decode(future))
        assertEquals(41_234.56, decoded.distanceM)
        assertEquals(listOf(SeriesPoint(0, 0.0, 1.2, 0.85), SeriesPoint(6_000, 1.1, 2.1, 1.8)), decoded.series)
        assertEquals(listOf(OverLimitSegment(1_200_000, 1_260_000)), decoded.overLimit)
        assertNull(decoded.limitMps)
    }

    @Test
    fun rejectsCorruptFiles() {
        val good = TripCodec.encode(trip)
        assertNull(TripCodec.decode(null))
        assertNull(TripCodec.decode(""))
        assertNull(TripCodec.decode(good.replace("speedometer-trip", "other-format")))
        assertNull(TripCodec.decode(good.replace("speedometer-trip 1", "speedometer-trip x")))
        assertNull(TripCodec.decode(good.lines().filterNot { it.startsWith("distance=") }.joinToString("\n")))
        assertNull(TripCodec.decode(good.replace("moving=3000000", "moving=-5")))
        assertNull(TripCodec.decode(good.replace("end=1764594000000", "end=1")))
    }

    @Test
    fun dropsDamagedSeriesButKeepsTheTrip() {
        val text = TripCodec.encode(trip)
            .replace(Regex("series=.*"), "series=0:0:120:85,oops,6000:1:2:3")
            .replace(Regex("over=.*"), "over=5-1,10-20,bad")
        val decoded = assertNotNull(TripCodec.decode(text))
        assertEquals(emptyList(), decoded.series)
        assertEquals(listOf(OverLimitSegment(10, 20)), decoded.overLimit)
        assertEquals(trip.distanceM, decoded.distanceM)
    }

    @Test
    fun derivedValues() {
        assertEquals(41_234.56 / 3_000.0, trip.avgMps!!, 1e-9)
        assertEquals(3_600_000L, trip.spanMs)
        assertEquals(60_500L, trip.overLimitMs)
        assertNull(trip.copy(movingMs = 0).avgMps)
        assertTrue(trip.copy(distanceM = 20.0).isTrivial)
    }
}
