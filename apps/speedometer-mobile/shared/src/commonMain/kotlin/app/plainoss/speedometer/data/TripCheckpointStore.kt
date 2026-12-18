package app.plainoss.speedometer.data

import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripCheckpointCodec
import app.plainoss.speedometer.trip.TripCodec
import app.plainoss.speedometer.trip.TripSummary
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath

/**
 * The trip in progress and a finished trip whose summary is still open, saved so both
 * survive the process being killed. Two small text files in [dir] (filesDir/checkpoint on
 * Android): `active.txt` ([TripCheckpointCodec]) and `finished.txt` ([TripCodec]). No
 * coordinates. Writes go to a temp file first and are moved into place, so a kill mid-write
 * leaves the previous checkpoint. Read errors give null, never an exception.
 */
class TripCheckpointStore internal constructor(
    private val dir: Path,
    private val fs: FileSystem = FileSystem.SYSTEM,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    /** Creates a checkpoint store backed by the directory at [dirPath]. */
    constructor(dirPath: String) : this(dirPath.toPath())

    private val mutex = Mutex()

    suspend fun readActive(): TripCheckpoint? = read(ACTIVE)?.let(TripCheckpointCodec::decode)

    suspend fun readFinished(): TripSummary? = read(FINISHED)?.let(TripCodec::decode)

    /** Saves [checkpoint], or deletes the file for null. */
    suspend fun writeActive(checkpoint: TripCheckpoint?) = write(ACTIVE, checkpoint?.let(TripCheckpointCodec::encode))

    /** Saves [summary], or deletes the file for null. */
    suspend fun writeFinished(summary: TripSummary?) = write(FINISHED, summary?.let(TripCodec::encode))

    private suspend fun read(name: String): String? = withContext(io) {
        mutex.withLock {
            try {
                val file = dir / name
                if (fs.metadataOrNull(file)?.isRegularFile == true) fs.read(file) { readUtf8() } else null
            } catch (_: IOException) {
                null
            }
        }
    }

    private suspend fun write(name: String, text: String?) = withContext(io) {
        mutex.withLock {
            val target = dir / name
            if (text == null) {
                fs.delete(target, mustExist = false)
                return@withLock
            }
            fs.createDirectories(dir)
            val temp = dir / "$name.tmp"
            try {
                fs.write(temp) { writeUtf8(text) }
                fs.atomicMove(temp, target)
            } catch (e: IOException) {
                fs.delete(temp, mustExist = false)
                throw e
            }
        }
    }

    private companion object {
        const val ACTIVE = "active.txt"
        const val FINISHED = "finished.txt"
    }
}
