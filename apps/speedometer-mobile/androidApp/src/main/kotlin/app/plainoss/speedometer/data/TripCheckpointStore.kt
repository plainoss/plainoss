package app.plainoss.speedometer.data

import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripCheckpointCodec
import app.plainoss.speedometer.trip.TripCodec
import app.plainoss.speedometer.trip.TripSummary
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The trip in progress and a finished trip whose summary is still open, saved so both
 * survive the process being killed. Two small text files in [dir] (filesDir/checkpoint):
 * `active.txt` ([TripCheckpointCodec]) and `finished.txt` ([TripCodec]). No coordinates.
 * Writes go to a temp file first and are renamed into place, so a kill mid-write leaves
 * the previous checkpoint. Read errors give null, never an exception.
 */
class TripCheckpointStore(
    private val dir: File,
    private val io: CoroutineContext = Dispatchers.IO,
) {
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
                File(dir, name).takeIf { it.isFile }?.readText()
            } catch (_: IOException) {
                null
            }
        }
    }

    private suspend fun write(name: String, text: String?) = withContext(io) {
        mutex.withLock {
            val target = File(dir, name)
            if (text == null) {
                target.delete()
                return@withLock
            }
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
            val temp = File(dir, "$name.tmp")
            temp.writeText(text)
            if (!temp.renameTo(target)) {
                temp.delete()
                throw IOException("Cannot write $target")
            }
        }
    }

    private companion object {
        const val ACTIVE = "active.txt"
        const val FINISHED = "finished.txt"
    }
}
