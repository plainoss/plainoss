package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.protocol.Heard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundCategoriesTest {
    private val labels: List<String> = YamnetLabels.NAMES

    private fun index(name: String) = labels.indexOf(name).also { check(it >= 0) { "no class $name" } }

    /** A window that scores [classes] (by name) and nothing else. */
    private fun window(vararg classes: Pair<String, Float>) =
        ClassifierScores(FloatArray(SoundCategories.CLASSES).also { s -> classes.forEach { (name, v) -> s[index(name)] = v } })

    @Test
    fun theIndicesNameTheClassesTheMappingMeans() {
        assertEquals(SoundCategories.CLASSES, labels.size)
        assertEquals("Crying, sobbing", labels[SoundCategories.CRYING_SOBBING])
        assertEquals("Baby cry, infant cry", labels[SoundCategories.BABY_CRY])
        fun names(heard: Heard) = SoundCategories.CLASSES_OF.getValue(heard).map { labels[it] }
        assertEquals(listOf("Babbling", "Baby laughter", "Giggle", "Whimper", "Wail, moan"), names(Heard.BABY))
        assertEquals(
            listOf(
                "Speech", "Child speech, kid speaking", "Conversation", "Narration, monologue", "Speech synthesizer",
                "Shout", "Bellow", "Whoop", "Yell", "Children shouting", "Screaming", "Whispering", "Laughter",
                "Snicker", "Belly laugh", "Chuckle, chortle", "Chatter", "Crowd", "Hubbub, speech noise, speech babble",
            ),
            names(Heard.TALKING),
        )
        val music = names(Heard.MUSIC)
        assertEquals(listOf("Singing", "Choir", "Yodeling", "Chant", "Mantra", "Child singing", "Synthetic singing", "Rapping", "Humming"), music.take(9))
        assertEquals("Music", music[9])
        assertEquals("Scary music", music.last())
        assertTrue("Lullaby" in music && "Piano" in music && "Wind chime" in music)
        assertEquals(listOf("Sigh", "Breathing", "Wheeze", "Snoring", "Gasp", "Pant", "Snort", "Sniff"), names(Heard.BREATHING))
        assertEquals(listOf("Cough", "Throat clearing", "Sneeze", "Hiccup"), names(Heard.COUGHING))
        assertEquals(
            listOf(
                "Wind noise (microphone)", "Mechanical fan", "Air conditioning", "Hum", "Silence", "Inside, small room",
                "Inside, large room or hall", "Inside, public space", "Outside, urban or manmade", "Outside, rural or natural",
                "Reverberation", "Echo", "Noise", "Environmental noise", "Static", "Mains hum", "White noise", "Pink noise",
                "Field recording",
            ),
            SoundCategories.BACKGROUND.map { labels[it] },
        )
        val noise = SoundCategories.NOISE.map { labels[it] }
        assertTrue("Door" in noise && "Dog" in noise && "Vacuum cleaner" in noise && "Television" in noise)
        // Every class belongs to exactly one place.
        val all = SoundCategories.CLASSES_OF.values.flatMap { it.toList() } + SoundCategories.BACKGROUND.toList() +
            SoundCategories.NOISE.toList() + listOf(SoundCategories.CRYING_SOBBING, SoundCategories.BABY_CRY)
        assertEquals((0 until SoundCategories.CLASSES).toList(), all.sorted())
    }

    @Test
    fun syntheticWindowsMapToTheirCategory() {
        assertEquals(Heard.QUIET, window().heard, "nothing scores")
        assertEquals(Heard.QUIET, window("Silence" to 0.9f, "Inside, small room" to 0.4f).heard)
        assertEquals(Heard.QUIET, window("White noise" to 0.8f, "Mechanical fan" to 0.5f).heard, "a white-noise machine is a quiet room")
        assertEquals(Heard.QUIET, window("Speech" to 0.15f, "Dog" to 0.1f).heard, "below 0.2 nothing counts")
        assertEquals(Heard.TALKING, window("Speech" to 0.8f, "Inside, small room" to 0.3f).heard)
        assertEquals(Heard.TALKING, window("Whispering" to 0.3f).heard)
        assertEquals(Heard.BABY, window("Babbling" to 0.6f, "Speech" to 0.4f).heard)
        assertEquals(Heard.BABY, window("Baby laughter" to 0.5f).heard)
        assertEquals(Heard.MUSIC, window("Lullaby" to 0.3f, "Music" to 0.7f, "Speech" to 0.2f).heard)
        assertEquals(Heard.MUSIC, window("Singing" to 0.5f).heard)
        assertEquals(Heard.BREATHING, window("Snoring" to 0.4f, "Silence" to 0.6f).heard)
        assertEquals(Heard.COUGHING, window("Cough" to 0.7f, "Speech" to 0.3f).heard)
        assertEquals(Heard.NOISE, window("Door" to 0.5f, "Speech" to 0.2f).heard)
        assertEquals(Heard.NOISE, window("Vacuum cleaner" to 0.9f).heard)
    }

    @Test
    fun cryingComesFirstFromTheLowestAlertLine() {
        val cry = window("Baby cry, infant cry" to 0.15f, "Crying, sobbing" to 0.1f, "Speech" to 0.8f)
        assertEquals(0.25f, cry.cry, 1e-6f, "both crying classes add up")
        assertEquals(Heard.CRYING, cry.heard, "a cry score that reaches the most sensitive line is crying, whatever else scores")
        assertEquals(Heard.TALKING, window("Baby cry, infant cry" to 0.15f, "Speech" to 0.8f).heard)
        assertEquals(1f, window("Baby cry, infant cry" to 0.9f, "Crying, sobbing" to 0.8f).cry, "capped at 1")
        assertEquals(0f, ClassifierScores(FloatArray(3)).cry, "a short vector reads as zeros")
    }

    @Test
    fun theCryScoreIsRoundedToSteps() {
        assertEquals(0.3f, SoundCategories.roundScore(0.31f), 1e-6f)
        assertEquals(0.35f, SoundCategories.roundScore(0.33f), 1e-6f)
        assertEquals(0f, SoundCategories.roundScore(0.02f), 1e-6f)
        assertEquals(1f, SoundCategories.roundScore(1.4f), 1e-6f)
    }

    @Test
    fun aHeardSoundStaysShownThroughShortPauses() {
        val t = HeardTracker()
        t.add(window("Speech" to 0.8f), 0)
        assertEquals(Heard.TALKING, t.heard)
        t.add(window(), 1_000)
        t.add(window(), 2_000)
        assertEquals(Heard.TALKING, t.heard, "a pause in speech")
        t.add(window(), 3_000)
        assertEquals(Heard.QUIET, t.heard, "three seconds of nothing")
        t.add(window("Cough" to 0.6f), 4_000)
        t.add(window("Baby cry, infant cry" to 0.45f), 5_000)
        assertEquals(Heard.CRYING, t.heard, "a new sound replaces the last at once")
        t.add(window(), 6_000)
        assertEquals(Heard.CRYING, t.heard)
    }
}
