package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.HeardSound
import kotlin.math.roundToInt

/**
 * What the nursery hears, for parents: YAMNet's 521 AudioSet classes grouped into a few [Heard] categories.
 *
 * Classes are addressed by their index in the model's output (YAMNet's class map; [YamnetLabels] names them, and a
 * test checks every index below against those names).
 * The groups follow the AudioSet ontology:
 *
 * - [Heard.CRYING]: the cry score ([ClassifierScores.cry]: "Crying, sobbing" + "Baby cry, infant cry"), the very
 *   value the crying alert compares with its threshold. It comes first: from [PRESENT] on, the window is "crying"
 *   whatever else scores higher.
 * - [Heard.BABY]: the infant vocalisations that aren't crying: Babbling, Baby laughter, Giggle, Whimper, Wail/moan.
 * - [Heard.TALKING]: Human voice minus the above: Speech (adult, child, conversation, narration, synthesised),
 *   Shout/Bellow/Whoop/Yell/Children shouting/Screaming, Whispering, Laughter (Snicker, Belly laugh, Chuckle), and
 *   Human group actions' Chatter, Crowd and Hubbub.
 * - [Heard.MUSIC]: Singing (Choir … Humming) and the whole Music branch (instruments, genres, moods, Lullaby).
 * - [Heard.BREATHING]: Respiratory sounds: Breathing, Wheeze, Snoring, Gasp, Pant, Snort, Sniff, and Sigh.
 * - [Heard.COUGHING]: Cough, Throat clearing, Sneeze, and Hiccup.
 * - [BACKGROUND] counts as [Heard.QUIET]: what a quiet room always sounds like, so a fan or a white-noise machine
 *   doesn't read as noise all night: Silence, the acoustic-environment classes (Inside small room … Echo), Noise,
 *   Environmental noise, Static, Mains hum, Hum, White and Pink noise, Mechanical fan, Air conditioning, Wind noise
 *   (microphone), Field recording.
 * - [Heard.NOISE]: every other class (doors, animals, vehicles, household sounds, television …).
 *
 * A category's score is its best class's score (each class is its own yes/no). After crying, the best-scoring
 * category wins if it reaches [PRESENT]; otherwise the room is [Heard.QUIET].
 */
object SoundCategories {
    /** YAMNet's output size. */
    const val CLASSES = 521
    const val CRYING_SOBBING = 19
    const val BABY_CRY = 20

    /** A category is heard from this score on. */
    const val PRESENT = 0.2f

    /** The class indices of each category but [Heard.CRYING] (the cry score) and [Heard.NOISE] (everything else). */
    val CLASSES_OF: Map<Heard, IntArray> = mapOf(
        // Babbling, Baby laughter, Giggle, Whimper, Wail/moan.
        Heard.BABY to intArrayOf(4, 14, 15, 21, 22),
        // Speech, Child speech, Conversation, Narration; Speech synthesizer; Shout, Bellow, Whoop, Yell, Children
        // shouting, Screaming, Whispering, Laughter; Snicker, Belly laugh, Chuckle; Chatter, Crowd, Hubbub.
        Heard.TALKING to intArrayOf(0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13, 16, 17, 18, 63, 64, 65),
        // Singing, Choir, Yodeling, Chant, Mantra, Child singing, Synthetic singing, Rapping, Humming;
        // Music (132) through Scary music (276).
        Heard.MUSIC to ((24..32) + (132..276)).toIntArray(),
        // Sigh; Breathing, Wheeze, Snoring, Gasp, Pant, Snort; Sniff.
        Heard.BREATHING to intArrayOf(23, 36, 37, 38, 39, 40, 41, 45),
        // Cough, Throat clearing, Sneeze; Hiccup.
        Heard.COUGHING to intArrayOf(42, 43, 44, 54),
    )

    /**
     * What [app.plainoss.babymonitor.protocol.AlertMode.BABY_SOUNDS] alerts for besides crying: [Heard.BABY]'s infant
     * sounds and a child's voice: Child speech 1, Children shouting 10, Child singing 29, Children playing 66.
     */
    val BABY_SOUNDS: IntArray = CLASSES_OF.getValue(Heard.BABY) + intArrayOf(1, 10, 29, 66)

    /**
     * A quiet room's steady sound: Wind noise (microphone) 279, Mechanical fan 406, Air conditioning 407, Hum 490,
     * Silence 494, Inside small room … Echo 500–506, Noise 507, Environmental noise 508, Static 509, Mains hum 510,
     * White noise 514, Pink noise 515, Field recording 520.
     */
    val BACKGROUND: IntArray = (listOf(279, 406, 407, 490, 494) + (500..510) + listOf(514, 515, 520)).toIntArray()

    /** Every class that isn't [Heard.NOISE]. */
    private val NAMED: Set<Int> =
        CLASSES_OF.values.flatMap { it.toList() }.toSet() + BACKGROUND.toSet() + setOf(CRYING_SOBBING, BABY_CRY)

    /** The classes counted as [Heard.NOISE]. */
    val NOISE: IntArray = (0 until CLASSES).filter { it !in NAMED }.toIntArray()

    /** In this order, so a tie goes to the more specific category. */
    private val CANDIDATES: List<Pair<Heard, IntArray>> = CLASSES_OF.toList() + (Heard.NOISE to NOISE)

    fun of(scores: ClassifierScores): Heard {
        if (scores.cry >= PRESENT) return Heard.CRYING
        var best = Heard.QUIET
        var bestScore = PRESENT
        for ((heard, classes) in CANDIDATES) {
            val s = classes.maxOf { scores.score(it) }
            if (s >= bestScore && (best == Heard.QUIET || s > bestScore)) {
                best = heard
                bestScore = s
            }
        }
        return best
    }

    /** A score as parents see it: in steps of 0.05, so tiny jitter doesn't count as a change. */
    fun roundScore(score: Float): Float = (score.coerceIn(0f, 1f) * 20).roundToInt() / 20f

    /** The [n] best-scoring classes, best first ([roundScore]d; those that round to 0 left out). */
    fun top(scores: ClassifierScores, n: Int = HeardSound.TOP): List<HeardSound> =
        (0 until CLASSES).sortedByDescending { scores.score(it) }.take(n)
            .map { HeardSound(it, roundScore(scores.score(it))) }.filter { it.s > 0f }
}

/**
 * What the nursery reports it hears, steadied for a glance: a sound stays shown for [HOLD_MS] after its last window
 * instead of flickering back to "quiet" in every pause (a new sound replaces it at once). Not thread-safe.
 */
class HeardTracker {
    var heard: Heard = Heard.QUIET
        private set
    /** The latest window's best classes ([SoundCategories.top]); never held. */
    var top: List<HeardSound> = emptyList()
        private set
    private var heardAt = 0L

    fun add(scores: ClassifierScores, nowMs: Long) {
        top = SoundCategories.top(scores)
        val now = scores.heard
        if (now != Heard.QUIET) {
            heard = now
            heardAt = nowMs
        } else if (nowMs - heardAt >= HOLD_MS) {
            heard = Heard.QUIET
        }
    }

    companion object {
        const val HOLD_MS = 3_000L
    }
}
