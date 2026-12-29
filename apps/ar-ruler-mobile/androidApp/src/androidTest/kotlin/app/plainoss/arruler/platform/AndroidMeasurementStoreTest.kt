package app.plainoss.arruler.platform

import android.content.Context
import android.content.SharedPreferences
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.arruler.core.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.UUID
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Saved history, photos and limits on disk, as existing users have them. */
class AndroidMeasurementStoreTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "history-test-${UUID.randomUUID()}"
    private val directory = File(target.cacheDir, key)
    private val context = object : ContextWrapper(target) {
        override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences(key, mode)
        override fun getNoBackupFilesDir() = directory
    }
    private val store = AndroidMeasurementStore(context)
    private fun record(id: String = UUID.randomUUID().toString(), photo: Boolean = false) = MeasurementRecord(
        id, 1234L, MeasurementMode.DISTANCE, 1.0, DistanceUnit.METERS, AngleUnit.DEGREES,
        listOf(Point3D(0.0, 0.0, 0.0), Point3D(1.0, 0.0, 0.0)), "Desk", photo)

    @After fun cleanUp() {
        target.getSharedPreferences(key, Context.MODE_PRIVATE).edit().clear().commit()
        directory.deleteRecursively()
    }

    @Test fun recreatedStoreWaitsForPhotoAndMetadataTransaction() {
        val committing = CountDownLatch(1)
        val allowCommit = CountDownLatch(1)
        val constructorStarted = CountDownLatch(1)
        val blockingContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val preferences = context.getSharedPreferences(name, mode)
                return object : SharedPreferences by preferences {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = preferences.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                                editor.putString(key, value)
                                return this
                            }
                            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                                editor.putInt(key, value)
                                return this
                            }
                            override fun remove(key: String?): SharedPreferences.Editor {
                                editor.remove(key)
                                return this
                            }
                            override fun commit(): Boolean {
                                committing.countDown()
                                check(allowCommit.await(10, TimeUnit.SECONDS)) { "Test commit timed out" }
                                return editor.commit()
                            }
                        }
                    }
                }
            }
        }
        val savingStore = AndroidMeasurementStore(blockingContext)
        val recreatedContext = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File {
                constructorStarted.countDown()
                return context.noBackupFilesDir
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        val entry = record(photo = true)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            val saved = executor.submit<List<MeasurementRecord>> {
                savingStore.saveMeasurement(entry, bitmap, emptyList(), 20)
            }
            // Pause after the JPEG exists, before metadata contains its reference: the precise
            // interval in which a recreated store previously deleted the active photo.
            assertTrue(committing.await(5, TimeUnit.SECONDS))
            val photo = File(directory, "measurement-photos/${entry.id}.jpg")
            assertTrue(photo.exists())
            val recreated = executor.submit<AndroidMeasurementStore> { AndroidMeasurementStore(recreatedContext) }
            assertTrue(constructorStarted.await(5, TimeUnit.SECONDS))
            try {
                recreated.get(250, TimeUnit.MILLISECONDS)
                fail("Startup cleanup must wait until the active save commits")
            } catch (_: TimeoutException) { /* Expected: constructor is waiting on the transaction. */ }
            assertTrue("Cleanup must not unlink the active JPEG", photo.exists())
            allowCommit.countDown()
            assertEquals(listOf(entry), saved.get(5, TimeUnit.SECONDS))
            val reloaded = recreated.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(entry), reloaded.loadHistory())
            val decoded = reloaded.loadPhoto(entry.id, 32)
            assertNotNull("Committed records must retain their photo", decoded)
            decoded?.recycle()
            assertFalse(File(directory, "measurement-photos/${entry.id}.tmp").exists())
        } finally {
            allowCommit.countDown()
            executor.shutdownNow()
            executor.awaitTermination(5, TimeUnit.SECONDS)
            bitmap.recycle()
        }
    }

    @Test fun defaultLimitEvictsOldestAndDeletesItsPhoto() {
        assertEquals(20, store.historyLimit)
        val old = record(photo = true)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try { store.saveMeasurement(old, bitmap, emptyList(), 20) } finally { bitmap.recycle() }
        assertNotNull(store.loadPhoto(old.id, 32))
        val latest = List(20) { record() }
        assertEquals(latest, store.saveHistory(latest + old))
        assertNull(store.loadPhoto(old.id, 32))
        assertEquals(latest, AndroidMeasurementStore(context).loadHistory())
    }

    @Test fun renameRetainsPhotoAndClearKeepsSettings() {
        val entry = record(photo = true)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try { store.saveMeasurement(entry, bitmap, emptyList(), 50) } finally { bitmap.recycle() }
        store.unit = DistanceUnit.FEET
        store.saveHistory(listOf(entry.copy(label = "Dining table")))
        assertEquals("Dining table", AndroidMeasurementStore(context).loadHistory().single().label)
        assertNotNull(store.loadPhoto(entry.id, 32))
        store.saveHistory(emptyList())
        assertTrue(store.loadHistory().isEmpty())
        assertNull(store.loadPhoto(entry.id, 32))
        assertEquals(50, AndroidMeasurementStore(context).historyLimit)
        assertEquals(DistanceUnit.FEET, store.unit)
    }

    @Test fun legacyHistoryIsPreservedUntilLimitChosenAndMissingPhotoDefaultsFalse() {
        val entries = List(30) { record() }
        store.saveHistory(entries, 50)
        val preferences = context.getSharedPreferences("ar-ruler", Context.MODE_PRIVATE)
        val json = JSONArray(preferences.getString("history", "[]"))
        for (index in 0 until json.length()) json.getJSONObject(index).remove("hasPhoto")
        preferences.edit().remove("historyLimit").putString("history", json.toString()).commit()
        val migrated = AndroidMeasurementStore(context)
        assertTrue(migrated.needsHistoryLimitChoice)
        assertEquals(30, migrated.loadHistory().size)
        assertFalse(migrated.loadHistory().first().hasPhoto)
        val renamed = migrated.loadHistory().mapIndexed { index, entry ->
            if (index == 0) entry.copy(label = "Legacy desk") else entry
        }
        assertEquals(30, migrated.saveHistory(renamed).size)
        assertTrue(migrated.needsHistoryLimitChoice)
        assertEquals(renamed.take(20), migrated.saveHistory(migrated.loadHistory(), 20))
        assertFalse(migrated.needsHistoryLimitChoice)
    }

    @Test fun changingCapacityRetainsOnlyLatestAndCleansOrphans() {
        val entries = List(55) { record() }
        store.saveHistory(entries, 100)
        val orphanDirectory = File(directory, "measurement-photos").apply { mkdirs() }
        File(orphanDirectory, "interrupted.tmp").writeText("partial")
        assertEquals(entries.take(50), store.saveHistory(entries, 50))
        assertFalse(File(orphanDirectory, "interrupted.tmp").exists())
        assertEquals(50, AndroidMeasurementStore(context).historyLimit)
    }

    @Test fun corruptPhotoCannotBeCopiedForSharing() {
        val entry = record(photo = true)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try { store.saveMeasurement(entry, bitmap, emptyList(), 20) } finally { bitmap.recycle() }
        val storedPhoto = File(directory, "measurement-photos/${entry.id}.jpg")
        storedPhoto.writeText("not-a-valid-jpeg")
        assertNull(store.loadPhoto(entry.id, 32))
        val shareCopy = File(directory, "share-copy.jpg")
        val copied = runCatching {
            store.copyPhotoForSharing(entry.id, shareCopy)
            shareCopy
        }.getOrNull()
        assertNull(copied)
        assertFalse(shareCopy.exists() && shareCopy.length() > 0)
    }
}
