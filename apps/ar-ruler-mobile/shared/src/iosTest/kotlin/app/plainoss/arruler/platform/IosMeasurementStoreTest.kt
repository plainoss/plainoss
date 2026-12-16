@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package app.plainoss.arruler.platform

import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import kotlinx.cinterop.ObjCObjectVar

@OptIn(ExperimentalUuidApi::class)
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
        id = id,
        timestamp = 1_700_000_000_000,
        mode = MeasurementMode.DISTANCE,
        value = 1.0,
        unit = DistanceUnit.CENTIMETERS,
        angleUnit = AngleUnit.RADIANS,
        points = listOf(Point3D(0.0, 0.0, 0.0), Point3D(1.0, 0.0, 0.0)),
        label = "Desk \"top\"",
        hasPhoto = photo,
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

    @Test
    fun photosAreSavedExcludedFromBackupAndDeletedWithTheirRecords() {
        val store = store()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val saved = store.saveMeasurement(record("p", photo = true), jpeg, emptyList(), 20)
        assertEquals(listOf(record("p", photo = true)), saved)
        val loaded = assertNotNull(store.loadPhoto("p"))
        assertContentEquals(jpeg, loaded)

        // History JSON and photos live in the backup-excluded directory, not NSUserDefaults.
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath("$photos/history.json"))
        assertNull(defaults.stringForKey("history"))

        memScoped {
            val excluded = alloc<ObjCObjectVar<Any?>>()
            assertTrue(NSURL.fileURLWithPath(photos).getResourceValue(excluded.ptr, NSURLIsExcludedFromBackupKey, null))
            assertTrue((excluded.value as? NSNumber)?.boolValue == true)
        }

        // Missing photo files reconcile gracefully to hasPhoto = false on load.
        NSFileManager.defaultManager.removeItemAtPath("$photos/p.jpg", null)
        val reconciled = store().loadHistory()
        assertEquals(listOf(record("p", photo = false)), reconciled)
        store.saveHistory(emptyList())
        assertNull(store.loadPhoto("p"))
    }
}
