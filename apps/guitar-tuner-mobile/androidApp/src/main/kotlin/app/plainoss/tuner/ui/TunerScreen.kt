package app.plainoss.tuner.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.tuner.R
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.InputProblem
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.TunerDisplayMath
import app.plainoss.tuner.state.TunerRoute
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerUiAction
import app.plainoss.tuner.state.TunerUiState
import app.plainoss.tuner.ui.display.DialDisplay
import app.plainoss.tuner.ui.display.DisplayModel
import app.plainoss.tuner.ui.display.FieldDisplay
import app.plainoss.tuner.ui.display.ListeningStatusPill
import app.plainoss.tuner.ui.display.StrobeDisplay
import app.plainoss.tuner.ui.display.TraceDisplay
import app.plainoss.tuner.ui.theme.LocalTunerColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TunerScreen(
    state: TunerUiState,
    mic: MicAccess,
    onAction: (TunerUiAction) -> Unit,
    onRequestMic: () -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val widthClass = rememberWindowWidthClass()
    val settings = state.settings
    val custom = state.customTunings
    val problem = state.problem
    val micGranted = mic == MicAccess.Granted
    val nonDefaultA4 = settings.a4 != Pitches.DEFAULT_A4.toInt()
    val showListeningPill = micGranted && problem == InputProblem.None
    var sheetOpen by remember { mutableStateOf(false) }
    var undoDeleted by remember { mutableStateOf<Pair<Tuning, Boolean>?>(null) }
    var undoToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(undoToken) {
        if (undoDeleted != null) {
            delay(UNDO_TIMEOUT_MS)
            undoDeleted = null
        }
    }

    // The "all in tune" banner shows once per tune-up, hides itself, and needs no tap: the
    // player's hands are on the guitar. It returns only after a fresh start (nothing checked).
    var showDone by remember { mutableStateOf(false) }
    var doneShown by rememberSaveable { mutableStateOf(false) }
    val nothingDone = state.done.none { it }
    LaunchedEffect(state.allDone, nothingDone) {
        if (nothingDone) doneShown = false
        if (state.allDone && !doneShown) {
            doneShown = true
            delay(400)
            showDone = true
            delay(DONE_BANNER_MS)
        }
        showDone = false
    }

    // A short green flash on every lock, visible from a mic stand where haptics cannot be felt.
    val flash = remember { Animatable(0f) }
    var lastLock by rememberSaveable { mutableIntStateOf(state.lockCount) }
    LaunchedEffect(state.lockCount, reducedMotion) {
        if (reducedMotion) {
            flash.snapTo(0f)
        } else if (state.lockCount > lastLock) {
            flash.snapTo(1f)
            flash.animateTo(0f, tween(450))
        }
        lastLock = state.lockCount
    }

    val r = state.reading
    val active = TunerDisplayMath.activeStringIndex(r, settings.mode, state.selected)
    val lockedCurrent = r.targetIndex?.let { state.done.getOrNull(it) } == true
    val hint = TunerDisplayMath.resolveHint(
        reading = r,
        tuning = state.tuning,
        mode = settings.mode,
        selected = state.selected,
        lockedCurrent = lockedCurrent,
        allDone = state.allDone,
        naming = settings.naming,
    )
    val strobeHint = TunerDisplayMath.resolveStrobeHint(r, hint)
    val a11y = TunerDisplayMath.resolveReadingA11y(r, settings.naming)
    val model = DisplayModel(
        reading = r,
        hint = hintText(hint),
        strobeHint = strobeHintText(strobeHint),
        description = readingDescription(a11y, hint),
        toleranceCents = settings.toleranceCents,
        naming = settings.naming,
        history = state.history,
    )

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f)) {
                TuningChip(state.tuning, settings, onClick = { sheetOpen = true })
            }
            if (widthClass != WindowWidthClass.Compact) {
                if (showListeningPill) {
                    ListeningStatusPill(r.levelDb, r.hasSignal)
                }
                if (nonDefaultA4) {
                    A4Badge(settings.a4) { onAction(TunerUiAction.NavigateTo(TunerRoute.Settings)) }
                }
            }
            IconButton(
                onClick = { onAction(TunerUiAction.NavigateTo(TunerRoute.Reference)) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = c.surface),
            ) {
                Icon(TunerIcons.Speaker, stringResource(R.string.ref_title), tint = c.onSurface, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { onAction(TunerUiAction.NavigateTo(TunerRoute.Settings)) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = c.surface),
            ) {
                Icon(TunerIcons.Settings, stringResource(R.string.settings), tint = c.onSurface, modifier = Modifier.size(20.dp))
            }
        }
        if (widthClass == WindowWidthClass.Compact && nonDefaultA4) {
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (showListeningPill) {
                    ListeningStatusPill(r.levelDb, r.hasSignal)
                }
                A4Badge(settings.a4) { onAction(TunerUiAction.NavigateTo(TunerRoute.Settings)) }
            }
        }
        if (problem == InputProblem.MicUnavailable) {
            ProblemBanner(onRetry = { onAction(TunerUiAction.StartListening) })
        } else if (!micGranted) {
            val blocked = mic == MicAccess.Blocked
            ProblemBanner(
                text = stringResource(if (blocked) R.string.mic_blocked_note else R.string.mic_title),
                action = stringResource(if (blocked) R.string.mic_open_settings else R.string.mic_allow),
                onRetry = if (blocked) onOpenSystemSettings else onRequestMic,
            )
        }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().drawBehind {
                if (flash.value > 0f) {
                    drawRoundRect(c.tuned.copy(alpha = 0.22f * flash.value), cornerRadius = CornerRadius(28.dp.toPx()))
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            val split = widthClass == WindowWidthClass.Expanded || (maxWidth > maxHeight && maxWidth > 560.dp)
            val compact = maxHeight < 460.dp
            val m = model.copy(compact = compact)
            val display: @Composable (Modifier) -> Unit = { mod ->
                when (settings.style) {
                    DisplayStyle.Dial -> DialDisplay(m, mod)
                    DisplayStyle.Strobe -> StrobeDisplay(m, mod)
                    DisplayStyle.Field -> FieldDisplay(m, mod.padding(vertical = 10.dp))
                    DisplayStyle.Trace -> TraceDisplay(m, mod)
                }
            }
            val controls: @Composable () -> Unit = {
                ModeSwitch(settings.mode, { onAction(TunerUiAction.SetMode(it)) }, Modifier.padding(vertical = 8.dp))
                // Mirrored only by the left-handed setting, never by the language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Headstock(
                        tuning = state.tuning,
                        naming = settings.naming,
                        active = active,
                        done = state.done,
                        leftHanded = settings.leftHanded,
                        onSelect = { onAction(TunerUiAction.SelectString(it)) },
                        onPlay = { onAction(TunerUiAction.PlayReference(it)) },
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
            }
            if (split) {
                Row(
                    Modifier.fillMaxSize().widthIn(max = 1040.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    display(Modifier.weight(1.1f).fillMaxHeight())
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { controls() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().widthIn(max = if (widthClass == WindowWidthClass.Medium) 600.dp else 520.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    display(Modifier.weight(1f).fillMaxWidth())
                    controls()
                }
            }
        }
    }

    if (sheetOpen) {
        TuningsSheet(
            current = state.tuning,
            custom = custom,
            naming = settings.naming,
            recent = settings.recentTunings.mapNotNull { Tunings.find(it, custom) },
            undoTuning = undoDeleted?.first,
            onUndo = {
                val deleted = undoDeleted
                undoDeleted = null
                if (deleted != null) {
                    onAction(TunerUiAction.RestoreCustomTuning(deleted.first, select = deleted.second))
                }
            },
            onPick = {
                onAction(TunerUiAction.SelectTuning(it.id))
                sheetOpen = false
            },
            onDelete = { t ->
                undoDeleted = t to (t.id == state.tuning.id)
                undoToken++
                onAction(TunerUiAction.DeleteCustomTuning(t.id))
            },
            onNew = { instrument ->
                sheetOpen = false
                onAction(TunerUiAction.OpenCustomTuning(instrument))
            },
            onDismiss = { sheetOpen = false },
        )
    }
    // Below the top bar, over the display, so it never hides the pegs.
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 52.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            showDone,
            enter = if (reducedMotion) EnterTransition.None else fadeIn() + slideInVertically { -it / 2 },
            exit = if (reducedMotion) ExitTransition.None else fadeOut(),
        ) {
            DoneBanner(state.tuning, settings.a4, onAgain = {
                showDone = false
                onAction(TunerUiAction.TuneAgain)
            })
        }
    }
    if (!sheetOpen && undoDeleted != null) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            UndoBanner(
                tuning = undoDeleted!!.first,
                onUndo = {
                    val deleted = undoDeleted
                    undoDeleted = null
                    if (deleted != null) {
                        onAction(TunerUiAction.RestoreCustomTuning(deleted.first, select = deleted.second))
                    }
                },
            )
        }
    }
}

private const val DONE_BANNER_MS = 3500L
private const val UNDO_TIMEOUT_MS = 6000L

@Composable
private fun A4Badge(a4: Int, onClick: () -> Unit) {
    val c = LocalTunerColors.current
    Box(
        Modifier.defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.set_a4_value, a4),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.onSurface,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(c.surface)
                .border(1.dp, c.track.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun TuningChip(tuning: Tuning, settings: TunerSettings, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    Row(
        modifier.defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(c.surface)
            .then(if (!c.isDark) Modifier.border(1.dp, c.track.copy(alpha = 0.4f), RoundedCornerShape(50)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(tuningName(tuning), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                tuning.notes.joinToString(" ") { settings.naming.letter(NoteName.of(it).pitchClass) },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = c.muted,
                maxLines = 1,
            )
        }
        Icon(TunerIcons.ExpandMore, null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ModeSwitch(mode: DetectMode, onChange: (DetectMode) -> Unit, modifier: Modifier = Modifier) {
    val labels = listOf(
        DetectMode.Auto to stringResource(R.string.mode_auto),
        DetectMode.Pick to stringResource(R.string.mode_pick),
        DetectMode.Chromatic to stringResource(R.string.mode_chromatic),
    )
    SingleChoiceSegmentedButtonRow(modifier.widthIn(max = 400.dp)) {
        labels.forEachIndexed { i, (m, label) ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onChange(m) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                icon = {},
            ) { Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun ProblemBanner(
    text: String = stringResource(R.string.mic_unavailable),
    action: String = stringResource(R.string.retry),
    onRetry: () -> Unit,
) {
    val c = LocalTunerColors.current
    Row(
        Modifier.padding(top = 10.dp)
            .fillMaxWidth()
            .widthIn(max = 640.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .then(if (!c.isDark) Modifier.border(1.dp, c.track.copy(alpha = 0.45f), RoundedCornerShape(14.dp)) else Modifier)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, color = c.onSurface, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TuningsSheet(
    current: Tuning,
    custom: List<Tuning>,
    recent: List<Tuning>,
    naming: NoteNaming,
    undoTuning: Tuning?,
    onUndo: () -> Unit,
    onPick: (Tuning) -> Unit,
    onDelete: (Tuning) -> Unit,
    onNew: (Instrument) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalTunerColors.current
    var instrument by remember { mutableStateOf(current.instrument) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = if (undoTuning != null) 88.dp else 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tuning_title), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = c.onSurface, modifier = Modifier.weight(1f))
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Instrument.entries.forEachIndexed { i, ins ->
                        SegmentedButton(
                            selected = instrument == ins,
                            onClick = { instrument = ins },
                            shape = SegmentedButtonDefaults.itemShape(i, Instrument.entries.size),
                            icon = {},
                        ) { Text(instrumentName(ins), fontSize = 13.sp) }
                    }
                }
                if (recent.isNotEmpty()) {
                    Text(stringResource(R.string.recent_tunings), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.muted, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recent.forEach { t ->
                            Column(
                                Modifier.heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.surface2)
                                    .clickable(role = Role.Button) { onPick(t) }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(tuningName(t), color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(t.notes.joinToString(" ") { naming.letter(NoteName.of(it).pitchClass) }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted)
                                }
                            }
                        }
                    }
                }
                Tunings.presets(instrument).forEach { t -> TuningRow(t, t == current, naming, onPick, onDelete = null) }
                val mine = custom.filter { it.instrument == instrument }
                if (mine.isNotEmpty()) {
                    Text(stringResource(R.string.your_tunings), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.muted, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp))
                    mine.forEach { t -> TuningRow(t, t.id == current.id, naming, onPick, onDelete) }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onNew(instrument) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(TunerIcons.Add, null, tint = c.tuned)
                    Text(stringResource(R.string.new_custom), color = c.tuned, fontWeight = FontWeight.SemiBold)
                }
            }
            if (undoTuning != null) {
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 16.dp)) {
                    UndoBanner(tuning = undoTuning, onUndo = onUndo)
                }
            }
        }
    }
}

@Composable
private fun UndoBanner(tuning: Tuning, onUndo: () -> Unit) {
    val c = LocalTunerColors.current
    Row(
        Modifier.widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface2)
            .border(1.dp, c.track.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.deleted_tuning, tuningName(tuning)),
            color = c.onSurface,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.undo), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TuningRow(t: Tuning, selected: Boolean, naming: NoteNaming, onPick: (Tuning) -> Unit, onDelete: ((Tuning) -> Unit)?) {
    val c = LocalTunerColors.current
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.surface2 else c.surface)
            .clickable(role = Role.RadioButton, onClick = { onPick(t) })
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(tuningName(t), color = c.onSurface, fontSize = 15.sp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(t.notes.joinToString(" ") { naming.name(it) }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted)
            }
        }
        if (onDelete != null) {
            val label = stringResource(R.string.delete_tuning, t.name)
            IconButton(onClick = { onDelete(t) }) { Icon(TunerIcons.Delete, label, tint = c.muted) }
        }
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
    }
}

@Composable
private fun DoneBanner(tuning: Tuning, a4: Int, onAgain: () -> Unit) {
    val c = LocalTunerColors.current
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.surface)
            .border(1.5.dp, c.tuned.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).background(c.tuned.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(TunerIcons.Check, null, tint = c.tuned, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(pluralStringResource(R.plurals.done_title, tuning.strings, tuning.strings), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = c.onSurface)
            Text(stringResource(R.string.done_subtitle, tuningName(tuning), a4), color = c.muted, fontSize = 12.sp)
        }
        TextButton(onClick = onAgain, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.tune_again)) }
    }
}
