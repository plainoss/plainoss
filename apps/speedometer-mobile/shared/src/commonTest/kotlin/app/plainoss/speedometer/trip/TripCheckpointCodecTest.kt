package app.plainoss.speedometer.trip

import app.plainoss.speedometer.core.TripStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripCheckpointCodecTest {
    private val checkpoint = TripCheckpoint(
        paused = false,
        startEpochMs = 1_764_590_400_000,
        savedAtEpochMs = 1_764_592_200_000,
        spanMs = 1_800_000,
        stats = TripStats(
            distanceM = 20_512.3,
            movingMs = 1_500_000,
            elapsedMs = 1_790_000,
            maxMps = 31.2,
            maxAtOffsetMs = 900_000,
            altMinM = 512.3,
            altMaxM = 618.0,
        ),
        bucketMs = 3_000,
        series = listOf(
            SeriesPoint(0, 0.0, 1.2, 0.85, count = 3),
            SeriesPoint(3_000, 1.1, 2.1, 1.8, count = 2),
            SeriesPoint(9_000, 20.0, 31.2, 25.5, count = 1),
        ),
        overLimit = listOf(OverLimitSegment(1_200_000, 1_260_000)),
    )

    @Test
    fun roundTripsWithSampleCounts() {
        val text = TripCheckpointCodec.encode(checkpoint)
        assertTrue(text.startsWith("speedometer-active-trip 1\n"))
        assertEquals(checkpoint, TripCheckpointCodec.decode(text))
        val paused = checkpoint.copy(paused = true)
        assertEquals(paused, TripCheckpointCodec.decode(TripCheckpointCodec.encode(paused)))
    }

    @Test
    fun roundTripsOptionalFieldsAbsent() {
        val bare = checkpoint.copy(
            stats = TripStats(distanceM = 0.0, movingMs = 0, elapsedMs = 2_000),
            series = emptyList(),
            overLimit = emptyList(),
        )
        assertEquals(bare, TripCheckpointCodec.decode(TripCheckpointCodec.encode(bare)))
    }

    @Test
    fun storesNoCoordinates() {
        val keys = TripCheckpointCodec.encode(checkpoint).lines().drop(1).filter { it.isNotEmpty() }.map { it.substringBefore('=') }.toSet()
        assertEquals(
            setOf("status", "start", "saved", "span", "elapsed", "moving", "distance", "max", "maxAt", "altMin", "altMax", "bucket", "series", "over"),
            keys,
        )
    }

    @Test
    fun toleratesFutureVersionsAndMissingOptionalKeys() {
        val future = """
            speedometer-active-trip 3
            status=recording
            start=1764590400000
            saved=1764592200000
            span=1800000
            gear=4
            elapsed=1790000
            moving=1500000
            distance=20512.30
            series=0:0:120:85:3:x,3000:110:210:180,6000:1:2:3:oops
            over=1200000-1260000
        """.trimIndent()
        val decoded = assertNotNull(TripCheckpointCodec.decode(future))
        assertEquals(1_000L, decoded.bucketMs, "missing bucket falls back to one second")
        assertEquals(0.0, decoded.stats.maxMps)
        assertEquals(
            listOf(SeriesPoint(0, 0.0, 1.2, 0.85, 3), SeriesPoint(3_000, 1.1, 2.1, 1.8, 1), SeriesPoint(9_000, 0.01, 0.02, 0.03, 1)),
            decoded.series,
        )
        assertFalse(decoded.paused)
    }

    @Test
    fun rejectsCorruptText() {
        val good = TripCheckpointCodec.encode(checkpoint)
        assertNull(TripCheckpointCodec.decode(null))
        assertNull(TripCheckpointCodec.decode(""))
        assertNull(TripCheckpointCodec.decode(TripCodec.encode(checkpoint.summary(null))), "a saved trip is not a checkpoint")
        assertNull(TripCheckpointCodec.decode(good.replace("speedometer-active-trip 1", "speedometer-active-trip one")))
        assertNull(TripCheckpointCodec.decode(good.lines().filterNot { it.startsWith("span=") }.joinToString("\n")))
        assertNull(TripCheckpointCodec.decode(good.replace("elapsed=1790000", "elapsed=-1")))
        assertNull(TripCheckpointCodec.decode(good.replace("distance=20512.30", "distance=NaN")))
        // A half-written series is dropped, the totals survive.
        val torn = assertNotNull(TripCheckpointCodec.decode(good.replace(Regex("series=.*"), "series=0:0:120:85:3,30")))
        assertEquals(emptyList(), torn.series)
        assertEquals(checkpoint.stats, torn.stats)
    }

    @Test
    fun resumableForTwoHours() {
        val saved = checkpoint.savedAtEpochMs
        assertTrue(checkpoint.resumable(saved))
        assertTrue(checkpoint.resumable(saved - 60_000), "a clock set back still resumes")
        assertTrue(checkpoint.resumable(saved + TripCheckpoint.RESUME_WINDOW_MS - 1))
        assertFalse(checkpoint.resumable(saved + TripCheckpoint.RESUME_WINDOW_MS))
    }

    @Test
    fun summaryEndsAtTheCheckpoint() {
        val summary = checkpoint.summary(limitMps = 13.89)
        assertEquals(checkpoint.startEpochMs, summary.startEpochMs)
        assertEquals(checkpoint.startEpochMs + 1_800_000, summary.endEpochMs)
        assertEquals(1_790_000L, summary.durationMs)
        assertEquals(1_500_000L, summary.movingMs)
        assertEquals(20_512.3, summary.distanceM)
        assertEquals(31.2, summary.maxMps)
        assertEquals(900_000L, summary.maxAtOffsetMs)
        assertEquals(13.89, summary.limitMps)
        assertEquals(checkpoint.series, summary.series)
        assertEquals(checkpoint.overLimit, summary.overLimit)
    }
}
