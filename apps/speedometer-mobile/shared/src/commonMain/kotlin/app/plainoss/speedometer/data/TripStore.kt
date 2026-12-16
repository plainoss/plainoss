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
import okio.Path.Companion.toPath

/** A saved trip and its id (the start time in epoch milliseconds, as text). */
data class StoredTrip(val id: String, val summary: TripSummary)

/**
 * Trip history: one [TripCodec] text file per trip in [dir] (filesDir/trips on Android),
 * keeping the newest [keep]. Files hold no coordinates. Unreadable files are skipped, never fatal.
 */
class TripStore internal constructor(
    private val dir: Path,
    private val fs: FileSystem = FileSystem.SYSTEM,
    private val io: CoroutineContext = Dispatchers.IO,
    private val keep: Int = MAX_TRIPS,
) {
    /** Creates a trip store backed by the directory at [dirPath]. */
    constructor(dirPath: String, keep: Int = MAX_TRIPS) : this(dirPath.toPath(), FileSystem.SYSTEM, Dispatchers.IO, keep)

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
        fs.createDirectories(dir)
        var key = summary.startEpochMs.coerceAtLeast(0)
        while (fs.exists(fileFor(key.toString()))) key++
        val target = fileFor(key.toString())
        val temp = dir / (target.name + ".tmp")
        try {
            fs.write(temp) { writeUtf8(TripCodec.encode(summary)) }
            fs.atomicMove(temp, target)
        } catch (e: IOException) {
            fs.delete(temp, mustExist = false)
            throw e
        }
        files().drop(keep).forEach { (_, file) -> fs.delete(file, mustExist = false) }
        key.toString()
    }

    suspend fun load(id: String): TripSummary? = withContext(io) {
        mutex.withLock { readFile(fileFor(id)) }
    }

    suspend fun delete(id: String) {
        update { fs.delete(fileFor(id), mustExist = false) }
    }

    suspend fun deleteAll() {
        update { files().forEach { (_, file) -> fs.delete(file, mustExist = false) } }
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
