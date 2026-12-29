package app.plainoss.speedometer.trip

import app.plainoss.speedometer.SeededRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeedSeriesTest {
    @Test
    fun twoHourTripKeepsItsPeakWithinSixHundredPoints() {
        val rng = SeededRandom(11)
        var s = SpeedSeries.trip(startMs = 50_000)
        var sum = 0.0
        for (i in 0 until 7_200) {
            val v = if (i == 4_321) 41.7 else 20.0 + rng.jitter(3.0)
            sum += v
            s = s.add(50_000 + i * 1000L, v)
        }
        assertTrue(s.points.size <= SpeedSeries.TRIP_MAX_POINTS, "${s.points.size}")
        assertTrue(s.points.size >= SpeedSeries.TRIP_MAX_POINTS / 2, "not over-coarsened: ${s.points.size}")
        assertEquals(41.7, s.peakMps)
        assertEquals(7_200, s.points.sumOf { it.count })
        val mean = s.points.sumOf { it.meanMps * it.count } / 7_200
        assertEquals(sum / 7_200, mean, 1e-9)
        // Buckets are aligned and ordered.
        assertTrue(s.points.zipWithNext().all { (a, b) -> b.offsetMs > a.offsetMs && b.offsetMs % s.bucketMs == 0L })
        val peak = s.points.first { it.maxMps == 41.7 }
        assertTrue(4_321_000L in peak.offsetMs until peak.offsetMs + s.bucketMs)
    }

    @Test
    fun recentKeepsNinetySeconds() {
        var s = SpeedSeries.recent()
        for (i in 0..300) s = s.add(1_000_000 + i * 1000L, i.toDouble())
        assertTrue(s.points.size in 90..91, "${s.points.size}")
        assertEquals(1_000L, s.bucketMs)
        assertEquals(1_300_000L, s.points.last().offsetMs)
        assertTrue(s.points.first().offsetMs >= 1_300_000L - SpeedSeries.RECENT_WINDOW_MS)
    }

    @Test
    fun samplesInOneBucketMerge() {
        val s = SpeedSeries.trip(0).add(100, 10.0).add(600, 20.0).add(1_200, 5.0)
        assertEquals(2, s.points.size)
        assertEquals(SeriesPoint(0, 10.0, 20.0, 15.0, 2), s.points[0])
    }

    @Test
    fun ignoresOutOfOrderAndInvalidSamples() {
        val s = SpeedSeries.trip(10_000).add(15_000, 3.0)
        assertEquals(s, s.add(12_000, 9.0))
        assertEquals(s, s.add(5_000, 9.0))
        assertEquals(s, s.add(16_000, Double.NaN))
    }

    @Test
    fun downsampleKeepsPeak() {
        val points = (0 until 5_000).map { i -> val v = if (i == 1_234) 55.0 else 10.0; SeriesPoint(i * 1000L, v, v, v) }
        val out = SpeedSeries.downsample(points, 300)
        assertTrue(out.size <= 300)
        assertEquals(55.0, out.maxOf { it.maxMps })
        assertEquals(10.0, out.minOf { it.minMps })
        assertEquals(points, SpeedSeries.downsample(points, 5_000))
    }
}
