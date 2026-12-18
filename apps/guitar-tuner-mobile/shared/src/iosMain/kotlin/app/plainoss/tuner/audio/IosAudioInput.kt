package app.plainoss.tuner.audio

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
import platform.Foundation.NSError
import platform.Foundation.NSLock
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Lock-free pre-allocated ring buffer for CoreAudio's real-time tap thread.
 * Producer (audio tap) writes floats with zero heap allocations; consumer (coroutine) reads
 * fixed-size chunks off the audio thread.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class SampleRingBuffer(private val capacity: Int) {
    private val data = FloatArray(capacity)
    private val writeIdx = AtomicInt(0)
    private val readIdx = AtomicInt(0)

    fun write(copyFrom: (srcOffset: Int, dst: FloatArray, dstOffset: Int, count: Int) -> Unit, count: Int) {
        if (count <= 0) return
        val toWrite = minOf(count, capacity - 1)
        val srcStart = count - toWrite
        val w = writeIdx.load()
        val r = readIdx.load()
        val used = (w - r + capacity) % capacity
        val free = capacity - 1 - used
        if (toWrite > free) {
            // Advance read cursor to drop oldest samples rather than blocking the RT thread.
            val advance = toWrite - free
            readIdx.store((r + advance) % capacity)
        }
        val first = minOf(toWrite, capacity - w)
        copyFrom(srcStart, data, w, first)
        val second = toWrite - first
        if (second > 0) {
            copyFrom(srcStart + first, data, 0, second)
        }
        writeIdx.store((w + toWrite) % capacity)
    }

    fun available(): Int {
        val w = writeIdx.load()
        val r = readIdx.load()
        return (w - r + capacity) % capacity
    }

    fun readInto(dst: FloatArray, count: Int): Boolean {
        if (available() < count) return false
        val r = readIdx.load()
        val first = minOf(count, capacity - r)
        data.copyInto(dst, destinationOffset = 0, startIndex = r, endIndex = r + first)
        val second = count - first
        if (second > 0) {
            data.copyInto(dst, destinationOffset = first, startIndex = 0, endIndex = second)
        }
        readIdx.store((r + count) % capacity)
        return true
    }
}

/**
 * Microphone via an [AVAudioEngine] input tap, as mono float samples (the first channel).
 * Uses a 1024-frame tap and pre-allocated ring buffer with zero heap allocations on CoreAudio's
 * real-time thread. Handles route changes, Bluetooth switches, interruptions, and media services reset.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
class IosAudioInput : AudioInput {
    @Volatile
    override var sampleRate: Int = 48000
        private set

    override fun samples(chunkSize: Int): Flow<FloatArray> = channelFlow {
        AudioSession.activateForTuning()
        val engine = AVAudioEngine()
        val input = engine.inputNode
        val format = input.outputFormatForBus(0u)
        check(format.sampleRate > 0.0 && format.channelCount > 0u) { "Microphone unavailable" }
        sampleRate = format.sampleRate.toInt()

        val ringCapacity = maxOf(chunkSize * 16, TAP_FRAMES * 8, 8192)
        val ring = SampleRingBuffer(ringCapacity)
        val wakeup = Channel<Unit>(Channel.CONFLATED)

        val consumerJob = launch {
            for (@Suppress("UNUSED_VARIABLE") unit in wakeup) {
                while (ring.available() >= chunkSize) {
                    val out = FloatArray(chunkSize)
                    if (ring.readInto(out, chunkSize)) {
                        send(out)
                    }
                }
            }
        }

        val lock = NSLock()
        var closed = false
        var interrupted = false
        var servicesReset = false
        var routeChangedDuringInterruption = false
        fun locked(block: () -> Unit) {
            lock.lock()
            try {
                block()
            } finally {
                lock.unlock()
            }
        }

        // 1024-frame tap; zero heap allocations inside the closure.
        input.installTapOnBus(0u, bufferSize = TAP_FRAMES.toUInt(), format = format) { buffer, _ ->
            val data = buffer?.floatChannelData?.get(0) ?: return@installTapOnBus
            val frames = buffer.frameLength.toInt()
            if (frames <= 0) return@installTapOnBus
            ring.write(
                copyFrom = { srcOffset, dst, dstOffset, count ->
                    for (k in 0 until count) {
                        dst[dstOffset + k] = data[srcOffset + k]
                    }
                },
                count = frames,
            )
            // Note: if write wrapped into two segments, second segment needs sourceOffset!
            wakeup.trySend(Unit)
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
            center.addObserverForName(AVAudioSessionMediaServicesWereResetNotification, null, null) { _ ->
                var closeNow = false
                locked {
                    if (!closed) {
                        servicesReset = true
                        closeNow = true
                    }
                }
                if (closeNow) close(IllegalStateException("Audio media services reset"))
            },
            center.addObserverForName(AVAudioSessionInterruptionNotification, AVAudioSession.sharedInstance(), null) { note ->
                val type = (note?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
                when (type) {
                    AVAudioSessionInterruptionTypeBegan -> locked {
                        if (!closed && !servicesReset) {
                            interrupted = true
                            if (engine.running) engine.pause()
                        }
                    }
                    AVAudioSessionInterruptionTypeEnded -> {
                        var errorCause: Throwable? = null
                        locked {
                            if (closed) return@locked
                            interrupted = false
                            if (servicesReset || routeChangedDuringInterruption) {
                                routeChangedDuringInterruption = false
                                errorCause = IllegalStateException("Audio route changed")
                                return@locked
                            }
                            try {
                                AudioSession.activateForTuning()
                                val currentFormat = input.outputFormatForBus(0u)
                                if (currentFormat.sampleRate <= 0.0 || currentFormat.channelCount == 0u) {
                                    errorCause = IllegalStateException("Microphone format unavailable")
                                    return@locked
                                }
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
                if (!servicesReset) {
                    input.removeTapOnBus(0u)
                }
            }
            consumerJob.cancel()
            wakeup.close()
            AudioSession.endTuning()
            throw e
        }

        awaitClose {
            locked {
                closed = true
                observers.forEach(center::removeObserver)
                if (!servicesReset) {
                    input.removeTapOnBus(0u)
                    if (engine.running) {
                        engine.stop()
                    }
                }
            }
            consumerJob.cancel()
            wakeup.close()
            AudioSession.endTuning()
        }
    }

    companion object {
        const val TAP_FRAMES = 1024
    }
}
