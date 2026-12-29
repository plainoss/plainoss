package app.plainoss.speedometer.data

import app.plainoss.speedometer.core.TripStats
import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripSummary
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath

class TripCheckpointStoreTest {
    private val dir: File = Files.createTempDirectory("checkpoint").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private val checkpoint = TripCheckpoint(
        paused = true,
        startEpochMs = 1_800_000_000_000,
        savedAtEpochMs = 1_800_000_600_000,
        spanMs = 600_000,
        stats = TripStats(distanceM = 4_321.5, movingMs = 500_000, elapsedMs = 590_000, maxMps = 22.5, maxAtOffsetMs = 30_000),
        bucketMs = 1_000,
        series = listOf(SeriesPoint(0, 1.0, 2.0, 1.5, count = 2)),
        overLimit = emptyList(),
    )

    private val summary = TripSummary(1_800_000_000_000, 1_800_000_600_000, 590_000, 500_000, 4_321.5, 22.5)

    @Test
    fun writesReadsAndClearsBothFiles() = runTest {
        val store = TripCheckpointStore(File(dir, "checkpoint").toOkioPath(), io = StandardTestDispatcher(testScheduler))
        assertNull(store.readActive())
        assertNull(store.readFinished())

        store.writeActive(checkpoint)
        store.writeFinished(summary)
        assertEquals(checkpoint, store.readActive())
        assertEquals(summary, store.readFinished())
        assertFalse(File(dir, "checkpoint/active.txt.tmp").exists())

        store.writeActive(null)
        assertNull(store.readActive())
        assertEquals(summary, store.readFinished(), "independent files")
        store.writeFinished(null)
        assertNull(store.readFinished())
    }

    @Test
    fun corruptFilesReadAsNothing() = runTest {
        val store = TripCheckpointStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        File(dir, "active.txt").writeText("speedometer-active-trip 1\nstart=oops\n")
        File(dir, "finished.txt").writeText("\u0000\u0001")
        assertNull(store.readActive())
        assertNull(store.readFinished())
    }
}
