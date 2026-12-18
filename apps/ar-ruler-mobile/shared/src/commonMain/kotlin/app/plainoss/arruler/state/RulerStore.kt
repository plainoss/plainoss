package app.plainoss.arruler.state

import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.HistoryLimit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementPreset
import app.plainoss.arruler.core.MeasurementProjection
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.MeasurementSnapshot
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.RulerStorage
import app.plainoss.arruler.core.ViewportRect
import app.plainoss.arruler.core.instruction
import app.plainoss.arruler.core.measurementNotice
import app.plainoss.arruler.core.projectMeasurement
import app.plainoss.arruler.core.snapToGrid
import app.plainoss.foundation.mvi.BaseStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RulerSheet {
    HISTORY,
    UNITS,
    SETTINGS,
}

enum class RulerHaptic {
    POINT_PLACED,
    SELECTION_CHANGED,
    SAVED,
}

data class RulerUiState(
    val mode: MeasurementMode = MeasurementMode.DISTANCE,
    val unit: DistanceUnit = DistanceUnit.METERS,
    val angleUnit: AngleUnit = AngleUnit.DEGREES,
    val history: List<MeasurementRecord> = emptyList(),
    val historyLimit: Int = HistoryLimit.DEFAULT_RECORDS,
    val needsHistoryLimitChoice: Boolean = false,
    val pendingLimit: Int? = null,
    val saving: Boolean = false,
    val sharingPhoto: Boolean = false,
    val photoShareError: Boolean = false,
    val cameraGranted: Boolean = false,
    val permissionAsked: Boolean = false,
    val cameraError: ArText? = null,
    val cameraUnauthorized: Boolean = false,
    val frame: ArFrame = ArFrame(),
    val developerTools: Boolean = false,
    val practiceEnabled: Boolean = false,
    val practiceSnapshot: MeasurementSnapshot = MeasurementSnapshot(),
    val practiceSelectedPoint: Int? = null,
    val practiceBounds: List<Point3D> = emptyList(),
    val practiceTarget: Point3D = Point3D.ZERO,
    val snapToGrid: Boolean = true,
    val activeSheet: RulerSheet? = null,
    val detailsExpanded: Boolean = false,
    val showClearHistoryConfirm: Boolean = false,
    val pendingDelete: MeasurementRecord? = null,
) {
    val isPractice: Boolean
        get() = developerTools && practiceEnabled

    val snapshot: MeasurementSnapshot
        get() =
            if (isPractice) practiceSnapshot
            else
                MeasurementSnapshot(
                    mode = mode,
                    points = if (frame.mode == mode) frame.points else emptyList(),
                    areaClosed = frame.mode == mode && frame.areaClosed,
                )

    val canMeasure: Boolean
        get() =
            isPractice ||
                (cameraGranted &&
                    cameraError == null &&
                    frame.mode == mode &&
                    frame.tracking &&
                    frame.anchorsTracking)

    val target: Point3D?
        get() = if (isPractice) practiceTarget else frame.target

    val selectedPoint: Int?
        get() = if (isPractice) practiceSelectedPoint else frame.selectedPointIndex

    val preview: MeasurementSnapshot
        get() {
            val current = snapshot
            val selected = selectedPoint
            val aim = target
            return if (!isPractice && selected != null && aim != null && canMeasure) {
                current.movePoint(selected, aim)
            } else if (
                !isPractice &&
                    !current.isComplete &&
                    current.points.isNotEmpty() &&
                    aim != null &&
                    canMeasure
            ) {
                current.addPoint(aim)
            } else {
                current
            }
        }

    val hasPreview: Boolean
        get() = preview != snapshot

    val canAdd: Boolean
        get() = canMeasure && target != null

    val guidance: ArText?
        get() =
            if (isPractice) null
            else if (!snapshot.canSave || mode == MeasurementMode.DISTANCE) {
                instruction(snapshot, frame)
            } else {
                null
            }

    fun overlayProjection(minimumLengthPixels: Double): MeasurementProjection =
        projectMeasurement(
            mode = mode,
            points = if (frame.mode == mode) frame.clipPoints else emptyList(),
            width = frame.width,
            height = frame.height,
            target = if (frame.mode == mode) frame.targetClipPoint else null,
            preview = hasPreview,
            selectedPointIndex = selectedPoint,
            minimumLengthPixels = minimumLengthPixels,
            areaClosed = snapshot.areaClosed,
        )

    fun cameraProjection(viewingArea: ViewportRect, minimumLengthPixels: Double): MeasurementProjection =
        projectMeasurement(
            mode = mode,
            points = if (frame.mode == mode) frame.clipPoints else emptyList(),
            width = frame.width,
            height = frame.height,
            target = if (frame.mode == mode) frame.targetClipPoint else null,
            preview = hasPreview,
            selectedPointIndex = selectedPoint,
            viewingArea = viewingArea,
            minimumLengthPixels = minimumLengthPixels,
            areaClosed = snapshot.areaClosed,
        )

    fun deriveNotice(
        overlayProjection: MeasurementProjection,
        cameraProjection: MeasurementProjection,
    ): ArText? =
        measurementNotice(
            practice = isPractice,
            snapshot = snapshot,
            canMeasure = canMeasure,
            overlayProjection = overlayProjection,
            cameraProjection = cameraProjection,
            previewValue = preview.value,
        )
}

sealed interface RulerUiAction {
    data class SelectMode(val mode: MeasurementMode) : RulerUiAction
    data class SelectUnit(val unit: DistanceUnit) : RulerUiAction
    data class SelectAngleUnit(val angleUnit: AngleUnit) : RulerUiAction
    data object ToggleDetails : RulerUiAction
    data class SetDetailsExpanded(val expanded: Boolean) : RulerUiAction
    data class OpenSheet(val sheet: RulerSheet?) : RulerUiAction
    data class SetPracticeEnabled(val enabled: Boolean) : RulerUiAction
    data class SetSnapToGrid(val snap: Boolean) : RulerUiAction
    data class LoadPreset(val preset: MeasurementPreset) : RulerUiAction
    data class PracticeTap(val point: Point3D) : RulerUiAction
    data object AddPoint : RulerUiAction
    data class TapPoint(val x: Float, val y: Float) : RulerUiAction
    data object CloseArea : RulerUiAction
    data object Undo : RulerUiAction
    data object Clear : RulerUiAction
    data class SelectPoint(val index: Int) : RulerUiAction
    data object CancelPointMove : RulerUiAction
    data object RequestSave : RulerUiAction
    data class SaveSucceeded(val history: List<MeasurementRecord>, val formatted: String) : RulerUiAction
    data object SaveFailed : RulerUiAction
    data class CopyText(val text: String) : RulerUiAction
    data class ShareText(val text: String) : RulerUiAction
    data class SharePhoto(val record: MeasurementRecord) : RulerUiAction
    data class SetSharingPhoto(val sharing: Boolean) : RulerUiAction
    data object SharePhotoFailed : RulerUiAction
    data object DismissPhotoShareError : RulerUiAction
    data class RenameRecord(val id: String, val name: String) : RulerUiAction
    data class DeleteRecord(val id: String) : RulerUiAction
    data object UndoDeleteRecord : RulerUiAction
    data object RequestClearHistory : RulerUiAction
    data object ConfirmClearHistory : RulerUiAction
    data object DismissClearHistory : RulerUiAction
    data class SelectHistoryLimit(val limit: Int) : RulerUiAction
    data object ConfirmHistoryLimit : RulerUiAction
    data object DismissHistoryLimit : RulerUiAction
    data class OnFrame(val frame: ArFrame) : RulerUiAction
    data class OnCameraError(val error: ArText?, val unauthorized: Boolean = false) : RulerUiAction
    data class OnPermissionResult(val granted: Boolean, val asked: Boolean = true) : RulerUiAction
    data object RequestCameraPermission : RulerUiAction
    data object RetryCamera : RulerUiAction
    data object OpenAppSettings : RulerUiAction
    data object ReloadStorage : RulerUiAction
}

sealed interface RulerUiEffect {
    data class ShowMessage(val message: ArText) : RulerUiEffect
    data class CopyToClipboard(val text: String, val label: ArText) : RulerUiEffect
    data class ShareText(val text: String) : RulerUiEffect
    data class SharePhoto(val record: MeasurementRecord) : RulerUiEffect
    data class Haptic(val kind: RulerHaptic) : RulerUiEffect
    data object CaptureAndSave : RulerUiEffect
    data class ArModeChanged(val mode: MeasurementMode) : RulerUiEffect
    data object ArAddPointCenter : RulerUiEffect
    data class ArAddPointAt(val x: Float, val y: Float) : RulerUiEffect
    data object ArCloseArea : RulerUiEffect
    data object ArUndo : RulerUiEffect
    data object ArClear : RulerUiEffect
    data class ArSelectPoint(val index: Int) : RulerUiEffect
    data object ArCancelSelection : RulerUiEffect
    data object RequestCameraPermission : RulerUiEffect
    data object RetryCamera : RulerUiEffect
    data object OpenAppSettings : RulerUiEffect
}

class RulerStore(
    private val storage: RulerStorage,
    developerTools: Boolean = false,
    initialCameraGranted: Boolean = false,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : BaseStore<RulerUiState, RulerUiAction, RulerUiEffect>(
    initialState = RulerUiState(
        unit = storage.unit,
        angleUnit = storage.angleUnit,
        history = storage.loadHistory(),
        historyLimit = storage.historyLimit,
        needsHistoryLimitChoice = storage.needsHistoryLimitChoice,
        cameraGranted = initialCameraGranted,
        permissionAsked = storage.permissionAsked,
        developerTools = developerTools,
    ),
    scope = scope,
) {
    private data class PendingDeletion(
        val record: MeasurementRecord,
        val index: Int,
        val job: Job,
    )

    private var pendingDeletion: PendingDeletion? = null

    override fun handle(action: RulerUiAction) {
        when (action) {
            is RulerUiAction.SelectMode -> {
                if (action.mode != currentState.mode) {
                    updateState {
                        it.copy(
                            mode = action.mode,
                            detailsExpanded = false,
                            practiceSnapshot = it.practiceSnapshot.withMode(action.mode),
                            practiceBounds = emptyList(),
                            practiceSelectedPoint = null,
                        )
                    }
                    sendEffect(RulerUiEffect.ArModeChanged(action.mode))
                    sendEffect(RulerUiEffect.ArClear)
                    sendEffect(RulerUiEffect.Haptic(RulerHaptic.SELECTION_CHANGED))
                }
            }
            is RulerUiAction.SelectUnit -> {
                storage.unit = action.unit
                updateState { it.copy(unit = action.unit, activeSheet = null) }
            }
            is RulerUiAction.SelectAngleUnit -> {
                storage.angleUnit = action.angleUnit
                updateState { it.copy(angleUnit = action.angleUnit) }
            }
            RulerUiAction.ToggleDetails -> {
                updateState { it.copy(detailsExpanded = !it.detailsExpanded) }
            }
            is RulerUiAction.SetDetailsExpanded -> {
                updateState { it.copy(detailsExpanded = action.expanded) }
            }
            is RulerUiAction.OpenSheet -> {
                if (action.sheet != RulerSheet.HISTORY) {
                    flushPendingDeletion()
                }
                updateState { it.copy(activeSheet = action.sheet) }
            }
            is RulerUiAction.SetPracticeEnabled -> {
                val allowed = currentState.developerTools && action.enabled
                if (allowed != currentState.practiceEnabled) {
                    updateState {
                        it.copy(
                            practiceEnabled = allowed,
                            practiceSelectedPoint = null,
                            frame = if (allowed) it.frame else ArFrame(),
                            activeSheet = if (it.activeSheet == RulerSheet.SETTINGS) null else it.activeSheet,
                        )
                    }
                    sendEffect(RulerUiEffect.ArCancelSelection)
                } else {
                    updateState { it.copy(practiceSelectedPoint = null) }
                    sendEffect(RulerUiEffect.ArCancelSelection)
                }
            }
            is RulerUiAction.SetSnapToGrid -> {
                updateState { it.copy(snapToGrid = action.snap) }
            }
            is RulerUiAction.LoadPreset -> {
                if (currentState.developerTools) {
                    updateState {
                        it.copy(
                            mode = action.preset.mode,
                            detailsExpanded = false,
                            practiceEnabled = true,
                            practiceSnapshot = action.preset.snapshot(),
                            practiceSelectedPoint = null,
                            practiceBounds = action.preset.points,
                            activeSheet = null,
                        )
                    }
                    sendEffect(RulerUiEffect.ArModeChanged(action.preset.mode))
                    sendEffect(RulerUiEffect.ArClear)
                }
            }
            is RulerUiAction.PracticeTap -> {
                if (currentState.isPractice) {
                    val snap = currentState.snapToGrid
                    val targetPoint = if (snap) snapToGrid(action.point) else action.point
                    updateState { state ->
                        val selected = state.practiceSelectedPoint
                        val updated = if (selected != null) {
                            state.practiceSnapshot.movePoint(selected, targetPoint, snap)
                        } else {
                            state.practiceSnapshot.addPoint(targetPoint, snap)
                        }
                        state.copy(
                            practiceTarget = targetPoint,
                            practiceSnapshot = updated,
                            practiceSelectedPoint = null,
                        )
                    }
                    sendEffect(RulerUiEffect.Haptic(RulerHaptic.POINT_PLACED))
                }
            }
            RulerUiAction.AddPoint -> {
                if (currentState.isPractice) {
                    val snap = currentState.snapToGrid
                    updateState { state ->
                        val selected = state.practiceSelectedPoint
                        val updated = if (selected != null) {
                            state.practiceSnapshot.movePoint(selected, state.practiceTarget, snap)
                        } else {
                            state.practiceSnapshot.addPoint(state.practiceTarget, snap)
                        }
                        state.copy(practiceSnapshot = updated, practiceSelectedPoint = null)
                    }
                    sendEffect(RulerUiEffect.Haptic(RulerHaptic.POINT_PLACED))
                } else {
                    sendEffect(RulerUiEffect.ArAddPointCenter)
                }
            }
            is RulerUiAction.TapPoint -> {
                if (!currentState.isPractice && currentState.canMeasure) {
                    sendEffect(RulerUiEffect.ArAddPointAt(action.x, action.y))
                }
            }
            RulerUiAction.CloseArea -> {
                val s = currentState
                if (s.snapshot.canCloseArea && s.canMeasure && s.selectedPoint == null) {
                    if (s.isPractice) {
                        updateState { it.copy(practiceSnapshot = it.practiceSnapshot.closeArea()) }
                    } else {
                        sendEffect(RulerUiEffect.ArCloseArea)
                    }
                    sendEffect(RulerUiEffect.Haptic(RulerHaptic.POINT_PLACED))
                }
            }
            RulerUiAction.Undo -> {
                if (currentState.isPractice) {
                    updateState {
                        it.copy(
                            practiceSnapshot = it.practiceSnapshot.undo(),
                            practiceSelectedPoint = null,
                        )
                    }
                } else {
                    sendEffect(RulerUiEffect.ArUndo)
                }
            }
            RulerUiAction.Clear -> {
                if (currentState.isPractice) {
                    updateState {
                        it.copy(
                            practiceSnapshot = it.practiceSnapshot.clear(),
                            practiceSelectedPoint = null,
                        )
                    }
                } else {
                    sendEffect(RulerUiEffect.ArClear)
                }
            }
            is RulerUiAction.SelectPoint -> {
                val currentSelected = currentState.selectedPoint
                updateState { it.copy(detailsExpanded = false) }
                if (currentSelected == action.index) {
                    handle(RulerUiAction.CancelPointMove)
                } else {
                    if (currentState.isPractice) {
                        updateState { state ->
                            if (action.index in state.practiceSnapshot.points.indices) {
                                state.copy(
                                    practiceSelectedPoint = action.index,
                                    practiceTarget = state.practiceSnapshot.points[action.index],
                                )
                            } else {
                                state
                            }
                        }
                    } else {
                        sendEffect(RulerUiEffect.ArSelectPoint(action.index))
                    }
                    sendEffect(RulerUiEffect.Haptic(RulerHaptic.SELECTION_CHANGED))
                }
            }
            RulerUiAction.CancelPointMove -> {
                if (currentState.isPractice) {
                    updateState { it.copy(practiceSelectedPoint = null) }
                } else {
                    sendEffect(RulerUiEffect.ArCancelSelection)
                }
            }
            RulerUiAction.RequestSave -> {
                val state = currentState
                if (state.needsHistoryLimitChoice) {
                    updateState { it.copy(activeSheet = RulerSheet.SETTINGS) }
                    sendEffect(RulerUiEffect.ShowMessage(ArText.HistoryChooseLimitFirst))
                } else if (!state.saving && state.snapshot.canSave && state.canMeasure && state.selectedPoint == null) {
                    cancelPendingDeletion()
                    updateState { it.copy(saving = true, pendingDelete = null) }
                    sendEffect(RulerUiEffect.CaptureAndSave)
                }
            }
            is RulerUiAction.SaveSucceeded -> {
                updateState { it.copy(saving = false, history = action.history) }
                sendEffect(RulerUiEffect.Haptic(RulerHaptic.SAVED))
                sendEffect(RulerUiEffect.ShowMessage(ArText.MeasureSaved(action.formatted)))
            }
            RulerUiAction.SaveFailed -> {
                updateState { it.copy(saving = false) }
                sendEffect(RulerUiEffect.ShowMessage(ArText.MeasureSaveFailed))
            }
            is RulerUiAction.CopyText -> {
                sendEffect(RulerUiEffect.CopyToClipboard(action.text, ArText.ShareClipLabel))
                sendEffect(RulerUiEffect.ShowMessage(ArText.ShareCopied))
            }
            is RulerUiAction.ShareText -> {
                sendEffect(RulerUiEffect.ShareText(action.text))
            }
            is RulerUiAction.SharePhoto -> {
                if (!currentState.sharingPhoto) {
                    updateState { it.copy(sharingPhoto = true) }
                    sendEffect(RulerUiEffect.SharePhoto(action.record))
                }
            }
            is RulerUiAction.SetSharingPhoto -> {
                updateState { it.copy(sharingPhoto = action.sharing) }
            }
            RulerUiAction.SharePhotoFailed -> {
                updateState { it.copy(sharingPhoto = false, photoShareError = true) }
            }
            RulerUiAction.DismissPhotoShareError -> {
                updateState { it.copy(photoShareError = false) }
            }
            is RulerUiAction.RenameRecord -> {
                val trimmed = action.name.trim()
                if (trimmed.isNotEmpty()) {
                    cancelPendingDeletion()
                    val updated = currentState.history.map {
                        if (it.id == action.id) it.copy(label = trimmed) else it
                    }
                    updateState { it.copy(pendingDelete = null) }
                    persistHistory(updated, limit = null)
                }
            }
            is RulerUiAction.DeleteRecord -> {
                val index = currentState.history.indexOfFirst { it.id == action.id }
                if (index < 0) return
                flushPendingDeletion()
                val target = currentState.history[index]
                val updated = currentState.history.filterNot { it.id == action.id }
                lateinit var job: Job
                job = scope.launch {
                    delay(UNDO_WINDOW_MS)
                    if (pendingDeletion?.job === job) {
                        flushPendingDeletion()
                    }
                }
                pendingDeletion = PendingDeletion(target, index, job)
                updateState { it.copy(history = updated, pendingDelete = target) }
            }
            RulerUiAction.UndoDeleteRecord -> {
                val pending = pendingDeletion ?: return
                pending.job.cancel()
                pendingDeletion = null
                updateState { state ->
                    val restored = state.history.toMutableList()
                    restored.add(pending.index.coerceIn(0, restored.size), pending.record)
                    state.copy(history = restored, pendingDelete = null)
                }
            }
            RulerUiAction.RequestClearHistory -> {
                updateState { it.copy(showClearHistoryConfirm = true) }
            }
            RulerUiAction.ConfirmClearHistory -> {
                cancelPendingDeletion()
                updateState { it.copy(showClearHistoryConfirm = false, pendingDelete = null) }
                persistHistory(emptyList(), limit = null)
            }
            RulerUiAction.DismissClearHistory -> {
                updateState { it.copy(showClearHistoryConfirm = false) }
            }
            is RulerUiAction.SelectHistoryLimit -> {
                if (action.limit in HistoryLimit.CHOICES) {
                    if (currentState.history.size > action.limit) {
                        updateState { it.copy(pendingLimit = action.limit) }
                    } else {
                        cancelPendingDeletion()
                        updateState { it.copy(pendingDelete = null) }
                        persistHistory(currentState.history, limit = action.limit)
                    }
                }
            }
            RulerUiAction.ConfirmHistoryLimit -> {
                val limit = currentState.pendingLimit ?: return
                cancelPendingDeletion()
                updateState { it.copy(pendingDelete = null) }
                persistHistory(currentState.history, limit = limit)
            }
            RulerUiAction.DismissHistoryLimit -> {
                updateState { it.copy(pendingLimit = null) }
            }
            is RulerUiAction.OnFrame -> {
                updateState { it.copy(frame = action.frame) }
            }
            is RulerUiAction.OnCameraError -> {
                updateState {
                    it.copy(
                        cameraError = action.error,
                        cameraUnauthorized = action.unauthorized,
                    )
                }
            }
            is RulerUiAction.OnPermissionResult -> {
                if (action.asked && !currentState.permissionAsked) {
                    storage.permissionAsked = true
                }
                updateState { state ->
                    state.copy(
                        cameraGranted = action.granted,
                        permissionAsked = state.permissionAsked || action.asked,
                        cameraUnauthorized = if (action.granted) false else state.cameraUnauthorized,
                        cameraError = if (action.granted && state.cameraUnauthorized) null else state.cameraError,
                    )
                }
            }
            RulerUiAction.RequestCameraPermission -> {
                if (currentState.cameraUnauthorized) {
                    sendEffect(RulerUiEffect.OpenAppSettings)
                } else {
                    storage.permissionAsked = true
                    updateState { it.copy(permissionAsked = true) }
                    sendEffect(RulerUiEffect.RequestCameraPermission)
                }
            }
            RulerUiAction.RetryCamera -> {
                if (currentState.cameraUnauthorized) {
                    sendEffect(RulerUiEffect.OpenAppSettings)
                } else {
                    updateState { it.copy(cameraError = null, cameraUnauthorized = false) }
                    sendEffect(RulerUiEffect.RetryCamera)
                }
            }
            RulerUiAction.OpenAppSettings -> {
                sendEffect(RulerUiEffect.OpenAppSettings)
            }
            RulerUiAction.ReloadStorage -> {
                cancelPendingDeletion()
                updateState {
                    it.copy(
                        unit = storage.unit,
                        angleUnit = storage.angleUnit,
                        history = storage.loadHistory(),
                        historyLimit = storage.historyLimit,
                        needsHistoryLimitChoice = storage.needsHistoryLimitChoice,
                        permissionAsked = storage.permissionAsked,
                        pendingDelete = null,
                    )
                }
            }
        }
    }

    private fun cancelPendingDeletion() {
        pendingDeletion?.job?.cancel()
        pendingDeletion = null
    }

    private fun flushPendingDeletion() {
        val pending = pendingDeletion ?: return
        pending.job.cancel()
        pendingDeletion = null
        val snapshot = currentState.history
        updateState { it.copy(pendingDelete = null) }
        persistHistory(snapshot, limit = null)
    }

    companion object {
        const val UNDO_WINDOW_MS: Long = 6_000L
    }

    private fun persistHistory(records: List<MeasurementRecord>, limit: Int?) {
        if (currentState.saving) return
        updateState { it.copy(saving = true) }
        scope.launch {
            try {
                val saved = withContext(ioDispatcher) { storage.saveHistory(records, limit) }
                updateState {
                    it.copy(
                        history = saved,
                        historyLimit = storage.historyLimit,
                        needsHistoryLimitChoice = storage.needsHistoryLimitChoice,
                        pendingLimit = null,
                        saving = false,
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                updateState { it.copy(saving = false) }
                sendEffect(RulerUiEffect.ShowMessage(ArText.HistoryUpdateFailed))
            }
        }
    }
}
