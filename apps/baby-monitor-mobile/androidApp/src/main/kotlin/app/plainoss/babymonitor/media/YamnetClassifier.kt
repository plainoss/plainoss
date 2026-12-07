package app.plainoss.babymonitor.media

import android.content.Context
import android.util.Log
import app.plainoss.babymonitor.noise.ClassifierScores
import app.plainoss.babymonitor.noise.SoundCategories
import app.plainoss.babymonitor.noise.SoundClassifier
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * YAMNet (AudioSet's 521 classes) through LiteRT: the nursery's cry detection and what it hears. The model is an
 * app asset (see assets/yamnet/README.md); shared code reads its scores by class index. The microphone thread only copies samples into a ring; twice a second
 * the latest 0.975 s window goes to a single low-priority thread for inference (a few ms on a phone).
 */
class YamnetClassifier(private val context: Context) : SoundClassifier {
    /** Guards the ring buffer (taken briefly on the audio thread); [modelLock] guards the interpreter (held while classifying). */
    private val lock = Any()
    private val modelLock = Any()
    private val ring = ShortArray(WINDOW)
    private var ringPos = 0
    private var filled = 0
    private var sinceLast = 0
    private var busy = false

    private var executor: ExecutorService? = null
    private var interpreter: Interpreter? = null
    private var input: ByteBuffer? = null
    private var output: ByteBuffer? = null
    @Volatile private var onScores: ((ClassifierScores) -> Unit)? = null

    override fun start(onScores: (ClassifierScores) -> Unit): Boolean = synchronized(modelLock) {
        if (interpreter == null) {
            try {
                load()
            } catch (e: Throwable) {
                // Native library or model missing (e.g. an unsupported ABI): the nursery reports it can't detect crying.
                Log.w(TAG, "YAMNet unavailable", e)
                close()
                return false
            }
        }
        synchronized(lock) {
            ringPos = 0; filled = 0; sinceLast = 0; busy = false
            this.onScores = onScores
        }
        true
    }

    private fun load() {
        val model = context.assets.openFd(MODEL).use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
        }
        val interp = Interpreter(model, Interpreter.Options().setNumThreads(1))
        val inCount = interp.getInputTensor(0).numElements()
        check(inCount == WINDOW) { "unexpected YAMNet input: ${interp.getInputTensor(0).shape().contentToString()}" }
        val outCount = interp.getOutputTensor(0).numElements()
        check(outCount == SoundCategories.CLASSES) { "unexpected YAMNet output: ${interp.getOutputTensor(0).shape().contentToString()}" }
        input = ByteBuffer.allocateDirect(inCount * 4).order(ByteOrder.nativeOrder())
        output = ByteBuffer.allocateDirect(outCount * 4).order(ByteOrder.nativeOrder())
        interpreter = interp
        val exec = Executors.newSingleThreadExecutor { r ->
            Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "bm-yamnet")
        }
        synchronized(lock) { executor = exec }
    }

    override fun feed(pcm: ShortArray, count: Int) {
        val window: FloatArray
        val exec: ExecutorService
        synchronized(lock) {
            if (onScores == null) return
            for (i in 0 until count) {
                ring[ringPos] = pcm[i]
                ringPos = (ringPos + 1) % WINDOW
            }
            filled = minOf(WINDOW, filled + count)
            sinceLast += count
            // One window every half second; if the last one is still running (a very slow phone), skip rather than queue.
            if (filled < WINDOW || sinceLast < HOP || busy) return
            exec = executor ?: return
            sinceLast = 0
            busy = true
            window = FloatArray(WINDOW) { i -> ring[(ringPos + i) % WINDOW] / 32768f }
        }
        try {
            exec.execute { classifyAndReport(window) }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Stopped meanwhile.
        }
    }

    private fun classifyAndReport(window: FloatArray) {
        try {
            val scores = synchronized(modelLock) { interpreter?.let { classify(it, window) } } ?: return
            onScores?.invoke(scores)
        } catch (e: Throwable) {
            Log.w(TAG, "YAMNet failed", e)
        } finally {
            synchronized(lock) { busy = false }
        }
    }

    /** Scores one 0.975 s window of 16 kHz audio in −1..1. Holds [modelLock]. */
    private fun classify(interp: Interpreter, window: FloatArray): ClassifierScores {
        val inBuf = input!!.apply { clear() }
        inBuf.asFloatBuffer().put(window)
        val outBuf = output!!.apply { clear() }
        interp.run(inBuf, outBuf)
        outBuf.rewind()
        return ClassifierScores(FloatArray(outBuf.capacity() / 4).also { outBuf.asFloatBuffer().get(it) })
    }

    /** Classifies one window right away, on the caller's thread (tests). Needs [start] first. */
    fun classifyNow(window: FloatArray): ClassifierScores = synchronized(modelLock) {
        classify(checkNotNull(interpreter) { "not started" }, window)
    }

    override fun stop() {
        synchronized(modelLock) {
            synchronized(lock) { onScores = null }
            close()
        }
    }

    /** Holds [modelLock]. */
    private fun close() {
        synchronized(lock) {
            executor?.shutdown()
            executor = null
        }
        interpreter?.close()
        interpreter = null
        input = null
        output = null
    }

    companion object {
        private const val TAG = "BabyMonitor"
        const val MODEL = "yamnet/yamnet.tflite"
        /** 0.975 s at 16 kHz: YAMNet's input. */
        const val WINDOW = 15_600
        /** Classify twice a second: the windows overlap by half, so a cry's bursts never fall only on window edges. */
        const val HOP = 8_000
    }
}
