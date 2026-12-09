package app.plainoss.tuner.audio

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.Foundation.NSError
import platform.Foundation.NSLock
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import kotlin.concurrent.Volatile

/**
 * Microphone via an [AVAudioEngine] input tap, as mono float samples (the first channel).
 * The tap delivers whatever buffer size the system picks; samples are re-cut into chunks of the
 * requested size, in order and without gaps. A route change ends the flow with an error, which
 * the controller answers with one quiet restart; an interruption (a call, Siri) pauses capture
 * and resumes when the interruption ends.
 */
@OptIn(ExperimentalForeignApi::class)
class IosAudioInput : AudioInput {
    /** The input's real rate, known once capture starts; read by the tracker on the first chunk. */
    @Volatile
    override var sampleRate: Int = 48000
        private set

    override fun samples(chunkSize: Int): Flow<FloatArray> = callbackFlow {
        AudioSession.activate()
        val engine = AVAudioEngine()
        val input = engine.inputNode
        val format = input.outputFormatForBus(0u)
        check(format.sampleRate > 0.0 && format.channelCount > 0u) { "Microphone unavailable" }
        sampleRate = format.sampleRate.toInt()

        var chunk = FloatArray(chunkSize)
        var filled = 0
        input.installTapOnBus(0u, bufferSize = 4096u, format = format) { buffer, _ ->
            val data = buffer?.floatChannelData?.get(0) ?: return@installTapOnBus
            val frames = buffer.frameLength.toInt()
            var i = 0
            while (i < frames) {
                val n = minOf(chunkSize - filled, frames - i)
                for (k in 0 until n) chunk[filled + k] = data[i + k]
                filled += n
                i += n
                if (filled == chunkSize) {
                    // A consumer far behind loses chunks rather than stalling the audio thread.
                    trySend(chunk)
                    chunk = FloatArray(chunkSize)
                    filled = 0
                }
            }
        }

        val lock = NSLock()
        var closed = false
        var interrupted = false
        var routeChangedDuringInterruption = false
        fun locked(block: () -> Unit) {
            lock.lock()
            try {
                block()
            } finally {
                lock.unlock()
            }
        }

        val center = NSNotificationCenter.defaultCenter
        val observers = listOf(
            center.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, null) { _ ->
                var closeNow = false
                locked {
                    if (closed) return@locked
                    if (interrupted) routeChangedDuringInterruption = true
                    else closeNow = true
                }
                if (closeNow) close(IllegalStateException("Audio route changed"))
            },
            center.addObserverForName(AVAudioSessionInterruptionNotification, AVAudioSession.sharedInstance(), null) { note ->
                val type = (note?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
                when (type) {
                    AVAudioSessionInterruptionTypeBegan -> locked {
                        if (!closed) {
                            interrupted = true
                            engine.pause()
                        }
                    }
                    AVAudioSessionInterruptionTypeEnded -> {
                        var errorCause: Throwable? = null
                        locked {
                            if (closed) return@locked
                            interrupted = false
                            if (routeChangedDuringInterruption) {
                                routeChangedDuringInterruption = false
                                errorCause = IllegalStateException("Audio route changed")
                                return@locked
                            }
                            try {
                                AudioSession.activate()
                                engine.prepare()
                                memScoped {
                                    val error = alloc<ObjCObjectVar<NSError?>>()
                                    check(engine.startAndReturnError(error.ptr)) {
                                        "Microphone: ${error.value?.localizedDescription}"
                                    }
                                }
                            } catch (e: Throwable) {
                                errorCause = IllegalStateException("Audio interruption resume failed", e)
                            }
                        }
                        errorCause?.let(::close)
                    }
                }
            },
        )

        try {
            engine.prepare()
            memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                check(engine.startAndReturnError(error.ptr)) { "Microphone: ${error.value?.localizedDescription}" }
            }
        } catch (e: Throwable) {
            locked {
                closed = true
                observers.forEach(center::removeObserver)
                input.removeTapOnBus(0u)
            }
            throw e
        }

        awaitClose {
            locked {
                closed = true
                observers.forEach(center::removeObserver)
                input.removeTapOnBus(0u)
                engine.stop()
            }
            AudioSession.deactivateIfBackgrounded()
        }
    }
}
