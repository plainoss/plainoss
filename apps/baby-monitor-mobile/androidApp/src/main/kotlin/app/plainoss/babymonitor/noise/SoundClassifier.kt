package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.protocol.Heard

/**
 * The on-device sound classifier that hears crying and other baby sounds: YAMNet (LiteRT on Android, TensorFlow Lite C on iOS).
 * The platform buffers the nursery PCM itself and classifies twice a second (overlapping 0.975 s windows), off the audio thread.
 */
interface SoundClassifier {
    /** Loads the model; [onScores] then gets one result per classified window, on the classifier's thread. False if it can't run. */
    fun start(onScores: (ClassifierScores) -> Unit): Boolean

    /** The nursery microphone: 16 kHz mono 16-bit PCM, called from the audio thread (copy, don't block). */
    fun feed(pcm: ShortArray, count: Int)

    fun stop()
}

/**
 * One classified window: YAMNet's scores for its [SoundCategories.CLASSES] AudioSet classes (0–1 each, independent
 * sigmoids), in the model's output order. A shorter array reads as zeros for the missing classes.
 */
class ClassifierScores(val scores: FloatArray) {
    /** What [AlertDetector] listens for in crying: YAMNet's two crying classes added, as babies' cries often score on both. */
    val cry: Float = (score(SoundCategories.BABY_CRY) + score(SoundCategories.CRYING_SOBBING)).coerceAtMost(1f)

    /** The baby's or a child's other sounds ([SoundCategories.BABY_SOUNDS]): the best of them. */
    val baby: Float = SoundCategories.BABY_SOUNDS.maxOf { score(it) }

    /** What the window sounds like, for parents. */
    val heard: Heard get() = SoundCategories.of(this)

    fun score(index: Int): Float = scores.getOrElse(index) { 0f }

    override fun toString(): String = "ClassifierScores(cry=$cry, heard=$heard)"
}
