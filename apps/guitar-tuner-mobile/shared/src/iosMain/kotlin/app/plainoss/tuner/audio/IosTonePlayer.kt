package app.plainoss.tuner.audio

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
import platform.Foundation.NSError
import platform.Foundation.NSLock
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol

/**
 * Plays reference tones through an [AVAudioPlayerNode] on its own engine; the mixer converts
 * the mono buffer to the output's format. Uses `.playback` audio session when the microphone is
 * idle and safely resets on media services reset or engine configuration changes.
 */
@OptIn(ExperimentalForeignApi::class)
class IosTonePlayer(override val sampleRate: Int = 48000) : TonePlayer {
    private val lock = NSLock()
    private val format = AVAudioFormat(standardFormatWithSampleRate = sampleRate.toDouble(), channels = 1u)
    private var engine: AVAudioEngine? = null
    private var player: AVAudioPlayerNode? = null
    private var observers: List<NSObjectProtocol> = emptyList()

    override fun play(samples: FloatArray) = locked {
        if (samples.isEmpty()) {
            player?.stop()
            return@locked
        }
        val node = runCatching { ready() }.getOrNull() ?: return@locked
        node.stop()
        val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = samples.size.toUInt()) ?: return@locked
        buffer.frameLength = samples.size.toUInt()
        val out = buffer.floatChannelData?.get(0) ?: return@locked
        for (i in samples.indices) out[i] = samples[i]
        if (engine?.running == true) {
            node.scheduleBuffer(buffer, completionHandler = null)
            node.play()
        }
    }

    override fun stop() = locked {
        player?.stop()
        if (engine?.running == true) {
            engine?.stop()
        }
    }

    /** Starts the engine on first use, and rebuilds cleanly after route changes or media reset. */
    private fun ready(): AVAudioPlayerNode {
        AudioSession.activateForPlayback()
        val existing = engine
        val e = if (existing != null) {
            existing
        } else {
            val newEngine = AVAudioEngine()
            val node = AVAudioPlayerNode()
            newEngine.attachNode(node)
            newEngine.connect(node, to = newEngine.mainMixerNode, format = format)
            installObservers(newEngine)
            newEngine.prepare()
            engine = newEngine
            player = node
            newEngine
        }
        val outFormat = e.outputNode.outputFormatForBus(0u)
        check(outFormat.sampleRate > 0.0 && outFormat.channelCount > 0u) { "Audio output unavailable" }
        if (!e.running) memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            check(e.startAndReturnError(error.ptr)) {
                "Audio output unavailable: ${error.value?.localizedDescription}"
            }
        }
        return checkNotNull(player)
    }

    private fun installObservers(targetEngine: AVAudioEngine) {
        val center = NSNotificationCenter.defaultCenter
        observers.forEach { center.removeObserver(it) }
        observers = listOf(
            center.addObserverForName(AVAudioEngineConfigurationChangeNotification, targetEngine, null) { _ ->
                locked {
                    if (engine === targetEngine) {
                        engine = null
                        player = null
                    }
                }
            },
            center.addObserverForName(AVAudioSessionMediaServicesWereResetNotification, null, null) { _ ->
                locked {
                    engine = null
                    player = null
                }
            },
        )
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
