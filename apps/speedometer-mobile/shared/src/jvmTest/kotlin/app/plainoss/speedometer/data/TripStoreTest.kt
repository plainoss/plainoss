package app.plainoss.speedometer.data

import app.plainoss.speedometer.trip.OverLimitSegment
import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripSummary
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath

class TripStoreTest {
    private val dir: File = Files.createTempDirectory("trips").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun trip(start: Long, distance: Double = 1234.5) = TripSummary(
        startEpochMs = start,
        endEpochMs = start + 600_000,
        durationMs = 600_000,
        movingMs = 540_000,
        distanceM = distance,
        maxMps = 25.0,
        maxAtOffsetMs = 120_000,
        limitMps = 22.22,
        series = listOf(SeriesPoint(0, 10.0, 12.0, 11.0), SeriesPoint(1000, 12.0, 25.0, 20.0)),
        overLimit = listOf(OverLimitSegment(100_000, 130_000)),
    )

    @Test
    fun savesLoadsAndListsNewestFirst() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        val older = store.save(trip(1_700_000_000_000))
        val newer = store.save(trip(1_700_000_900_000, distance = 50.0))

        assertEquals(listOf(newer, older), store.trips.value?.map { it.id })
        val loaded = store.load(older)
        assertEquals(1234.5, loaded?.distanceM)
        assertEquals(1, loaded?.overLimit?.size)
        assertEquals(listOf(newer, older), store.refresh().map { it.id })
    }

    @Test
    fun keepsOnlyTheNewest() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler), keep = 50)
        repeat(55) { store.save(trip(1_000_000L + it * 1000L)) }
        val trips = store.refresh()
        assertEquals(50, trips.size)
        assertEquals((1_000_000L + 54_000L).toString(), trips.first().id)
        assertEquals((1_000_000L + 5_000L).toString(), trips.last().id)
        assertEquals(50, dir.listFiles()!!.count { it.name.endsWith(".txt") })
    }

    @Test
    fun sameStartTimeGetsItsOwnFile() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        val a = store.save(trip(5_000))
        val b = store.save(trip(5_000))
        assertTrue(a != b)
        assertEquals(2, store.refresh().size)
    }

    @Test
    fun deleteRemovesTheTrip() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        val id = store.save(trip(7_000))
        store.delete(id)
        assertNull(store.load(id))
        assertEquals(emptyList(), store.refresh())
    }

    @Test
    fun corruptOrForeignFilesAreSkipped() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        store.save(trip(9_000))
        File(dir, "trip-8000.txt").writeText("not a trip")
        File(dir, "notes.txt").writeText("hello")
        val trips = store.refresh()
        assertEquals(listOf("9000"), trips.map { it.id })
    }

    @Test
    fun rejectsIdsThatAreNotTripIds() = runTest {
        val store = TripStore(dir.toOkioPath(), io = StandardTestDispatcher(testScheduler))
        assertFailsWith<IllegalArgumentException> { store.delete("../settings") }
    }
}
