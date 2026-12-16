@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.plainoss.arruler.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.R
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementPresets
import app.plainoss.arruler.core.ViewportRect
import app.plainoss.arruler.core.formatDistance
import app.plainoss.arruler.core.snapToGrid
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.state.RulerHaptic
import app.plainoss.arruler.state.RulerSheet
import app.plainoss.arruler.state.RulerUiAction
import app.plainoss.arruler.state.RulerUiEffect
import app.plainoss.arruler.state.RulerUiState
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberReducedMotion
import app.plainoss.foundation.compose.rememberWindowWidthClass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun RulerApp(
    state: RulerUiState,
    onAction: (RulerUiAction) -> Unit,
    effects: Flow<RulerUiEffect> = emptyFlow(),
) {
    val platform = LocalRulerPlatform.current
    val controller = platform.ar
    val sharing = platform.sharing
    val practice = state.isPractice
    val arAvailable = practice || (state.cameraGranted && state.cameraError == null)
    val reducedMotion = rememberReducedMotion()
    val widthClass = rememberWindowWidthClass()

    MaterialTheme(colorScheme = RulerColors) {
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val haptics = LocalHapticFeedback.current
        val snackbar = remember { SnackbarHostState() }
        var viewportSize by remember { mutableStateOf(IntSize.Zero) }
        var cameraTop by remember { mutableFloatStateOf(0f) }
        var cameraBottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }

        val shareChooserTitle = stringResource(R.string.share_text_chooser)
        val undoLabel = stringResource(R.string.measure_undo)
        val deletedMessage = state.pendingDelete?.let {
            stringResource(R.string.history_deleted_message, it.formatted)
        }
        val permission = platform.rememberCameraPermissionRequest { granted ->
            onAction(RulerUiAction.OnPermissionResult(granted = granted, asked = true))
        }

        LaunchedEffect(arAvailable) {
            if (!arAvailable) cameraBottom = Float.MAX_VALUE
        }
        LaunchedEffect(state.mode) {
            controller.mode = state.mode
        }
        LaunchedEffect(state.pendingDelete?.id, deletedMessage) {
            if (deletedMessage == null) {
                snackbar.currentSnackbarData?.dismiss()
            } else {
                val result = snackbar.showSnackbar(
                    message = deletedMessage,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Indefinite,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    onAction(RulerUiAction.UndoDeleteRecord)
                }
            }
        }
        LaunchedEffect(effects) {
            effects.collect { effect ->
                when (effect) {
                    is RulerUiEffect.ShowMessage -> snackbar.showSnackbar(context.resolveArText(effect.message))
                    is RulerUiEffect.CopyToClipboard -> sharing.copyText(effect.text, context.resolveArText(effect.label))
                    is RulerUiEffect.ShareText -> sharing.shareText(effect.text, shareChooserTitle)
                    is RulerUiEffect.Haptic -> {
                        val feedback = when (effect.kind) {
                            RulerHaptic.POINT_PLACED -> HapticFeedbackType.ContextClick
                            RulerHaptic.SAVED -> HapticFeedbackType.Confirm
                            RulerHaptic.SELECTION_CHANGED -> HapticFeedbackType.TextHandleMove
                        }
                        haptics.performHapticFeedback(feedback)
                    }
                    RulerUiEffect.RequestCameraPermission -> permission()
                    RulerUiEffect.OpenAppSettings -> platform.openAppSettings()
                    else -> Unit
                }
            }
        }

        val frame = state.frame
        val snapshot = state.snapshot
        val canMeasure = state.canMeasure
        val target = state.target
        val selectedPoint = state.selectedPoint
        val preview = state.preview
        val hasPreview = state.hasPreview
        val viewportScaleY =
            if (viewportSize.height > 0) frame.height.toDouble() / viewportSize.height else 1.0
        val viewingArea =
            ViewportRect(
                0.0,
                cameraTop * viewportScaleY,
                frame.width.toDouble(),
                minOf(cameraBottom * viewportScaleY, frame.height.toDouble()),
            )
        val minimumLineLength = with(LocalDensity.current) { 6.dp.toPx().toDouble() }
        val overlayProjection =
            remember(frame, state.mode, hasPreview, minimumLineLength) {
                state.overlayProjection(minimumLineLength)
            }
        val cameraProjection =
            remember(frame, state.mode, hasPreview, viewingArea, minimumLineLength) {
                state.cameraProjection(viewingArea, minimumLineLength)
            }
        val measurementNotice = state.deriveNotice(overlayProjection, cameraProjection)?.resolve()

        BackHandler(
            state.activeSheet == null && (state.detailsExpanded || snapshot.points.isNotEmpty())
        ) {
            when {
                selectedPoint != null -> onAction(RulerUiAction.CancelPointMove)
                state.detailsExpanded -> onAction(RulerUiAction.SetDetailsExpanded(false))
                else -> onAction(RulerUiAction.Undo)
            }
        }

        BoxWithConstraints(
            Modifier.fillMaxSize().background(Ink).onSizeChanged { viewportSize = it }
        ) {
            val landscape = maxWidth > maxHeight
            val wideWindow = widthClass != WindowWidthClass.Compact
            val insets = WindowInsets.safeDrawing.asPaddingValues()
            val detailsMaxHeight =
                (maxHeight - (if (landscape) 240.dp else 320.dp) -
                    insets.calculateTopPadding() - insets.calculateBottomPadding())
                    .coerceIn(96.dp, 300.dp)
            val guidance =
                if (practice) {
                    if (snapshot.points.isEmpty()) stringResource(R.string.dev_practice_place) else null
                } else {
                    state.guidance?.resolve()
                }
            if (state.cameraGranted) controller.CameraView(Modifier.fillMaxSize())
            if (practice) {
                PracticeCanvas(
                    snapshot = state.practiceSnapshot,
                    unit = state.unit,
                    snap = state.snapToGrid,
                    target = state.practiceTarget,
                    fittingPoints = state.practiceBounds,
                    onCloseArea = { onAction(RulerUiAction.CloseArea) },
                    selectedPoint = selectedPoint,
                    onSelect = { onAction(RulerUiAction.SelectPoint(it)) },
                    onTap = { point ->
                        onAction(
                            RulerUiAction.PracticeTap(
                                if (state.snapToGrid) snapToGrid(point) else point
                            )
                        )
                    },
                )
            } else {
                MeasurementOverlay(
                    frame = frame,
                    mode = state.mode,
                    projection = overlayProjection,
                    cameraProjection = cameraProjection,
                    viewingArea = viewingArea,
                    segmentTexts = preview.segments.associate { segment ->
                        segment.startIndex to stringResource(
                            R.string.measure_segment_label,
                            "${segment.startIndex + 1}",
                            "${segment.endIndex + 1}",
                            formatDistance(segment.length, state.unit),
                        )
                    },
                    areaClosed = snapshot.areaClosed,
                    canCloseArea = snapshot.canCloseArea && selectedPoint == null,
                    modifier = Modifier.fillMaxSize(),
                    onSelect = { index ->
                        if (index == 0 && snapshot.canCloseArea && selectedPoint == null) {
                            onAction(RulerUiAction.CloseArea)
                        } else {
                            onAction(RulerUiAction.SelectPoint(index))
                        }
                    },
                    onPlace = { x, y -> if (canMeasure) onAction(RulerUiAction.TapPoint(x, y)) },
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
                        Text(
                            stringResource(R.string.brand_name),
                            fontSize = 10.sp,
                            letterSpacing = 2.sp,
                            color = Muted,
                        )
                    }
                    SmallAction(stringResource(R.string.main_history_description), "history") {
                        onAction(RulerUiAction.OpenSheet(RulerSheet.HISTORY))
                    }
                    SmallAction(stringResource(R.string.main_settings_description), "more") {
                        onAction(RulerUiAction.OpenSheet(RulerSheet.SETTINGS))
                    }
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
                                        if (practice || canMeasure && target != null) Lime else Muted,
                                        CircleShape,
                                    )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    practice -> stringResource(R.string.dev_practice_canvas)
                                    !state.cameraGranted -> stringResource(R.string.main_status_camera_needed)
                                    state.cameraError != null -> stringResource(R.string.main_status_camera_unavailable)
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
                    val unitDescription = stringResource(R.string.unit_sheet_title)
                    Box(
                        Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = unitDescription }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { onAction(RulerUiAction.OpenSheet(RulerSheet.UNITS)) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            color = Panel.copy(alpha = .94f),
                            shape = CircleShape,
                        ) {
                            Text(
                                "${state.unit.symbol}  ▾",
                                color = Lime,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!arAvailable) {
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
                                    if (state.cameraGranted) stringResource(R.string.camera_unavailable_title)
                                    else stringResource(R.string.camera_permission_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    state.cameraError?.resolve()
                                        ?: stringResource(R.string.camera_permission_body),
                                    color = Muted,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        if (state.cameraGranted) onAction(RulerUiAction.RetryCamera)
                                        else onAction(RulerUiAction.RequestCameraPermission)
                                    }
                                ) {
                                    Text(
                                        stringResource(
                                            when {
                                                state.cameraUnauthorized -> R.string.camera_open_settings
                                                state.cameraGranted -> R.string.camera_retry
                                                else -> R.string.camera_allow
                                            }
                                        )
                                    )
                                }
                                if (!state.cameraGranted && state.permissionAsked && !state.cameraUnauthorized) {
                                    TextButton(onClick = { onAction(RulerUiAction.OpenAppSettings) }) {
                                        Text(stringResource(R.string.camera_open_settings))
                                    }
                                }
                                if (platform.developerTools) {
                                    TextButton(onClick = { onAction(RulerUiAction.SetPracticeEnabled(true)) }) {
                                        Text(stringResource(R.string.dev_practice_canvas_title))
                                    }
                                }
                            }
                        }
                    }
                }
                if (arAvailable) {
                    if (landscape && wideWindow) {
                        Row(
                            Modifier.onGloballyPositioned { cameraBottom = it.boundsInRoot().top }
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MetricCard(
                                snapshot = snapshot,
                                preview = preview,
                                unit = state.unit,
                                angleUnit = state.angleUnit,
                                hasPreview = hasPreview,
                                tracking = canMeasure,
                                editing = selectedPoint != null,
                                saving = state.saving,
                                reducedMotion = reducedMotion,
                                copy = { onAction(RulerUiAction.CopyText(snapshot.formatted(state.unit, state.angleUnit))) },
                                save = { onAction(RulerUiAction.RequestSave) },
                                closeArea = { onAction(RulerUiAction.CloseArea) },
                                modifier = Modifier.weight(1f),
                                notice = measurementNotice,
                                selectedPoint = selectedPoint,
                                practice = practice,
                                selectPoint = { onAction(RulerUiAction.SelectPoint(it)) },
                                cancelMove = { onAction(RulerUiAction.CancelPointMove) },
                                expanded = state.detailsExpanded,
                                toggleExpanded = { onAction(RulerUiAction.ToggleDetails) },
                                onModeChange = { onAction(RulerUiAction.SelectMode(it)) },
                                guidance = guidance,
                                detailsMaxHeight = detailsMaxHeight,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.widthIn(max = 310.dp)) {
                                CaptureRow(
                                    snapshot = snapshot,
                                    canAdd = state.canAdd,
                                    practice = practice,
                                    add = { onAction(RulerUiAction.AddPoint) },
                                    undo = { onAction(RulerUiAction.Undo) },
                                    clear = { onAction(RulerUiAction.Clear) },
                                    editing = selectedPoint != null,
                                )
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth()
                                .widthIn(max = if (wideWindow) 640.dp else 600.dp)
                                .align(Alignment.CenterHorizontally)
                                .onGloballyPositioned { cameraBottom = it.boundsInRoot().top }
                                .padding(horizontal = 20.dp)
                        ) {
                            MetricCard(
                                snapshot = snapshot,
                                preview = preview,
                                unit = state.unit,
                                angleUnit = state.angleUnit,
                                hasPreview = hasPreview,
                                tracking = canMeasure,
                                editing = selectedPoint != null,
                                saving = state.saving,
                                reducedMotion = reducedMotion,
                                copy = { onAction(RulerUiAction.CopyText(snapshot.formatted(state.unit, state.angleUnit))) },
                                save = { onAction(RulerUiAction.RequestSave) },
                                closeArea = { onAction(RulerUiAction.CloseArea) },
                                notice = measurementNotice,
                                selectedPoint = selectedPoint,
                                practice = practice,
                                selectPoint = { onAction(RulerUiAction.SelectPoint(it)) },
                                cancelMove = { onAction(RulerUiAction.CancelPointMove) },
                                expanded = state.detailsExpanded,
                                toggleExpanded = { onAction(RulerUiAction.ToggleDetails) },
                                onModeChange = { onAction(RulerUiAction.SelectMode(it)) },
                                guidance = guidance,
                                detailsMaxHeight = detailsMaxHeight,
                            )
                            Spacer(Modifier.height(8.dp))
                            CaptureRow(
                                snapshot = snapshot,
                                canAdd = state.canAdd,
                                practice = practice,
                                add = { onAction(RulerUiAction.AddPoint) },
                                undo = { onAction(RulerUiAction.Undo) },
                                clear = { onAction(RulerUiAction.Clear) },
                                editing = selectedPoint != null,
                            )
                        }
                    }
                }
            }
            val reticleClearancePx = with(LocalDensity.current) { 26.dp.toPx() }
            val reticleVisible =
                !practice &&
                    state.cameraGranted &&
                    state.cameraError == null &&
                    (viewportSize.height == 0 || cameraBottom > viewportSize.height / 2f + reticleClearancePx)
            if (reticleVisible) {
                Reticle(canMeasure && target != null, Modifier.align(Alignment.Center))
            }
            if (state.activeSheet == null) {
                SnackbarHost(
                    snackbar,
                    Modifier.align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 120.dp, start = 20.dp, end = 20.dp),
                )
            }
        }

        val activeSheet = state.activeSheet
        if (activeSheet != null) {
            ModalBottomSheet(
                onDismissRequest = { onAction(RulerUiAction.OpenSheet(null)) },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Ink,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(Modifier.fillMaxWidth()) {
                    when (activeSheet) {
                        RulerSheet.HISTORY ->
                            HistorySheet(
                                records = state.history,
                                limit = if (state.needsHistoryLimitChoice) null else state.historyLimit,
                                confirmingClear = state.showClearHistoryConfirm,
                                photoShareError = state.photoShareError,
                                onRename = { id, name -> onAction(RulerUiAction.RenameRecord(id, name)) },
                                copy = { onAction(RulerUiAction.CopyText(it)) },
                                share = { onAction(RulerUiAction.ShareText(it)) },
                                onDelete = { onAction(RulerUiAction.DeleteRecord(it)) },
                                onClear = { onAction(RulerUiAction.RequestClearHistory) },
                                onConfirmClear = { onAction(RulerUiAction.ConfirmClearHistory) },
                                onDismissClear = { onAction(RulerUiAction.DismissClearHistory) },
                                onDismissPhotoShareError = { onAction(RulerUiAction.DismissPhotoShareError) },
                                sharePhoto = { onAction(RulerUiAction.SharePhoto(it)) },
                            )
                        RulerSheet.UNITS ->
                            MeasurementUnitsSheet(state.unit) { selected ->
                                onAction(RulerUiAction.SelectUnit(selected))
                            }
                        RulerSheet.SETTINGS ->
                            SettingsSheetContent(
                                state = state,
                                developerTools = platform.developerTools,
                                usesGoogleArServices = platform.usesGoogleArServices,
                                onOpenUri = uriHandler::openUri,
                                onAction = onAction,
                            )
                    }
                    SnackbarHost(
                        snackbar,
                        Modifier.align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsSheetContent(
    state: RulerUiState,
    developerTools: Boolean,
    usesGoogleArServices: Boolean,
    onOpenUri: (String) -> Unit,
    onAction: (RulerUiAction) -> Unit,
) {
    val widthClass = rememberWindowWidthClass()
    val maxContentWidth = if (widthClass == WindowWidthClass.Compact) 600.dp else 640.dp
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth()
                .widthIn(max = maxContentWidth)
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SheetTitle(stringResource(R.string.settings_title), stringResource(R.string.settings_subtitle))
            if (usesGoogleArServices) {
                Text(
                    stringResource(R.string.settings_arcore_notice),
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { onOpenUri("https://policies.google.com/privacy") }) {
                    Text(stringResource(R.string.settings_google_privacy))
                }
            }
            TextButton(onClick = {
                onOpenUri("https://github.com/plainoss/plainoss/blob/main/docs/ar-ruler-privacy.md")
            }) { Text(stringResource(R.string.settings_app_privacy)) }
            if (developerTools) HorizontalDivider(Modifier.padding(vertical = 16.dp))
            if (developerTools) {
                Row(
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
                        state.isPractice,
                        modifier = Modifier.semantics { contentDescription = practiceDescription },
                        onCheckedChange = { onAction(RulerUiAction.SetPracticeEnabled(it)) },
                    )
                }
            }
            if (state.isPractice) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.dev_snap_grid), Modifier.weight(1f))
                    val snapDescription = stringResource(R.string.dev_snap_grid_description)
                    Switch(
                        state.snapToGrid,
                        onCheckedChange = { onAction(RulerUiAction.SetSnapToGrid(it)) },
                        modifier = Modifier.semantics { contentDescription = snapDescription },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            HistoryLimitSettings(
                limit = state.historyLimit,
                count = state.history.size,
                needsChoice = state.needsHistoryLimitChoice,
                pendingLimit = state.pendingLimit,
                saving = state.saving,
                onSelect = { selected -> onAction(RulerUiAction.SelectHistoryLimit(selected)) },
                onConfirmTrim = { onAction(RulerUiAction.ConfirmHistoryLimit) },
                onDismissTrim = { onAction(RulerUiAction.DismissHistoryLimit) },
            )
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text(stringResource(R.string.settings_angle_units), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = state.angleUnit == AngleUnit.DEGREES,
                    onClick = { onAction(RulerUiAction.SelectAngleUnit(AngleUnit.DEGREES)) },
                    label = { Text(stringResource(R.string.unit_degrees)) },
                )
                FilterChip(
                    selected = state.angleUnit == AngleUnit.RADIANS,
                    onClick = { onAction(RulerUiAction.SelectAngleUnit(AngleUnit.RADIANS)) },
                    label = { Text(stringResource(R.string.unit_radians)) },
                )
            }
            if (developerTools) {
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.dev_samples_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.dev_samples_body),
                    color = Muted,
                    fontSize = 13.sp,
                )
                MeasurementPresets.all.forEach { preset ->
                    TextButton(onClick = { onAction(RulerUiAction.LoadPreset(preset)) }) {
                        Text(preset.label)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text(stringResource(R.string.settings_guidance_title), style = MaterialTheme.typography.titleMedium)
            val guidanceLines = stringResource(R.string.settings_guidance_body)
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            Column(
                Modifier.padding(top = 10.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                guidanceLines.forEach { tip ->
                    Text(
                        tip,
                        color = Muted,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    )
                }
            }
        }
    }
}
