package app.plainoss.tuner.audio

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.Foundation.NSError
import platform.Foundation.NSLock

/**
 * Plays reference tones through an [AVAudioPlayerNode] on its own engine; the mixer converts
 * the mono buffer to the output's format. A new tone replaces the one playing. If audio output
 * is unavailable the tone is skipped, like on Android.
 */
@OptIn(ExperimentalForeignApi::class)
class IosTonePlayer(override val sampleRate: Int = 48000) : TonePlayer {
    private val lock = NSLock()
    private val format = AVAudioFormat(standardFormatWithSampleRate = sampleRate.toDouble(), channels = 1u)
    private var engine: AVAudioEngine? = null
    private var player: AVAudioPlayerNode? = null

    override fun play(samples: FloatArray) = locked {
        player?.stop()
        if (samples.isEmpty()) return@locked
        val node = runCatching { ready() }.getOrNull() ?: return@locked
        val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = samples.size.toUInt()) ?: return@locked
        buffer.frameLength = samples.size.toUInt()
        val out = buffer.floatChannelData?.get(0) ?: return@locked
        for (i in samples.indices) out[i] = samples[i]
        node.scheduleBuffer(buffer, completionHandler = null)
        node.play()
    }

    override fun stop() = locked {
        player?.stop()
        engine?.stop()
    }

    /** Starts the engine on first use, and again after the system stopped it (route change). */
    private fun ready(): AVAudioPlayerNode {
        AudioSession.activate()
        val e = engine ?: AVAudioEngine().also { e ->
            val node = AVAudioPlayerNode()
            e.attachNode(node)
            e.connect(node, to = e.mainMixerNode, format = format)
            e.prepare()
            engine = e
            player = node
        }
        if (!e.running) memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            check(e.startAndReturnError(error.ptr)) { "Audio output unavailable" }
        }
        return player!!
    }

    private inline fun locked(block: () -> Unit) {
        lock.lock()
        try {
            block()
        } finally {
            lock.unlock()
        }
    }
}
