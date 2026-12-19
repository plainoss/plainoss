package app.plainoss.tuner.audio

import kotlinx.coroutines.flow.Flow

/**
 * Microphone input as mono float samples in -1..1. Each platform implements it (Android
 * AudioRecord, iOS AVAudioEngine). Collecting [samples] starts capture; cancelling stops it.
 */
interface AudioInput {
    val sampleRate: Int

    /** Chunks of samples, each roughly [chunkSize] long. Errors end the flow with an exception. */
    fun samples(chunkSize: Int): Flow<FloatArray>
}

/** Plays a short buffer of mono float samples (reference tones). */
interface TonePlayer {
    val sampleRate: Int

    /** Plays [samples], replacing anything still playing. */
    fun play(samples: FloatArray)

    fun stop()
}
