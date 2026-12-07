package app.plainoss.babymonitor.platform

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Synthesised alert sounds: soft bell-like notes (a sine with a little octave and twelfth, quick attack,
 * exponential decay), so they carry through a closed door without the harshness of a buzzer.
 */
object ToneSynth {
    const val SAMPLE_RATE = 44_100

    /** One alarm cycle: a phrase of notes followed by a pause. Played in a loop. */
    fun alarmCycle(kind: AlarmKind): ShortArray = when (kind) {
        // Rising three-note phrase, the most urgent: the link to the nursery is gone.
        AlarmKind.CONNECTION_LOST -> phrase(listOf(784.0, 988.0, 1175.0, 1568.0), noteMs = 170, gapMs = 30, pauseMs = 450)
        AlarmKind.CRY -> phrase(listOf(880.0, 1109.0, 1319.0), noteMs = 260, gapMs = 60, pauseMs = 900)
        AlarmKind.WARNING -> phrase(listOf(1047.0, 784.0), noteMs = 300, gapMs = 80, pauseMs = 1500)
        AlarmKind.TEST -> phrase(listOf(880.0, 1109.0, 1319.0), noteMs = 220, gapMs = 50, pauseMs = 600)
        // Never an alarm (only a chime); if it were looped, it would sound like its chime.
        AlarmKind.CONNECTED -> chime(kind)
    }

    /** A short two-note chime. */
    fun chime(kind: AlarmKind): ShortArray = when (kind) {
        AlarmKind.WARNING -> phrase(listOf(1047.0, 784.0), noteMs = 260, gapMs = 40, pauseMs = 200, decayMs = 220.0)
        AlarmKind.CONNECTED -> phrase(listOf(784.0, 1047.0), noteMs = 200, gapMs = 30, pauseMs = 200, decayMs = 180.0)
        else -> phrase(listOf(1319.0, 1760.0), noteMs = 240, gapMs = 40, pauseMs = 200, decayMs = 220.0)
    }

    /** Alarm loudness after [elapsedMs]: starts gentle and reaches full volume after [rampMs]. */
    fun rampGain(elapsedMs: Long, rampMs: Long = 20_000, start: Float = 0.25f): Float =
        start + (1f - start) * min(1f, elapsedMs.toFloat() / rampMs)

    fun phrase(
        freqs: List<Double>,
        noteMs: Int,
        gapMs: Int,
        pauseMs: Int,
        decayMs: Double = noteMs * 0.6,
        amplitude: Double = 0.8,
    ): ShortArray {
        val noteLen = SAMPLE_RATE * noteMs / 1000
        val gapLen = SAMPLE_RATE * gapMs / 1000
        val total = freqs.size * (noteLen + gapLen) + SAMPLE_RATE * pauseMs / 1000
        val out = ShortArray(total)
        val attack = SAMPLE_RATE * 0.006
        val release = SAMPLE_RATE * 0.012
        freqs.forEachIndexed { n, f ->
            val offset = n * (noteLen + gapLen)
            for (i in 0 until noteLen) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = min(1.0, i / attack) * min(1.0, (noteLen - i) / release) * exp(-t * 1000 / decayMs)
                val v = sin(2 * PI * f * t) + 0.3 * sin(2 * PI * 2 * f * t) + 0.12 * sin(2 * PI * 3 * f * t)
                out[offset + i] = (v / 1.42 * env * amplitude * Short.MAX_VALUE).toInt().toShort()
            }
        }
        return out
    }
}
