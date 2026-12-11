@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.plainoss.arruler.platform

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.Density
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.ar.ArKitSession
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.ClipPoint
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDefaults

class IosMeasurementStoreTest {
    private val suite = "ar-ruler-test-${Uuid.random()}"
    private val defaults = NSUserDefaults(suiteName = suite)
    private val photos = NSTemporaryDirectory() + suite
    private fun store() = IosMeasurementStore(defaults, photos)

    @AfterTest
    fun cleanUp() {
        defaults.removePersistentDomainForName(suite)
        NSFileManager.defaultManager.removeItemAtPath(photos, null)
    }

    private fun record(id: String, photo: Boolean = false) = MeasurementRecord(
        id = id, timestamp = 1_700_000_000_000, mode = MeasurementMode.DISTANCE, value = 1.0,
        unit = DistanceUnit.CENTIMETERS, angleUnit = AngleUnit.RADIANS,
        points = listOf(Point3D(0.0, 0.0, 0.0), Point3D(1.0, 0.0, 0.0)), label = "Desk \"top\"", hasPhoto = photo,
    )

    @Test
    fun preferencesAndHistoryPersist() {
        val first = store()
        assertEquals(DistanceUnit.METERS, first.unit)
        first.unit = DistanceUnit.INCHES
        first.angleUnit = AngleUnit.RADIANS
        first.permissionAsked = true
        first.saveHistory(listOf(record("a"), record("b")), 50)
        val second = store()
        assertEquals(DistanceUnit.INCHES, second.unit)
        assertEquals(AngleUnit.RADIANS, second.angleUnit)
        assertTrue(second.permissionAsked)
        assertEquals(50, second.historyLimit)
        assertEquals(listOf(record("a"), record("b")), second.loadHistory())
    }

    @Test
    fun historyIsTrimmedToTheLimit() {
        val store = store()
        assertFalse(store.needsHistoryLimitChoice)
        val records = (0 until 30).map { record("r$it") }
        assertEquals(20, store.saveHistory(records).size)
        assertEquals(20, store.loadHistory().size)
    }

    @Test
    fun legacyHistoryAsksForALimit() {
        val legacy = (0 until 30).map { record("r$it") }
        store().saveHistory(legacy, 50)
        defaults.removeObjectForKey("historyLimit")
        val store = store()
        assertTrue(store.needsHistoryLimitChoice)
        // Renaming keeps every legacy record until a limit is chosen.
        assertEquals(30, store.saveHistory(legacy).size)
        assertTrue(store.needsHistoryLimitChoice)
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun photosAreSavedRenderedAndDeletedWithTheirRecords() = runBlocking {
        // Compose Multiplatform 1.13 registers Skiko graphics when a ComposeContainer/scene starts;
        // register it explicitly in this headless unit test before calling ImageBitmap/Canvas.
        registerSkikoComposeImplementation()
        val store = store()
        val surface = Surface.makeRasterN32Premul(400, 800)
        surface.canvas.clear(Color.makeRGB(90, 120, 150))
        val jpeg = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes
        val frame = ArFrame(
            points = record("p").points,
            width = 400,
            height = 800,
            tracking = true,
            mode = MeasurementMode.DISTANCE,
            clipPoints = listOf(ClipPoint(-0.5, 0.0, 0.0, 1.0), ClipPoint(0.5, 0.0, 0.0, 1.0)),
        )
        val saved = store.saveMeasurement(record("p", photo = true), ArKitSession.Capture(frame, jpeg), Density(2f), emptyList(), 20)
        assertEquals(listOf(record("p", photo = true)), saved)
        val photo = assertNotNull(store.loadPhoto("p"))
        val image = assertNotNull(store.loadPhotoImage("p", 1000))
        assertEquals(400, image.width)
        assertEquals(800, image.height)
        assertEquals(100, assertNotNull(store.loadPhotoImage("p", 50)).height)
        assertTrue(photo.size > 1000)
        // History JSON lives in the backup-excluded directory, not NSUserDefaults.
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath("$photos/history.json"))
        assertNull(defaults.stringForKey("history"))
        // Missing photo files reconcile gracefully to hasPhoto = false on load.
        NSFileManager.defaultManager.removeItemAtPath("$photos/p.jpg", null)
        val reconciled = store().loadHistory()
        assertEquals(listOf(record("p", photo = false)), reconciled)
        store.saveHistory(emptyList())
        assertNull(store.loadPhoto("p"))
    }
}
