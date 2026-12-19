package app.plainoss.speedometer.data

import app.plainoss.speedometer.trip.TripCodec
import app.plainoss.speedometer.trip.TripSummary
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path

/** A saved trip and its id (the start time in epoch milliseconds, as text). */
data class StoredTrip(val id: String, val summary: TripSummary)

/**
 * Trip history: one [TripCodec] text file per trip in [dir] (filesDir/trips on Android),
 * keeping the newest [keep]. Files hold no coordinates. Unreadable files are skipped, never fatal.
 */
class TripStore(
    private val dir: Path,
    private val fs: FileSystem = FileSystem.SYSTEM,
    private val io: CoroutineContext = Dispatchers.IO,
    private val keep: Int = MAX_TRIPS,
) {
    private val mutex = Mutex()
    private val _trips = MutableStateFlow<List<StoredTrip>?>(null)

    /** Newest first; null until [refresh] or a write has read the folder. */
    val trips: StateFlow<List<StoredTrip>?> = _trips.asStateFlow()

    /** Reads the folder and publishes [trips]. */
    suspend fun refresh(): List<StoredTrip> = withContext(io) {
        mutex.withLock {
            loadAll().also { _trips.value = it }
        }
    }

    /** Saves [summary], prunes to the newest [keep] trips and returns the new id. */
    suspend fun save(summary: TripSummary): String = withContext(io) {
        mutex.withLock {
            fs.createDirectories(dir)
            var key = summary.startEpochMs.coerceAtLeast(0)
            while (fs.exists(fileFor(key.toString()))) key++
            val id = key.toString()
            val target = fileFor(id)
            val temp = dir / (target.name + ".tmp")
            try {
                fs.write(temp) { writeUtf8(TripCodec.encode(summary)) }
                fs.atomicMove(temp, target)
            } catch (e: IOException) {
                fs.delete(temp, mustExist = false)
                throw e
            }
            files().drop(keep).forEach { (_, file) -> fs.delete(file, mustExist = false) }
            val current = _trips.value
            _trips.value = if (current != null) {
                (current + StoredTrip(id, summary))
                    .sortedByDescending { it.id.toLongOrNull() ?: 0L }
                    .take(keep)
            } else {
                loadAll()
            }
            id
        }
    }

    suspend fun load(id: String): TripSummary? = withContext(io) {
        mutex.withLock { readFile(fileFor(id)) }
    }

    suspend fun delete(id: String) = withContext(io) {
        mutex.withLock {
            fs.delete(fileFor(id), mustExist = false)
            val current = _trips.value
            _trips.value = if (current != null) {
                current.filterNot { it.id == id }
            } else {
                loadAll()
            }
        }
    }

    suspend fun deleteAll() = withContext(io) {
        mutex.withLock {
            files().forEach { (_, file) -> fs.delete(file, mustExist = false) }
            _trips.value = emptyList()
        }
    }

    private fun loadAll(): List<StoredTrip> =
        files().mapNotNull { (key, file) -> readFile(file)?.let { StoredTrip(key.toString(), it) } }

    private fun readFile(file: Path): TripSummary? =
        try {
            if (fs.metadataOrNull(file)?.isRegularFile == true) TripCodec.decode(fs.read(file) { readUtf8() }) else null
        } catch (_: IOException) {
            null
        }

    /** Trip files, newest first. */
    private fun files(): List<Pair<Long, Path>> =
        (fs.listOrNull(dir) ?: emptyList())
            .mapNotNull { file -> NAME.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull()?.let { it to file } }
            .sortedByDescending { it.first }

    private fun fileFor(id: String): Path {
        require(id.isNotEmpty() && id.all { it in '0'..'9' }) { "Bad trip id" }
        return dir / "trip-$id.txt"
    }

    companion object {
        const val MAX_TRIPS = 50
        private val NAME = Regex("trip-(\\d+)\\.txt")
    }
}
