package app.plainoss.tuner

import app.plainoss.tuner.audio.AudioSession
import app.plainoss.tuner.audio.IosTonePlayer
import app.plainoss.tuner.audio.SampleRingBuffer
import app.plainoss.tuner.data.IosSettingsStore
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerSettings
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosTunerParityTest {
    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    @Test
    fun iosSettingsStoreRoundTripsAndExcludesBackup() = runTest {
        val dir = NSTemporaryDirectory() + "plainoss-tuner-test-" + NSUUID().UUIDString
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val path = "$dir/tuner.preferences_pb"
        try {
            val store = IosSettingsStore(path)
            val custom = listOf(Tuning("c1", "Open C", Instrument.Guitar, listOf(36, 43, 48, 55, 60, 64), custom = true))
            val settings = TunerSettings(
                a4 = 442,
                tuningId = "c1",
                style = DisplayStyle.Trace,
                theme = ThemeChoice.Black,
                onboarded = true,
            )
            store.saveCustomTunings(custom)
            store.saveSettings(settings)

            assertEquals(settings, store.settings.first())
            assertEquals(custom, store.customTunings.first())

            memScoped {
                val excluded = alloc<ObjCObjectVar<Any?>>()
                val url = NSURL.fileURLWithPath(path)
                assertTrue(url.getResourceValue(excluded.ptr, forKey = NSURLIsExcludedFromBackupKey, error = null))
                assertEquals(true, (excluded.value as? NSNumber)?.boolValue)
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(dir, error = null)
        }
    }

    @Test
    fun sampleRingBufferHandlesWrapAroundWithoutAllocations() {
        val ring = SampleRingBuffer(capacity = 8)
        val src1 = floatArrayOf(1f, 2f, 3f, 4f, 5f)
        ring.write({ srcOffset, dst, dstOffset, count ->
            for (i in 0 until count) dst[dstOffset + i] = src1[srcOffset + i]
        }, src1.size)
        assertEquals(5, ring.available())

        val out1 = FloatArray(3)
        assertTrue(ring.readInto(out1, 3))
        assertEquals(listOf(1f, 2f, 3f), out1.toList())

        // Write 5 more samples, forcing wrap-around across capacity 8.
        val src2 = floatArrayOf(6f, 7f, 8f, 9f, 10f)
        ring.write({ srcOffset, dst, dstOffset, count ->
            for (i in 0 until count) dst[dstOffset + i] = src2[srcOffset + i]
        }, src2.size)
        assertEquals(7, ring.available())

        val out2 = FloatArray(7)
        assertTrue(ring.readInto(out2, 7))
        assertEquals(listOf(4f, 5f, 6f, 7f, 8f, 9f, 10f), out2.toList())
        assertFalse(ring.readInto(FloatArray(1), 1))
    }

    @Test
    fun tonePlayerAndSettingsPathWorkSafelyOnSimulator() {
        assertTrue(IosTuner.settingsPath().endsWith("/Application Support/tuner.preferences_pb"))
        // Should never throw even on headless simulator without audio hardware.
        val player = IosTonePlayer()
        player.play(FloatArray(0))
        player.stop()
        // Querying permission must not crash under AVAudioApplication.
        AudioSession.micAccess()
    }
}
