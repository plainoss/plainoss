package app.plainoss.speedometer.data

import app.plainoss.speedometer.trip.TripCodec
import app.plainoss.speedometer.trip.TripSummary
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A saved trip and its id (the start time in epoch milliseconds, as text). */
data class StoredTrip(val id: String, val summary: TripSummary)

/**
 * Trip history: one [TripCodec] text file per trip in [dir] (filesDir/trips), keeping the
 * newest [keep]. Files hold no coordinates. Unreadable files are skipped, never fatal.
 */
class TripStore(
    private val dir: File,
    private val io: CoroutineContext = Dispatchers.IO,
    private val keep: Int = MAX_TRIPS,
) {
    private val mutex = Mutex()
    private val _trips = MutableStateFlow<List<StoredTrip>?>(null)

    /** Newest first; null until [refresh] or a write has read the folder. */
    val trips: StateFlow<List<StoredTrip>?> = _trips.asStateFlow()

    /** Reads the folder and publishes [trips]. */
    suspend fun refresh(): List<StoredTrip> {
        update { }
        return _trips.value.orEmpty()
    }

    /** Saves [summary], prunes to the newest [keep] trips and returns the new id. */
    suspend fun save(summary: TripSummary): String = update {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
        var key = summary.startEpochMs.coerceAtLeast(0)
        while (fileFor(key.toString()).exists()) key++
        val target = fileFor(key.toString())
        val temp = File(dir, target.name + ".tmp")
        temp.writeText(TripCodec.encode(summary))
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Cannot write $target")
        }
        files().drop(keep).forEach { (_, file) -> file.delete() }
        key.toString()
    }

    suspend fun load(id: String): TripSummary? = withContext(io) {
        mutex.withLock { readFile(fileFor(id)) }
    }

    suspend fun delete(id: String) {
        update { fileFor(id).delete() }
    }

    suspend fun deleteAll() {
        update { files().forEach { (_, file) -> file.delete() } }
    }

    /** Runs [block] under the lock on the IO context, then publishes the folder's trips. */
    private suspend fun <T> update(block: () -> T): T = withContext(io) {
        mutex.withLock {
            try {
                block()
            } finally {
                _trips.value = files().mapNotNull { (key, file) -> readFile(file)?.let { StoredTrip(key.toString(), it) } }
            }
        }
    }

    private fun readFile(file: File): TripSummary? =
        try {
            if (file.isFile) TripCodec.decode(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    /** Trip files, newest first. */
    private fun files(): List<Pair<Long, File>> =
        dir.listFiles().orEmpty()
            .mapNotNull { file -> NAME.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull()?.let { it to file } }
            .sortedByDescending { it.first }

    private fun fileFor(id: String): File {
        require(id.isNotEmpty() && id.all { it in '0'..'9' }) { "Bad trip id" }
        return File(dir, "trip-$id.txt")
    }

    companion object {
        const val MAX_TRIPS = 50
        private val NAME = Regex("trip-(\\d+)\\.txt")
    }
}
