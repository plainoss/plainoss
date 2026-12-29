@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.plainoss.arruler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.R
import androidx.activity.compose.BackHandler
import app.plainoss.arruler.UiText
import app.plainoss.arruler.resolve
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.*
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.platform.LocalRulerPlatform
import androidx.compose.ui.platform.LocalUriHandler
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The measuring screen with its history, units and settings sheets. The AR session, storage and
 * sharing come from [LocalRulerPlatform]; the app owns camera permission and session lifecycle
 * and passes their state in.
 */
@OptIn(ExperimentalUuidApi::class)
@Composable
fun RulerApp(
    frame: ArFrame,
    cameraGranted: Boolean,
    cameraError: UiText?,
    practiceEnabled: Boolean,
    onPermissionResult: (Boolean) -> Unit,
    onPracticeChange: (Boolean) -> Unit,
    onRetryCamera: () -> Unit,
    skipInitialPermissionPrompt: Boolean = false,
) {
    val platform = LocalRulerPlatform.current
    val controller = platform.ar
    val store = platform.store
    val sharing = platform.sharing
    val practice = platform.developerTools && practiceEnabled
    MaterialTheme(colorScheme = RulerColors) {
        val uriHandler = LocalUriHandler.current
        val haptics = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        var mode by rememberSaveable { mutableStateOf(MeasurementMode.DISTANCE) }
        var unit by remember { mutableStateOf(store.unit) }
        var angleUnit by remember { mutableStateOf(store.angleUnit) }
        var history by remember { mutableStateOf(store.loadHistory()) }
        var historyLimit by remember { mutableIntStateOf(store.historyLimit) }
        var choosingInitialLimit by remember { mutableStateOf(store.needsHistoryLimitChoice) }
        var pendingLimit by remember { mutableStateOf<Int?>(null) }
        var saving by remember { mutableStateOf(false) }
        var sharingPhoto by remember { mutableStateOf(false) }
        var photoShareError by remember { mutableStateOf(false) }
        val photoDensity = LocalDensity.current
        val resources = LocalResources.current
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        var practiceSnapshot by remember { mutableStateOf(MeasurementSnapshot(mode)) }
        var practiceSelectedPoint by remember { mutableStateOf<Int?>(null) }
        var practiceBounds by remember { mutableStateOf<List<Point3D>>(emptyList()) }
        var practiceTarget by remember { mutableStateOf(Point3D(0.0, 0.0, 0.0)) }
        var snap by rememberSaveable { mutableStateOf(true) }
        var sheet by rememberSaveable { mutableStateOf<String?>(null) }
        var detailsExpanded by rememberSaveable { mutableStateOf(false) }
        var showClearHistory by remember { mutableStateOf(false) }
        var viewportSize by remember { mutableStateOf(IntSize.Zero) }
        var cameraTop by remember { mutableFloatStateOf(0f) }
        var cameraBottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }
        var permissionAttempted by remember { mutableStateOf(store.permissionAsked) }
        val permission =
            platform.rememberCameraPermissionRequest { granted ->
                permissionAttempted = true
                onPermissionResult(granted)
            }
        fun requestCamera() {
            store.permissionAsked = true
            permission()
        }
        LaunchedEffect(Unit) {
            if (!skipInitialPermissionPrompt && !cameraGranted && !store.permissionAsked) requestCamera()
        }
        LaunchedEffect(mode) { controller.mode = mode }
        val snapshot =
            if (practice) practiceSnapshot
            else
                MeasurementSnapshot(
                    mode,
                    if (frame.mode == mode) frame.points else emptyList(),
                    areaClosed = frame.mode == mode && frame.areaClosed,
                )
        val canMeasure =
            practice ||
                (cameraGranted &&
                    cameraError == null &&
                    frame.mode == mode &&
                    frame.tracking &&
                    frame.anchorsTracking)
        val target = if (practice) practiceTarget else frame.target
        val selectedPoint = if (practice) practiceSelectedPoint else frame.selectedPointIndex
        val preview =
            if (!practice && selectedPoint != null && target != null && canMeasure) {
                snapshot.movePoint(selectedPoint, target)
            } else if (
                !practice &&
                    !snapshot.isComplete &&
                    snapshot.points.isNotEmpty() &&
                    target != null &&
                    canMeasure
            ) {
                snapshot.addPoint(target)
            } else snapshot
        val hasPreview = preview != snapshot
        val viewportScaleY =
            if (viewportSize.height > 0) frame.height.toDouble() / viewportSize.height else 1.0
        // Draw across the full camera viewport, beneath the UI. The exposed camera area is only
        // for guidance, hit testing, and readable label placement; it never shortens drawn lines.
        val viewingArea =
            ViewportRect(
                0.0,
                cameraTop * viewportScaleY,
                frame.width.toDouble(),
                minOf(cameraBottom * viewportScaleY, frame.height.toDouble()),
            )
        val minimumLineLength = with(LocalDensity.current) { 6.dp.toPx().toDouble() }
        val fullViewport =
            ViewportRect(0.0, 0.0, frame.width.toDouble(), frame.height.toDouble())
        val overlayProjection =
            remember(practice, frame, mode, hasPreview, minimumLineLength, selectedPoint, snapshot.areaClosed) {
                if (practice) {
                    MeasurementProjection(emptyList(), emptyList(), isOutsideView = false, isEdgeOn = false)
                } else {
                    projectMeasurement(
                        mode = mode,
                        points = if (frame.mode == mode) frame.clipPoints else emptyList(),
                        width = frame.width,
                        height = frame.height,
                        target = if (frame.mode == mode) frame.targetClipPoint else null,
                        preview = hasPreview,
                        selectedPointIndex = selectedPoint,
                        minimumLengthPixels = minimumLineLength,
                        areaClosed = snapshot.areaClosed,
                    )
                }
            }
        val cameraProjection =
            remember(
                practice,
                frame,
                mode,
                hasPreview,
                viewingArea,
                fullViewport,
                overlayProjection,
                minimumLineLength,
                selectedPoint,
                snapshot.areaClosed,
            ) {
                if (practice || viewingArea == fullViewport) {
                    overlayProjection
                } else {
                    projectMeasurement(
                        mode = mode,
                        points = if (frame.mode == mode) frame.clipPoints else emptyList(),
                        width = frame.width,
                        height = frame.height,
                        target = if (frame.mode == mode) frame.targetClipPoint else null,
                        preview = hasPreview,
                        selectedPointIndex = selectedPoint,
                        viewingArea = viewingArea,
                        minimumLengthPixels = minimumLineLength,
                        areaClosed = snapshot.areaClosed,
                    )
                }
            }
        val measurementNotice =
            when {
                !practice &&
                    (frame.status.resource == R.string.ar_place_max_points ||
                        frame.status.resource == R.string.ar_place_limit_reached) ->
                    frame.status.resolve()
                snapshot.points.size >= 128 && selectedPoint == null && mode != MeasurementMode.AREA ->
                    stringResource(R.string.ar_place_max_points, "128")
                practice || snapshot.points.isEmpty() -> null
                !canMeasure ->
                    if (snapshot.isReady) stringResource(R.string.measure_notice_paused_ready)
                    else stringResource(R.string.measure_notice_paused_aim)
                overlayProjection.isOutsideView -> stringResource(R.string.measure_notice_outside_view)
                cameraProjection.isOutsideView -> stringResource(R.string.measure_notice_behind_controls)
                overlayProjection.isEdgeOn ->
                    if (preview.value == 0.0) stringResource(R.string.measure_notice_overlap)
                    else stringResource(R.string.measure_notice_edge_on)
                else -> null
            }
        val notify: (String) -> Unit = { message ->
            scope.launch { snackbar.showSnackbar(message) }
        }
        // Messages are resolved in composition so callbacks need no string lookups.
        val clipLabel = stringResource(R.string.share_clip_label)
        val copiedMessage = stringResource(R.string.share_copied)
        val clearedMessage = stringResource(R.string.measure_cleared)
        val undoLabel = stringResource(R.string.measure_undo)
        val shareChooserTitle = stringResource(R.string.share_text_chooser)
        val historyUpdateFailed = stringResource(R.string.history_update_failed)
        val chooseLimitFirst = stringResource(R.string.history_choose_limit_first)
        val saveFailed = stringResource(R.string.measure_save_failed)
        val maxPointsMessage = stringResource(R.string.ar_place_max_points, "128")
        // Localized when created; saved names are never translated afterwards.
        val newRecordName = stringResource(if (practice) R.string.dev_practice_name else R.string.measure_default_name)
        val copy: (String) -> Unit = { text ->
            sharing.copyText(text, clipLabel)
            notify(copiedMessage)
        }
        val share: (String) -> Unit = { text -> sharing.shareText(text, shareChooserTitle) }
        val sharePhoto: (MeasurementRecord) -> Unit = { record ->
            if (!sharingPhoto) {
                sharingPhoto = true
                scope.launch {
                    try {
                        sharing.sharePhoto(record)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        photoShareError = true
                    } finally {
                        sharingPhoto = false
                    }
                }
            }
        }
        val changeMode: (MeasurementMode) -> Unit = { selected ->
            if (selected != mode) {
                detailsExpanded = false
                mode = selected
                controller.mode = selected
                controller.clear()
                practiceSnapshot = practiceSnapshot.withMode(selected)
                practiceBounds = emptyList()
                practiceSelectedPoint = null
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        val add: () -> Unit = {
            if (practice) {
                val startsFresh = (practiceSnapshot.mode == MeasurementMode.AREA && practiceSnapshot.areaClosed) ||
                    (practiceSnapshot.mode.maximumPoints?.let { practiceSnapshot.points.size >= it } == true)
                if (selectedPoint == null && !startsFresh && practiceSnapshot.points.size >= 128) {
                    notify(maxPointsMessage)
                } else {
                    practiceSnapshot =
                        if (selectedPoint != null)
                            practiceSnapshot.movePoint(selectedPoint, practiceTarget, snap)
                        else practiceSnapshot.addPoint(practiceTarget, snap)
                    practiceSelectedPoint = null
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            } else controller.requestAddPoint()
        }
        val cancelMove: () -> Unit = {
            if (practice) practiceSelectedPoint = null else controller.requestCancelSelection()
        }
        val selectPoint: (Int) -> Unit = { index ->
            detailsExpanded = false
            if (selectedPoint == index) cancelMove()
            else {
                if (practice) {
                    practiceSelectedPoint = index
                    practiceTarget = practiceSnapshot.points[index]
                } else controller.requestSelectPoint(index)
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        LaunchedEffect(practice) {
            practiceSelectedPoint = null
            controller.requestCancelSelection()
        }
        val clearCurrent: () -> Unit = {
            if (snapshot.points.isNotEmpty()) {
                val previousPracticeSnapshot = if (practice) practiceSnapshot else null
                if (practice) {
                    practiceSnapshot = practiceSnapshot.clear()
                    practiceSelectedPoint = null
                } else {
                    controller.clear()
                }
                scope.launch {
                    val result = snackbar.showSnackbar(
                        message = clearedMessage,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        if (previousPracticeSnapshot != null) {
                            practiceSnapshot = previousPracticeSnapshot
                            practiceSelectedPoint = null
                        } else {
                            controller.restoreCleared()
                        }
                    }
                }
            }
        }
        val closeArea: () -> Unit = {
            if (snapshot.canCloseArea && canMeasure && selectedPoint == null) {
                if (practice) practiceSnapshot = practiceSnapshot.closeArea()
                else controller.closeArea()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        fun updateHistory(records: List<MeasurementRecord>, limit: Int? = null) {
            if (saving) return
            saving = true
            scope.launch {
                try {
                    history = withContext(Dispatchers.IO) { store.saveHistory(records, limit) }
                    historyLimit = store.historyLimit
                    choosingInitialLimit = store.needsHistoryLimitChoice
                    pendingLimit = null
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify(historyUpdateFailed)
                } finally {
                    saving = false
                }
            }
        }
        val save: () -> Unit = {
            if (choosingInitialLimit) {
                sheet = "settings"
                notify(chooseLimitFirst)
            } else if (!saving && snapshot.canSave && canMeasure && selectedPoint == null) {
                saving = true
                scope.launch {
                    val id = Uuid.random().toString()
                    try {
                        val capture = if (practice) null else withTimeout(3_000) {
                            suspendCancellableCoroutine<ArCapture> { continuation ->
                                controller.requestCapture { result ->
                                    if (continuation.isActive) result.fold(
                                        onSuccess = { continuation.resume(it) },
                                        onFailure = { continuation.resumeWithException(it) },
                                    )
                                }
                                continuation.invokeOnCancellation { controller.cancelCapture() }
                            }
                        }
                        val capturedSnapshot = capture?.frame?.let {
                            check(it.mode == snapshot.mode) { "Measurement changed" }
                            MeasurementSnapshot(snapshot.mode, it.points, it.areaClosed)
                        } ?: snapshot
                        check(capturedSnapshot.canSave) { "Measurement is incomplete" }
                        val record = MeasurementRecord(
                            id = id, timestamp = Clock.System.now().toEpochMilliseconds(), mode = capturedSnapshot.mode,
                            value = capturedSnapshot.value, unit = unit, angleUnit = angleUnit,
                            points = capturedSnapshot.points.toList(),
                            label = newRecordName,
                            hasPhoto = capture != null,
                        )
                        val formattedSaved = if (isRtl) "\u2066${record.formatted}\u2069" else record.formatted
                        val savedMessage = resources.getString(R.string.measure_saved, formattedSaved)
                        val retained = store.saveMeasurement(record, capture, photoDensity, history, historyLimit)
                        history = retained
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        notify(savedMessage)
                    } catch (error: Exception) {
                        if (error is CancellationException && error !is kotlinx.coroutines.TimeoutCancellationException) throw error
                        notify(saveFailed)
                    } finally {
                        saving = false
                    }
                }
            }
        }
        BackHandler(saving) { /* Keep the captured measurement unchanged until saving finishes. */ }
        BackHandler(!saving && sheet == null && (detailsExpanded || snapshot.points.isNotEmpty())) {
            if (selectedPoint != null) cancelMove()
            else if (detailsExpanded) detailsExpanded = false
            else if (practice) practiceSnapshot = practiceSnapshot.undo() else controller.undo()
        }

        BoxWithConstraints(
            Modifier.fillMaxSize().background(Ink).onSizeChanged { viewportSize = it }
        ) {
            val landscape = maxWidth > maxHeight
            val insets = WindowInsets.safeDrawing.asPaddingValues()
            val detailsMaxHeight =
                (maxHeight - (if (landscape) 220.dp else 300.dp) -
                    insets.calculateTopPadding() - insets.calculateBottomPadding())
                    .coerceIn(48.dp, 240.dp)
            val guidance =
                when {
                    practice -> if (snapshot.points.isEmpty()) stringResource(R.string.dev_practice_place) else null
                    !cameraGranted -> stringResource(R.string.ar_status_permission_needed)
                    cameraError != null -> cameraError.resolve()
                    !snapshot.canSave || mode == MeasurementMode.DISTANCE -> instruction(snapshot, frame).resolve()
                    else -> null
                }
            // Keep the same SurfaceView attached while practice mode pauses its camera.
            if (cameraGranted) controller.CameraView(Modifier.fillMaxSize())
            if (practice) {
                PracticeCanvas(
                    snapshot = practiceSnapshot,
                    unit = unit,
                    snap = snap,
                    target = practiceTarget,
                    fittingPoints = practiceBounds,
                    onCloseArea = closeArea,
                    selectedPoint = selectedPoint,
                    onSelect = selectPoint,
                    onTap = { point ->
                        val startsFresh = (practiceSnapshot.mode == MeasurementMode.AREA && practiceSnapshot.areaClosed) ||
                            (practiceSnapshot.mode.maximumPoints?.let { practiceSnapshot.points.size >= it } == true)
                        if (selectedPoint == null && !startsFresh && practiceSnapshot.points.size >= 128) {
                            notify(maxPointsMessage)
                        } else {
                            practiceTarget = if (snap) snapToGrid(point) else point
                            practiceSnapshot =
                                if (selectedPoint != null)
                                    practiceSnapshot.movePoint(selectedPoint, practiceTarget, snap)
                                else practiceSnapshot.addPoint(practiceTarget, snap)
                            practiceSelectedPoint = null
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    topSafeInsetPx = cameraTop,
                )
            } else {
                MeasurementOverlay(
                    frame,
                    mode,
                    overlayProjection,
                    cameraProjection,
                    viewingArea,
                    preview.segments.associate { segment ->
                        segment.startIndex to stringResource(R.string.measure_segment_label,
                            "${segment.startIndex + 1}", "${segment.endIndex + 1}",
                            formatDistance(segment.length, unit))
                    },
                    areaClosed = snapshot.areaClosed,
                    canCloseArea = snapshot.canCloseArea && selectedPoint == null,
                    modifier = Modifier.fillMaxSize(),
                    onSelect = { index ->
                        if (index == 0 && snapshot.canCloseArea && selectedPoint == null)
                            closeArea()
                        else selectPoint(index)
                    },
                    onPlace = { x, y -> if (canMeasure) controller.requestAddPoint(x, y) },
                )
            }
            Box(
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Ink.copy(alpha = .8f),
                            .23f to Color.Transparent,
                            .55f to Color.Transparent,
                            1f to Ink.copy(alpha = .8f),
                        )
                    )
            )

            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RulerMark(Modifier.size(30.dp), Lime)
                    Column(Modifier.weight(1f)) {
                        Text(
                            platform.appName,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Text(stringResource(R.string.brand_name), fontSize = 10.sp, letterSpacing = 2.sp, color = Muted)
                    }
                    SmallAction(stringResource(R.string.main_history_description), "history") { sheet = "history" }
                    SmallAction(stringResource(R.string.main_settings_description), "more") { sheet = "settings" }
                }
                Row(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { cameraTop = it.boundsInRoot().bottom }
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(color = Panel.copy(alpha = .94f), shape = CircleShape) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(6.dp)
                                    .background(
                                        if (practice || canMeasure && target != null) Lime
                                        else Muted,
                                        CircleShape,
                                    )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    practice -> stringResource(R.string.dev_practice_canvas)
                                    !cameraGranted -> stringResource(R.string.main_status_camera_needed)
                                    cameraError != null -> stringResource(R.string.main_status_camera_unavailable)
                                    snapshot.points.isNotEmpty() && !canMeasure ->
                                        stringResource(R.string.main_status_tracking_paused)
                                    canMeasure && target != null -> stringResource(R.string.main_status_surface_found)
                                    else -> stringResource(R.string.main_status_finding_surface)
                                },
                                fontSize = 12.sp,
                                color = Muted,
                            )
                        }
                    }
                    TextButton(onClick = { sheet = "units" }) {
                        val pillSymbol = if (mode == MeasurementMode.ANGLE) angleUnit.symbol else unit.symbol
                        Text("$pillSymbol  ▾", color = Lime, fontWeight = FontWeight.SemiBold)
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!practice && (!cameraGranted || cameraError != null)) {
                        Surface(
                            modifier =
                                Modifier.align(Alignment.Center)
                                    .padding(24.dp)
                                    .widthIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState()),
                            color = Panel,
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Column(
                                Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Glyph("camera", Modifier.size(36.dp), Lime)
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    if (cameraGranted) stringResource(R.string.camera_unavailable_title)
                                    else stringResource(R.string.camera_permission_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    cameraError?.resolve()
                                        ?: stringResource(R.string.camera_permission_body),
                                    color = Muted,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        if (cameraGranted) onRetryCamera() else requestCamera()
                                    }
                                ) {
                                    Text(stringResource(if (cameraGranted) R.string.camera_retry else R.string.camera_allow))
                                }
                                if (!cameraGranted && permissionAttempted)
                                    TextButton(
                                        onClick = platform::openAppSettings
                                    ) {
                                        Text(stringResource(R.string.camera_open_settings))
                                    }
                                if (platform.developerTools) {
                                    TextButton(onClick = { onPracticeChange(true) }) {
                                        Text(stringResource(R.string.dev_practice_canvas_title))
                                    }
                                }
                            }
                        }
                    }
                }
                if (landscape) {
                    Row(
                        Modifier.onGloballyPositioned { cameraBottom = it.boundsInRoot().top }
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MetricCard(
                            snapshot,
                            preview,
                            unit,
                            angleUnit,
                            hasPreview,
                            canMeasure,
                            selectedPoint != null,
                            { copy(snapshot.formatted(unit, angleUnit)) },
                            save,
                            closeArea,
                            Modifier.weight(1f),
                            notice = measurementNotice,
                            selectedPoint = selectedPoint,
                            practice = practice,
                            selectPoint = selectPoint,
                            cancelMove = cancelMove,
                            expanded = detailsExpanded,
                            toggleExpanded = { detailsExpanded = !detailsExpanded },
                            onModeChange = changeMode,
                            guidance = guidance,
                            detailsMaxHeight = detailsMaxHeight,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.widthIn(max = 310.dp)) {
                            CaptureRow(
                                snapshot,
                                canMeasure && target != null,
                                practice,
                                add,
                                {
                                    if (practice) {
                                        practiceSnapshot = practiceSnapshot.undo()
                                        practiceSelectedPoint = null
                                    } else controller.undo()
                                },
                                clearCurrent,
                                editing = selectedPoint != null,
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .align(Alignment.CenterHorizontally)
                            .onGloballyPositioned { cameraBottom = it.boundsInRoot().top }
                            .padding(horizontal = 20.dp)
                    ) {
                        MetricCard(
                            snapshot,
                            preview,
                            unit,
                            angleUnit,
                            hasPreview,
                            canMeasure,
                            selectedPoint != null,
                            { copy(snapshot.formatted(unit, angleUnit)) },
                            save,
                            closeArea,
                            notice = measurementNotice,
                            selectedPoint = selectedPoint,
                            practice = practice,
                            selectPoint = selectPoint,
                            cancelMove = cancelMove,
                            expanded = detailsExpanded,
                            toggleExpanded = { detailsExpanded = !detailsExpanded },
                            onModeChange = changeMode,
                            guidance = guidance,
                            detailsMaxHeight = detailsMaxHeight,
                        )
                        Spacer(Modifier.height(8.dp))
                        CaptureRow(
                            snapshot,
                            canMeasure && target != null,
                            practice,
                            add,
                            {
                                if (practice) {
                                    practiceSnapshot = practiceSnapshot.undo()
                                    practiceSelectedPoint = null
                                } else controller.undo()
                            },
                            clearCurrent,
                            editing = selectedPoint != null,
                        )
                    }
                }
            }
            if (!practice && cameraGranted && cameraError == null) {
                Reticle(canMeasure && target != null, Modifier.align(Alignment.Center))
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 120.dp, start = 20.dp, end = 20.dp)
                    .testTag("ruler_snackbar"),
            )
        }

        if (sheet != null)
            ModalBottomSheet(
                onDismissRequest = { sheet = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Panel,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                when (sheet) {
                    "history" ->
                        HistorySheet(
                            history,
                            if (choosingInitialLimit) null else historyLimit,
                            onRename = { id, name ->
                                updateHistory(history.map { if (it.id == id) it.copy(label = name) else it })
                            },
                            copy,
                            share,
                            onDelete = { id ->
                                updateHistory(history.filterNot { it.id == id })
                            },
                            onClear = { showClearHistory = true },
                            sharePhoto = sharePhoto,
                        )
                    "units" -> MeasurementUnitsSheet(
                        unit = unit,
                        angleUnit = angleUnit,
                        mode = mode,
                        onSelect = { selected ->
                            unit = selected
                            store.unit = selected
                            sheet = null
                        },
                        onSelectAngleUnit = { selected ->
                            angleUnit = selected
                            store.angleUnit = selected
                            sheet = null
                        },
                    )
                    else ->
                        Column(
                            Modifier.padding(horizontal = 24.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            SheetTitle(stringResource(R.string.settings_title), stringResource(R.string.settings_subtitle))
                            if (platform.usesGoogleArServices) {
                                Text(
                                    stringResource(R.string.settings_arcore_notice),
                                    color = Muted,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                TextButton(onClick = {
                                    uriHandler.openUri("https://policies.google.com/privacy")
                                }) { Text(stringResource(R.string.settings_google_privacy)) }
                            }
                            TextButton(onClick = {
                                uriHandler.openUri("https://github.com/plainoss/plainoss/blob/main/docs/ar-ruler-privacy.md")
                            }) { Text(stringResource(R.string.settings_app_privacy)) }
                            if (platform.developerTools) HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            if (platform.developerTools) Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.dev_practice_canvas_title),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        stringResource(R.string.dev_debug_only),
                                        color = Muted,
                                        fontSize = 13.sp,
                                    )
                                }
                                val practiceDescription = stringResource(R.string.dev_practice_canvas)
                                Switch(
                                    practice,
                                    modifier =
                                        Modifier.semantics {
                                            contentDescription = practiceDescription
                                        },
                                    onCheckedChange = {
                                        onPracticeChange(it)
                                        sheet = null
                                    },
                                )
                            }
                            if (practice)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(stringResource(R.string.dev_snap_grid), Modifier.weight(1f))
                                    val snapDescription = stringResource(R.string.dev_snap_grid_description)
                                    Switch(
                                        snap,
                                        onCheckedChange = { snap = it },
                                        modifier =
                                            Modifier.semantics {
                                                contentDescription = snapDescription
                                            },
                                    )
                                }
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            HistoryLimitSettings(historyLimit, history.size, choosingInitialLimit) { selected ->
                                if (history.size > selected) pendingLimit = selected
                                else updateHistory(history, selected)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text(stringResource(R.string.settings_angle_units), style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AngleUnit.entries.forEach { candidate ->
                                    FilterChip(
                                        candidate == angleUnit,
                                        onClick = {
                                            angleUnit = candidate
                                            store.angleUnit = candidate
                                        },
                                        label = {
                                            Text(
                                                stringResource(
                                                    if (candidate == AngleUnit.DEGREES) R.string.unit_degrees
                                                    else R.string.unit_radians
                                                )
                                            )
                                        },
                                    )
                                }
                            }
                            if (platform.developerTools) {
                                Spacer(Modifier.height(16.dp))
                                Text(stringResource(R.string.dev_samples_title), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.dev_samples_body),
                                    color = Muted,
                                    fontSize = 13.sp,
                                )
                                MeasurementPresets.all.forEach { preset ->
                                    TextButton(
                                        onClick = {
                                            onPracticeChange(true)
                                            changeMode(preset.mode)
                                            practiceSnapshot = preset.snapshot()
                                            practiceSelectedPoint = null
                                            practiceBounds = preset.points
                                            sheet = null
                                        }
                                    ) {
                                        Text(preset.label)
                                    }
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text(stringResource(R.string.settings_guidance_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.settings_guidance_body),
                                color = Muted,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 10.dp, bottom = 32.dp),
                            )
                        }
                }
            }
        pendingLimit?.let { limit ->
            AlertDialog(onDismissRequest = { pendingLimit = null },
                title = { Text(pluralStringResource(R.plurals.settings_limit_confirm_title, limit, limit.toString())) },
                text = {
                    val deleted = history.size - limit
                    Text(pluralStringResource(R.plurals.settings_limit_confirm_body, deleted, deleted.toString()))
                },
                confirmButton = { TextButton(enabled = !saving, onClick = { updateHistory(history, limit) }) { Text(stringResource(R.string.settings_limit_confirm_action)) } },
                dismissButton = { TextButton(onClick = { pendingLimit = null }) { Text(stringResource(R.string.common_cancel)) } },
            )
        }
        if (showClearHistory)
            AlertDialog(
                onDismissRequest = { showClearHistory = false },
                title = { Text(stringResource(R.string.history_clear_title)) },
                text = {
                    Text(pluralStringResource(R.plurals.history_clear_body, history.size, history.size.toString()))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            updateHistory(emptyList())
                            showClearHistory = false
                        }
                    ) {
                        Text(stringResource(R.string.history_clear))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistory = false }) { Text(stringResource(R.string.common_cancel)) }
                },
            )
        if (photoShareError) {
            AlertDialog(onDismissRequest = { photoShareError = false },
                title = { Text(stringResource(R.string.share_photo_error_title)) },
                text = { Text(stringResource(R.string.share_photo_error_body)) },
                confirmButton = { TextButton(onClick = { photoShareError = false }) { Text(stringResource(R.string.common_ok)) } },
            )
        }
        if (saving) {
            Dialog(onDismissRequest = {}, properties = DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false)) {
                Surface(shape = RoundedCornerShape(20.dp), color = Panel,
                    contentColor = MaterialTheme.colorScheme.onSurface) {
                    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(R.string.measure_saving))
                    }
                }
            }
        }
    }
}

/** The guidance line for the AR camera: tracking problems first, then the next step for [snapshot]. */
internal fun instruction(snapshot: MeasurementSnapshot, frame: ArFrame): UiText =
    when {
        !frame.tracking || !frame.anchorsTracking -> frame.status
        frame.selectedPointIndex != null ->
            UiText(R.string.measure_guide_move_point, listOf("${frame.selectedPointIndex + 1}"))
        snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed ->
            UiText(R.string.measure_guide_area_closed)
        snapshot.canCloseArea -> UiText(R.string.measure_hint_close_area)
        frame.target == null -> UiText(R.string.measure_guide_find_surface)
        snapshot.mode == MeasurementMode.DISTANCE && snapshot.isComplete ->
            UiText(R.string.measure_guide_distances_done)
        snapshot.mode == MeasurementMode.DISTANCE && snapshot.points.size % 2 == 1 ->
            UiText(R.string.measure_guide_distance_end, listOf("${snapshot.points.size / 2 + 1}"))
        snapshot.isComplete -> UiText(R.string.measure_guide_ready)
        snapshot.points.isEmpty() -> UiText(R.string.measure_guide_start)
        snapshot.mode == MeasurementMode.ANGLE && snapshot.points.size == 1 ->
            UiText(R.string.measure_guide_angle_vertex)
        snapshot.mode == MeasurementMode.ANGLE -> UiText(R.string.measure_guide_angle_arm)
        snapshot.mode == MeasurementMode.AREA -> UiText(R.string.measure_guide_area_corner)
        else -> UiText(R.string.measure_guide_next)
    }
