package app.plainoss.arruler.platform

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.arruler.ar.ArController
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Saved photos: the camera image the right way up with the measurement drawn as on screen. */
class MeasurementPhotoTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "multiple-test-${UUID.randomUUID()}"
    private val directory = File(target.cacheDir, key)
    private val context = object : ContextWrapper(target) {
        override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences(key, mode)
        override fun getNoBackupFilesDir() = directory
    }
    private val store = AndroidMeasurementStore(context)
    private fun record() = MeasurementRecord(
        UUID.randomUUID().toString(), 1234L, MeasurementMode.DISTANCE, 1.0, DistanceUnit.METERS, AngleUnit.DEGREES,
        listOf(Point3D(0.0, 0.0, 0.0), Point3D(1.0, 0.0, 0.0)), "Desk", false)

    @After fun cleanUp() {
        target.getSharedPreferences(key, Context.MODE_PRIVATE).edit().clear().commit()
        directory.deleteRecursively()
    }

    @Test fun photoCorrectsGlOrientationAndDrawsProjectedMarkersForEveryMode() {
        val width = 320
        val height = 480
        val bytes = ByteArray(width * height * 4)
        for (y in 0 until height) for (x in 0 until width) {
            val offset = (y * width + x) * 4
            bytes[offset + if (y >= height / 2) 0 else 2] = 255.toByte()
            bytes[offset + 3] = 255.toByte()
        }
        MeasurementMode.entries.forEach { mode ->
            val frame = ArFrame(width = width, height = height, tracking = true, mode = mode,
                clipPoints = listOf(ClipPoint(-.5, .5, 0.0, 1.0), ClipPoint(.5, .5, 0.0, 1.0),
                    ClipPoint(0.0, -.25, 0.0, 1.0)), areaClosed = mode == MeasurementMode.AREA)
            val bitmap = runBlocking { measurementPhoto(target, ArController.Capture(frame, bytes), record().copy(mode = mode), Density(1f)) }
            try {
                assertEquals("Top should be red, not GL's bottom blue", Color.RED, bitmap.getPixel(10, 10))
                assertEquals(Color.BLUE, bitmap.getPixel(10, 300))
                val marker = bitmap.getPixel(80, 120)
                assertTrue("Projected marker should align at (80,120) in $mode", Color.green(marker) > 220 && Color.blue(marker) > 100)
                assertNotEquals("Result footer must be drawn", Color.BLUE, bitmap.getPixel(10, 470))
            } finally { bitmap.recycle() }
        }
    }

    @Test fun photosContainEverySegmentLabelWithoutConnectingSeparateDistances() {
        val width = 800
        val height = 600
        val rgba = ByteArray(width * height * 4) { if (it % 4 == 3) 255.toByte() else 20.toByte() }
        val distancePoints = listOf(Point3D.ZERO, Point3D(3.0, 0.0, 0.0),
            Point3D(10.0, 0.0, 0.0), Point3D(10.0, 4.0, 0.0))
        for (mode in listOf(MeasurementMode.DISTANCE, MeasurementMode.PATH)) {
            val points = if (mode == MeasurementMode.DISTANCE) distancePoints else listOf(
                Point3D.ZERO, Point3D(3.0, 0.0, 0.0), Point3D(3.0, 4.0, 0.0))
            val clipPoints = if (mode == MeasurementMode.DISTANCE) listOf(
                ClipPoint(-.6, .5, 0.0, 1.0), ClipPoint(.6, .5, 0.0, 1.0),
                ClipPoint(-.6, -.3, 0.0, 1.0), ClipPoint(.6, -.3, 0.0, 1.0)) else listOf(
                ClipPoint(-.8, .5, 0.0, 1.0), ClipPoint(-.1, .5, 0.0, 1.0), ClipPoint(.8, .5, 0.0, 1.0))
            val snapshot = MeasurementSnapshot(mode, points)
            val record = MeasurementRecord(UUID.randomUUID().toString(), 1L, mode, snapshot.value,
                DistanceUnit.METERS, AngleUnit.DEGREES, points, hasPhoto = true)
            val frame = ArFrame(points = points, tracking = true, width = width, height = height,
                mode = mode, clipPoints = clipPoints)
            val bitmap = runBlocking { measurementPhoto(target, ArController.Capture(frame, rgba), record, Density(1f)) }
            try {
                fun assertWhiteLabel(centerX: Int, baseline: Int) {
                    val pixels = (baseline - 20 until baseline).sumOf { y ->
                        (centerX - 65..centerX + 65).count { x ->
                            val pixel = bitmap.getPixel(x, y)
                            Color.red(pixel) > 220 && Color.green(pixel) > 220 && Color.blue(pixel) > 220
                        }
                    }
                    assertTrue("Expected a readable segment label in $mode at ($centerX,$baseline)", pixels > 20)
                }
                if (mode == MeasurementMode.DISTANCE) {
                    assertWhiteLabel(400, 135)
                    assertWhiteLabel(400, 375)
                    assertEquals("Independent distances must not be joined", Color.rgb(20, 20, 20), bitmap.getPixel(400, 270))
                } else {
                    assertWhiteLabel(220, 135)
                    assertWhiteLabel(540, 135)
                    assertEquals(7.0, record.value, 0.0)
                }
                store.saveMeasurement(record, bitmap, store.loadHistory(), 20)
                assertEquals(points, AndroidMeasurementStore(context).loadHistory().first().points)
                val outputDirectory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
                if (outputDirectory != null) {
                    val output = File(outputDirectory, "${mode.name.lowercase()}-segments.png")
                    output.parentFile?.mkdirs()
                    output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            } finally { bitmap.recycle() }
        }
    }
}
