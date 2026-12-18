package app.plainoss.tuner.music

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Twelve-tone equal temperament relative to a reference A4 (MIDI note 69). */
object Pitches {
    const val A4_MIDI = 69
    const val DEFAULT_A4 = 440.0
    const val MIN_A4 = 415
    const val MAX_A4 = 466

    /** Frequency of a (possibly fractional) MIDI note number. */
    fun hz(midi: Double, a4: Double = DEFAULT_A4): Double = a4 * 2.0.pow((midi - A4_MIDI) / 12.0)

    fun hz(midi: Int, a4: Double = DEFAULT_A4): Double = hz(midi.toDouble(), a4)

    /** Fractional MIDI note number of a frequency. */
    fun midi(hz: Double, a4: Double = DEFAULT_A4): Double = A4_MIDI + 12.0 * log2(hz / a4)

    /** Signed distance in cents from [targetHz] to [hz]; positive means sharp. */
    fun cents(hz: Double, targetHz: Double): Double = 1200.0 * log2(hz / targetHz)

    /** The nearest equal-tempered note to [hz]. */
    fun nearest(hz: Double, a4: Double = DEFAULT_A4): Int = midi(hz, a4).roundToInt()
}

/** Letter (0..11 as pitch class) and octave of a MIDI note, e.g. 40 → E2. */
data class NoteName(val pitchClass: Int, val octave: Int) {
    val isSharp: Boolean get() = pitchClass in SHARPS

    companion object {
        private val SHARPS = setOf(1, 3, 6, 8, 10)

        fun of(midi: Int): NoteName = NoteName(((midi % 12) + 12) % 12, midi.floorDiv(12) - 1)
    }
}

/** How note letters are written. German uses H for B and B for B♭; solfège uses Do Re Mi. */
enum class NoteNaming {
    English, German, Solfege;

    fun letter(pitchClass: Int): String = when (this) {
        English -> ENGLISH[pitchClass]
        German -> GERMAN[pitchClass]
        Solfege -> SOLFEGE[pitchClass]
    }

    fun name(midi: Int): String = NoteName.of(midi).let { letter(it.pitchClass) + it.octave }

    private companion object {
        val ENGLISH = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
        val GERMAN = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "B", "H")
        val SOLFEGE = listOf("Do", "Do♯", "Re", "Re♯", "Mi", "Fa", "Fa♯", "Sol", "Sol♯", "La", "La♯", "Si")
    }
}
