package app.plainoss.arruler.state

import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.HistoryLimit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementPresets
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.RulerStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemoryRulerStorage(
    history: List<MeasurementRecord> = emptyList(),
    limit: Int? = HistoryLimit.DEFAULT_RECORDS,
) : RulerStorage {
    private var records = history
    private var chosenLimit = limit

    override val needsHistoryLimitChoice: Boolean
        get() = chosenLimit == null && records.size > HistoryLimit.DEFAULT_RECORDS
    override val historyLimit: Int
        get() = chosenLimit ?: HistoryLimit.DEFAULT_RECORDS
    override var unit: DistanceUnit = DistanceUnit.METERS
    override var angleUnit: AngleUnit = AngleUnit.DEGREES
    override var permissionAsked: Boolean = false

    override fun loadHistory(): List<MeasurementRecord> = records

    override fun saveHistory(records: List<MeasurementRecord>, limit: Int?): List<MeasurementRecord> {
        require(limit == null || limit in HistoryLimit.CHOICES)
        val preserveLegacy = limit == null && needsHistoryLimitChoice
        val retained = records.take(if (preserveLegacy) HistoryLimit.MAX_RECORDS else limit ?: historyLimit)
        if (!preserveLegacy) chosenLimit = limit ?: historyLimit
        this.records = retained
        return retained
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RulerStoreTest {
    private fun record(id: String) = MeasurementRecord(
        id = id,
        timestamp = 1_700_000_000_000L,
        mode = MeasurementMode.DISTANCE,
        value = 1.5,
        unit = DistanceUnit.METERS,
        angleUnit = AngleUnit.DEGREES,
        points = listOf(Point3D.ZERO, Point3D(1.5, 0.0, 0.0)),
        label = "Record $id",
    )

    @Test
    fun unitAndModeChangesPersistAndResetModeState() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage()
        val store = RulerStore(storage, developerTools = true, ioDispatcher = dispatcher, scope = backgroundScope)
        val effects = mutableListOf<RulerUiEffect>()
        val job = backgroundScope.launch(dispatcher) { store.effects.toList(effects) }

        store.dispatch(RulerUiAction.SelectUnit(DistanceUnit.FEET))
        assertEquals(DistanceUnit.FEET, store.state.value.unit)
        assertEquals(DistanceUnit.FEET, storage.unit)
        assertNull(store.state.value.activeSheet)

        store.dispatch(RulerUiAction.SelectAngleUnit(AngleUnit.RADIANS))
        assertEquals(AngleUnit.RADIANS, store.state.value.angleUnit)
        assertEquals(AngleUnit.RADIANS, storage.angleUnit)

        store.dispatch(RulerUiAction.ToggleDetails)
        assertTrue(store.state.value.detailsExpanded)
        store.dispatch(RulerUiAction.SelectMode(MeasurementMode.AREA))
        assertEquals(MeasurementMode.AREA, store.state.value.mode)
        assertFalse(store.state.value.detailsExpanded)
        assertTrue(effects.contains(RulerUiEffect.ArModeChanged(MeasurementMode.AREA)))
        assertTrue(effects.contains(RulerUiEffect.ArClear))

        job.cancel()
        store.close()
    }

    @Test
    fun loweringHistoryLimitPromptsConfirmationBeforeTrimming() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage(List(30) { record("r$it") }, limit = 50)
        val store = RulerStore(
            storage = storage,
            ioDispatcher = dispatcher,
            scope = CoroutineScope(coroutineContext + SupervisorJob()),
        )

        store.dispatch(RulerUiAction.SelectHistoryLimit(20))
        assertEquals(20, store.state.value.pendingLimit)
        assertEquals(30, store.state.value.history.size)

        store.dispatch(RulerUiAction.DismissHistoryLimit)
        assertNull(store.state.value.pendingLimit)
        assertEquals(30, store.state.value.history.size)

        store.dispatch(RulerUiAction.SelectHistoryLimit(20))
        store.dispatch(RulerUiAction.ConfirmHistoryLimit)
        advanceUntilIdle()
        assertNull(store.state.value.pendingLimit)
        assertEquals(20, store.state.value.history.size)
        assertEquals(20, store.state.value.historyLimit)

        store.close()
    }

    @Test
    fun legacyHistoryBlocksSaveUntilLimitChosen() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage(List(25) { record("r$it") }, limit = null)
        val store = RulerStore(storage, developerTools = true, ioDispatcher = dispatcher, scope = backgroundScope)
        val effects = mutableListOf<RulerUiEffect>()
        val job = backgroundScope.launch(dispatcher) { store.effects.toList(effects) }

        assertTrue(store.state.value.needsHistoryLimitChoice)
        store.dispatch(RulerUiAction.LoadPreset(MeasurementPresets.room))
        store.dispatch(RulerUiAction.RequestSave)

        assertEquals(RulerSheet.SETTINGS, store.state.value.activeSheet)
        assertFalse(store.state.value.saving)
        assertTrue(effects.contains(RulerUiEffect.ShowMessage(ArText.HistoryChooseLimitFirst)))

        job.cancel()
        store.close()
    }

    @Test
    fun cameraUnauthorizedRoutesPrimaryActionToOpenAppSettings() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage()
        val store = RulerStore(storage, ioDispatcher = dispatcher, scope = backgroundScope)
        val effects = mutableListOf<RulerUiEffect>()
        val job = backgroundScope.launch(dispatcher) { store.effects.toList(effects) }

        store.dispatch(RulerUiAction.OnCameraError(ArText.ArErrorCameraDisabled, unauthorized = true))
        assertTrue(store.state.value.cameraUnauthorized)

        store.dispatch(RulerUiAction.RequestCameraPermission)
        store.dispatch(RulerUiAction.RetryCamera)
        assertEquals(
            listOf(RulerUiEffect.OpenAppSettings, RulerUiEffect.OpenAppSettings),
            effects.filterIsInstance<RulerUiEffect.OpenAppSettings>(),
        )

        store.dispatch(RulerUiAction.OnPermissionResult(granted = true))
        assertTrue(store.state.value.cameraGranted)
        assertFalse(store.state.value.cameraUnauthorized)
        assertNull(store.state.value.cameraError)

        job.cancel()
        store.close()
    }

    @Test
    fun practiceModeCanAddCloseUndoAndClear() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage()
        val store = RulerStore(storage, developerTools = true, ioDispatcher = dispatcher, scope = backgroundScope)

        store.dispatch(RulerUiAction.SetPracticeEnabled(true))
        store.dispatch(RulerUiAction.SelectMode(MeasurementMode.AREA))
        store.dispatch(RulerUiAction.PracticeTap(Point3D.ZERO))
        store.dispatch(RulerUiAction.PracticeTap(Point3D(3.0, 0.0, 0.0)))
        store.dispatch(RulerUiAction.PracticeTap(Point3D(3.0, 0.0, 4.0)))
        assertTrue(store.state.value.snapshot.canCloseArea)

        store.dispatch(RulerUiAction.CloseArea)
        assertTrue(store.state.value.snapshot.areaClosed)
        assertTrue(store.state.value.snapshot.canSave)

        store.dispatch(RulerUiAction.Undo)
        assertFalse(store.state.value.snapshot.areaClosed)
        store.dispatch(RulerUiAction.Clear)
        assertTrue(store.state.value.snapshot.points.isEmpty())

        store.close()
    }

    @Test
    fun frameUpdatesDriveDerivedPreviewAndCanMeasure() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storage = InMemoryRulerStorage()
        val store = RulerStore(storage, initialCameraGranted = true, ioDispatcher = dispatcher, scope = backgroundScope)

        store.dispatch(
            RulerUiAction.OnFrame(
                ArFrame(
                    points = listOf(Point3D.ZERO),
                    target = Point3D(2.0, 0.0, 0.0),
                    tracking = true,
                    anchorsTracking = true,
                    mode = MeasurementMode.DISTANCE,
                )
            )
        )
        assertTrue(store.state.value.canMeasure)
        assertTrue(store.state.value.hasPreview)
        assertEquals(2.0, store.state.value.preview.value, 1e-6)

        store.close()
    }

    @Test
    fun deleteRecordSupportsUndoBeforeCommit() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val initial = listOf(record("a"), record("b"))
        val storage = InMemoryRulerStorage(initial)
        val store = RulerStore(
            storage = storage,
            ioDispatcher = dispatcher,
            scope = CoroutineScope(coroutineContext + SupervisorJob()),
        )

        store.dispatch(RulerUiAction.DeleteRecord("a"))
        assertEquals(listOf("b"), store.state.value.history.map { it.id })
        assertEquals("a", store.state.value.pendingDelete?.id)
        // Not yet persisted while Undo window is open.
        assertEquals(listOf("a", "b"), storage.loadHistory().map { it.id })

        store.dispatch(RulerUiAction.UndoDeleteRecord)
        assertEquals(listOf("a", "b"), store.state.value.history.map { it.id })
        assertNull(store.state.value.pendingDelete)

        store.dispatch(RulerUiAction.DeleteRecord("b"))
        advanceUntilIdle()
        assertEquals(listOf("a"), store.state.value.history.map { it.id })
        assertNull(store.state.value.pendingDelete)
        assertEquals(listOf("a"), storage.loadHistory().map { it.id })

        store.close()
    }
}
