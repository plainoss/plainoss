package app.plainoss.babymonitor.noise

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HowlDetectorTest {
    private val rate = HowlDetector.SAMPLE_RATE

    private fun howls(pcm: ShortArray): List<Howl> {
        val found = mutableListOf<Howl>()
        val d = HowlDetector()
        var i = 0
        while (i < pcm.size) { val n = minOf(320, pcm.size - i); d.process(pcm.copyOfRange(i, i + n), n) { found += it }; i += n }
        return found
    }

    /** A tone at [hz] whose level goes from [fromDbfs] by [dbPerS], over room noise. */
    private fun tone(hz: Double, seconds: Double, fromDbfs: Double, dbPerS: Double, harmonics: Int = 1): ShortArray {
        val r = Random(1)
        return ShortArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            val a = 10.0.pow((fromDbfs + dbPerS * t).coerceAtMost(-6.0) / 20) * 32767
            var v = 0.0
            for (h in 1..harmonics) v += sin(2 * PI * hz * h * t) / h
            (a * v + (r.nextFloat() * 2 - 1) * 30).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    @Test
    fun aGrowingToneIsAHowlWithinASecond() {
        val found = howls(tone(1375.0, 3.0, fromDbfs = -45.0, dbPerS = 12.0))
        assertTrue(found.isNotEmpty())
        assertEquals(1375f, found.first().hz, 16f)
        assertTrue(found.first().atMs <= 1_000, "found at ${found.first().atMs} ms")
    }

    @Test
    fun aSteadyPureToneCountsByDesign() {
        val found = howls(tone(1000.0, 2.0, fromDbfs = -20.0, dbPerS = 0.0))
        assertTrue(found.isNotEmpty())
        assertTrue(found.first().heldMs >= HowlDetector.STEADY_MS)
    }

    @Test
    fun aHarmonicVoiceIsNotAHowl() {
        assertTrue(howls(tone(420.0, 3.0, fromDbfs = -40.0, dbPerS = 10.0, harmonics = 6)).isEmpty())
    }

    @Test
    fun repeatsWhileItLastsAndSilenceIsQuiet() {
        assertEquals(3, howls(tone(2000.0, 3.2, fromDbfs = -20.0, dbPerS = 0.0)).size, "at 1, 2 and 3 s")
        assertTrue(howls(ShortArray(rate * 3)).isEmpty())
    }
}
