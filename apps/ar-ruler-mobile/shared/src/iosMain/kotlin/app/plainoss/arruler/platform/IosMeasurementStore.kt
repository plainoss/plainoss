@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.plainoss.arruler.platform

import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.HistoryLimit.DEFAULT_RECORDS
import app.plainoss.arruler.core.HistoryLimit.CHOICES as HISTORY_LIMITS
import app.plainoss.arruler.core.HistoryLimit.MAX_RECORDS
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.RulerStorage
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

/**
 * Preferences in UserDefaults with the Android store's keys, and history JSON and JPEG photos in
 * Application Support, excluded from backups like Android's no-backup files.
 * [defaults] and [photoDirectory] are replaceable for tests.
 */
class IosMeasurementStore(
    private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults,
    private val photoDirectory: String = defaultPhotoDirectory(),
) : RulerStorage {
    init {
        locked { cleanupPhotos(readHistory()) }
    }

    override val needsHistoryLimitChoice: Boolean
        get() = defaults.objectForKey(HISTORY_LIMIT) == null && loadHistory().size > DEFAULT_RECORDS

    override val historyLimit: Int
        get() = defaults.integerForKey(HISTORY_LIMIT).toInt().takeIf { it in HISTORY_LIMITS } ?: DEFAULT_RECORDS

    override var unit: DistanceUnit
        get() = enumValue(defaults.stringForKey(UNIT), DistanceUnit.METERS)
        set(value) = defaults.setObject(value.name, UNIT)

    override var angleUnit: AngleUnit
        get() = enumValue(defaults.stringForKey(ANGLE_UNIT), AngleUnit.DEGREES)
        set(value) = defaults.setObject(value.name, ANGLE_UNIT)

    override var permissionAsked: Boolean
        get() = defaults.boolForKey(PERMISSION_ASKED)
        set(value) = defaults.setBool(value, PERMISSION_ASKED)

    override fun loadHistory(): List<MeasurementRecord> = locked { readHistory() }

    override fun saveHistory(records: List<MeasurementRecord>, limit: Int?): List<MeasurementRecord> = locked {
        require(limit == null || limit in HISTORY_LIMITS)
        // Renaming or deleting a legacy record must not silently choose a limit or trim history.
        val preserveLegacy = limit == null && needsHistoryLimitChoice
        val retained = records.take(if (preserveLegacy) MAX_RECORDS else limit ?: historyLimit)
        writeHistoryFile(encode(retained))
        if (!preserveLegacy) defaults.setInteger((limit ?: historyLimit).toLong(), HISTORY_LIMIT)
        cleanupPhotos(retained)
        retained
    }

    /** The photo and its reference are one transaction, including rollback. */
    fun saveMeasurement(
        record: MeasurementRecord,
        jpeg: ByteArray?,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord> = locked {
        require(record.hasPhoto == (jpeg != null))
        try {
            if (jpeg != null) writePhoto(record.id, jpeg)
            saveHistory(listOf(record) + history, limit)
        } catch (error: Exception) {
            if (jpeg != null) NSFileManager.defaultManager.removeItemAtPath(photoPath(record.id), null)
            throw error
        }
    }

    /** Convenience for Swift callers passing encoded JPEG [NSData] directly. */
    @Throws(Exception::class)
    fun saveMeasurementData(
        record: MeasurementRecord,
        jpegData: NSData?,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord> = locked {
        require(record.hasPhoto == (jpegData != null))
        try {
            if (jpegData != null) {
                ensureStorageDirectory()
                check(jpegData.writeToFile(photoPath(record.id), atomically = true)) { "Could not save photo" }
            }
            saveHistory(listOf(record) + history, limit)
        } catch (error: Exception) {
            if (jpegData != null) NSFileManager.defaultManager.removeItemAtPath(photoPath(record.id), null)
            throw error
        }
    }

    /** The saved JPEG of a record, or null when it is missing. */
    fun loadPhoto(id: String): ByteArray? = locked {
        loadPhotoData(id)?.toByteArray()?.takeIf { it.isNotEmpty() }
    }

    /** The saved JPEG of a record as [NSData], or null when it is missing. */
    fun loadPhotoData(id: String): NSData? = locked {
        NSData.dataWithContentsOfFile(photoPath(id))?.takeIf { it.length.toInt() > 0 }
    }

    /** Copies a photo still referenced by history to [destination], for sharing. */
    @Throws(Exception::class)
    fun writePhotoCopy(id: String, destination: String): Unit = locked {
        check(readHistory().any { it.id == id && it.hasPhoto }) { "Photo is no longer in history" }
        val files = NSFileManager.defaultManager
        files.removeItemAtPath(destination, null)
        check(files.copyItemAtPath(photoPath(id), destination, null)) { "Photo is unavailable" }
    }

    /** Returns the on-disk JPEG path for [id] if still referenced by history, or null. */
    fun existingPhotoPath(id: String): String? = locked {
        val path = photoPath(id)
        if (readHistory().any { it.id == id && it.hasPhoto } && NSFileManager.defaultManager.fileExistsAtPath(path)) {
            path
        } else {
            null
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun writePhoto(id: String, jpeg: ByteArray) {
        ensureStorageDirectory()
        val data = jpeg.usePinned { NSData.create(bytes = it.addressOf(0), length = jpeg.size.toULong()) }
        check(data.writeToFile(photoPath(id), atomically = true)) { "Could not save photo" }
    }

    @OptIn(BetaInteropApi::class)
    private fun writeHistoryFile(json: String) {
        ensureStorageDirectory()
        val bytes = json.encodeToByteArray()
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        check(data.writeToFile(historyPath(), atomically = true)) { "Could not save history" }
    }

    private fun ensureStorageDirectory() {
        val files = NSFileManager.defaultManager
        if (!files.fileExistsAtPath(photoDirectory)) {
            check(files.createDirectoryAtPath(photoDirectory, true, null, null)) { "Could not create photo storage" }
        }
        NSURL.fileURLWithPath(photoDirectory).setResourceValue(NSNumber(bool = true), NSURLIsExcludedFromBackupKey, null)
    }

    private fun historyPath(): String = "$photoDirectory/$HISTORY_FILE"

    private fun photoPath(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9-]+"))) { "Invalid measurement ID" }
        return "$photoDirectory/$id.jpg"
    }

    private fun cleanupPhotos(records: List<MeasurementRecord>) {
        val referenced = records.filter { it.hasPhoto }.map { "${it.id}.jpg" }.toSet()
        val files = NSFileManager.defaultManager
        files.contentsOfDirectoryAtPath(photoDirectory, null)?.forEach { name ->
            if (name is String && name != HISTORY_FILE && name !in referenced) {
                files.removeItemAtPath("$photoDirectory/$name", null)
            }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun readHistoryJson(): String {
        val files = NSFileManager.defaultManager
        val path = historyPath()
        if (files.fileExistsAtPath(path)) {
            return NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) ?: "[]"
        }
        val legacy = defaults.stringForKey(HISTORY) ?: return "[]"
        try {
            writeHistoryFile(legacy)
            defaults.removeObjectForKey(HISTORY)
        } catch (_: Exception) {
        }
        return legacy
    }

    private fun readHistory(): List<MeasurementRecord> = runCatching {
        val files = NSFileManager.defaultManager
        Json.parseToJsonElement(readHistoryJson()).jsonArray.mapNotNull { element ->
            runCatching {
                val item = element.jsonObject
                val id = item.string("id")!!
                val points = item.getValue("points").jsonArray.map { point ->
                    val xyz = point.jsonArray
                    Point3D(xyz[0].jsonPrimitive.double, xyz[1].jsonPrimitive.double, xyz[2].jsonPrimitive.double)
                }
                require(points.all { it.isFinite })
                val storedHasPhoto = item["hasPhoto"]?.jsonPrimitive?.boolean ?: false
                val hasPhoto = storedHasPhoto && files.fileExistsAtPath(photoPath(id))
                MeasurementRecord(
                    id = id,
                    timestamp = item.getValue("timestamp").jsonPrimitive.long,
                    mode = MeasurementMode.valueOf(item.string("mode")!!),
                    value = item.getValue("value").jsonPrimitive.double,
                    unit = enumValue(item.string("unit"), DistanceUnit.METERS),
                    angleUnit = enumValue(item.string("angleUnit"), AngleUnit.DEGREES),
                    points = points,
                    label = item.string("label") ?: "",
                    hasPhoto = hasPhoto,
                )
            }.getOrNull()
        }.take(MAX_RECORDS)
    }.getOrDefault(emptyList())

    private fun encode(records: List<MeasurementRecord>): String = JsonArray(records.map { record ->
        buildJsonObject {
            put("id", record.id)
            put("timestamp", record.timestamp)
            put("mode", record.mode.name)
            put("value", record.value)
            put("unit", record.unit.name)
            put("angleUnit", record.angleUnit.name)
            put("label", record.label)
            put("hasPhoto", record.hasPhoto)
            put("points", buildJsonArray {
                record.points.forEach { add(JsonArray(listOf(JsonPrimitive(it.x), JsonPrimitive(it.y), JsonPrimitive(it.z)))) }
            })
        }
    }).toString()

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private inline fun <T> locked(block: () -> T): T {
        storageLock.lock()
        try {
            return block()
        } finally {
            storageLock.unlock()
        }
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fallback

    private companion object {
        // Shared across instances, matching AndroidMeasurementStore.storageLock.
        val storageLock = NSRecursiveLock()
        const val HISTORY = "history"
        const val HISTORY_FILE = "history.json"
        const val HISTORY_LIMIT = "historyLimit"
        const val UNIT = "unit"
        const val ANGLE_UNIT = "angleUnit"
        const val PERMISSION_ASKED = "permissionAsked"

        fun defaultPhotoDirectory(): String {
            val support = NSFileManager.defaultManager.URLForDirectory(
                NSApplicationSupportDirectory, NSUserDomainMask, null, true, null,
            )
            return "${checkNotNull(support?.path) { "No Application Support directory" }}/measurement-photos"
        }
    }
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}
