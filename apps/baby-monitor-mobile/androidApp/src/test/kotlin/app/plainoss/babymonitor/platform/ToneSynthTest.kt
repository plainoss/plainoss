package app.plainoss.babymonitor.platform

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToneSynthTest {
    @Test
    fun alarmsAreAudibleAndDontClip() {
        for (kind in AlarmKind.entries) {
            val pcm = ToneSynth.alarmCycle(kind)
            assertTrue(pcm.size > ToneSynth.SAMPLE_RATE / 2, "$kind too short")
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue(peak in 10_000..32_000, "$kind peak $peak")
            // Ends in silence so the loop has no click.
            assertEquals(0, pcm.takeLast(100).maxOf { abs(it.toInt()) })
        }
    }

    @Test
    fun alarmRampsUp() {
        assertEquals(0.25f, ToneSynth.rampGain(0))
        assertTrue(ToneSynth.rampGain(10_000) in 0.6f..0.65f)
        assertEquals(1f, ToneSynth.rampGain(20_000))
        assertEquals(1f, ToneSynth.rampGain(600_000))
    }
}
