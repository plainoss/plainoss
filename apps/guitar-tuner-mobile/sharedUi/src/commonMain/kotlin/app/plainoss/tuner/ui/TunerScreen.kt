package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.InputProblem
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerUiState
import app.plainoss.tuner.ui.display.DialDisplay
import app.plainoss.tuner.ui.display.DisplayModel
import app.plainoss.tuner.ui.display.FieldDisplay
import app.plainoss.tuner.ui.display.ListeningDot
import app.plainoss.tuner.ui.display.StrobeDisplay
import app.plainoss.tuner.ui.display.TraceDisplay
import app.plainoss.tuner.ui.res.*
import app.plainoss.tuner.ui.theme.LocalTunerColors
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TunerScreen(
    controller: TunerController,
    state: TunerUiState,
    settings: TunerSettings,
    custom: List<Tuning>,
    problem: InputProblem,
    micGranted: Boolean,
    onRequestMic: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReference: () -> Unit,
    onNewCustom: () -> Unit,
) {
    val c = LocalTunerColors.current
    var sheetOpen by remember { mutableStateOf(false) }
    var showDone by remember { mutableStateOf(false) }
    LaunchedEffect(state.allDone) {
        if (state.allDone) { delay(500); showDone = true } else showDone = false
    }
    val r = state.reading
    val active = when (settings.mode) {
        DetectMode.Chromatic -> null
        DetectMode.Pick -> state.selected
        DetectMode.Auto -> if (r.hasSignal) r.targetIndex else null
    }
    val hint = hintText(r, state.tuning, settings.mode, state.selected,
        lockedCurrent = r.targetIndex?.let { state.done.getOrNull(it) } == true, allDone = state.allDone, naming = settings.naming)
    val model = DisplayModel(r, hint, readingDescription(r, settings.naming), settings.toleranceCents, settings.naming, state.history)

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TuningChip(state.tuning, settings, onClick = { sheetOpen = true }) }
            if (micGranted && problem == InputProblem.None) ListeningDot(r.levelDb, r.hasSignal, Modifier.padding(end = 8.dp))
            IconButton(onClick = onOpenReference, colors = IconButtonDefaults.iconButtonColors(containerColor = c.surface)) {
                Icon(TunerIcons.Speaker, stringResource(Res.string.ref_title), tint = c.onSurface, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.size(6.dp))
            IconButton(onClick = onOpenSettings, colors = IconButtonDefaults.iconButtonColors(containerColor = c.surface)) {
                Icon(TunerIcons.Settings, stringResource(Res.string.settings), tint = c.onSurface, modifier = Modifier.size(20.dp))
            }
        }
        if (problem == InputProblem.MicUnavailable) {
            ProblemBanner(onRetry = { controller.startListening() })
        } else if (!micGranted) {
            ProblemBanner(text = stringResource(Res.string.mic_title), action = stringResource(Res.string.mic_allow), onRetry = onRequestMic)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // Landscape phones: display on the left, mode switch and strings on the right.
            val landscape = maxWidth > maxHeight && maxWidth > 560.dp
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
                ModeSwitch(settings.mode, controller::setMode, Modifier.padding(vertical = 8.dp))
                Headstock(
                    tuning = state.tuning, naming = settings.naming, active = active, done = state.done,
                    leftHanded = settings.leftHanded, onSelect = controller::selectString, onPlay = controller::playReference,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            if (landscape) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    display(Modifier.weight(1.1f).fillMaxHeight())
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    display(Modifier.weight(1f).fillMaxWidth())
                    controls()
                }
            }
        }
    }

    if (sheetOpen) {
        TuningsSheet(
            current = state.tuning, custom = custom, naming = settings.naming,
            onPick = { controller.selectTuning(it.id); sheetOpen = false },
            onDelete = { controller.deleteCustomTuning(it.id) },
            onNew = { sheetOpen = false; onNewCustom() },
            onDismiss = { sheetOpen = false },
        )
    }
    if (showDone) {
        DoneDialog(state.tuning, settings.a4, onDone = { showDone = false }, onAgain = { showDone = false; controller.tuneAgain() })
    }
}

@Composable
private fun TuningChip(tuning: Tuning, settings: TunerSettings, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    Row(
        modifier.clip(RoundedCornerShape(50)).background(c.surface).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(tuningName(tuning), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            tuning.notes.joinToString(" ") { settings.naming.letter(NoteName.of(it).pitchClass) },
            fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted, maxLines = 1,
        )
        Icon(TunerIcons.ExpandMore, null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ModeSwitch(mode: DetectMode, onChange: (DetectMode) -> Unit, modifier: Modifier = Modifier) {
    val labels = listOf(
        DetectMode.Auto to stringResource(Res.string.mode_auto),
        DetectMode.Pick to stringResource(Res.string.mode_pick),
        DetectMode.Chromatic to stringResource(Res.string.mode_chromatic),
    )
    SingleChoiceSegmentedButtonRow(modifier.widthIn(max = 400.dp)) {
        labels.forEachIndexed { i, (m, label) ->
            SegmentedButton(
                selected = mode == m, onClick = { onChange(m) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size), icon = {},
            ) { Text(label, fontSize = 13.sp, maxLines = 1) }
        }
    }
}

@Composable
private fun ProblemBanner(text: String = stringResource(Res.string.mic_unavailable), action: String = stringResource(Res.string.retry), onRetry: () -> Unit) {
    val c = LocalTunerColors.current
    Row(
        Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = c.onSurface, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text(action) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TuningsSheet(
    current: Tuning,
    custom: List<Tuning>,
    naming: app.plainoss.tuner.music.NoteNaming,
    onPick: (Tuning) -> Unit,
    onDelete: (Tuning) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalTunerColors.current
    var instrument by remember { mutableStateOf(current.instrument) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.tuning_title), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = c.onSurface, modifier = Modifier.weight(1f))
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Instrument.entries.forEachIndexed { i, ins ->
                    SegmentedButton(selected = instrument == ins, onClick = { instrument = ins }, shape = SegmentedButtonDefaults.itemShape(i, Instrument.entries.size), icon = {}) {
                        Text(instrumentName(ins), fontSize = 13.sp)
                    }
                }
            }
            Tunings.presets(instrument).forEach { t -> TuningRow(t, t == current, naming, onPick, onDelete = null) }
            val mine = custom.filter { it.instrument == instrument }
            if (mine.isNotEmpty()) {
                Text(stringResource(Res.string.your_tunings).uppercase(), fontSize = 11.sp, letterSpacing = 1.sp, color = c.muted, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp))
                mine.forEach { t -> TuningRow(t, t.id == current.id, naming, onPick, onDelete) }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onNew).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(TunerIcons.Add, null, tint = c.tuned)
                Text(stringResource(Res.string.new_custom), color = c.tuned, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TuningRow(t: Tuning, selected: Boolean, naming: app.plainoss.tuner.music.NoteNaming, onPick: (Tuning) -> Unit, onDelete: ((Tuning) -> Unit)?) {
    val c = LocalTunerColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) c.surface2 else c.surface)
            .clickable(role = Role.RadioButton, onClick = { onPick(t) }).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(tuningName(t), color = c.onSurface, fontSize = 15.sp)
            Text(t.notes.joinToString(" ") { naming.name(it) }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted)
        }
        if (onDelete != null) {
            val label = stringResource(Res.string.delete_tuning, t.name)
            IconButton(onClick = { onDelete(t) }) { Icon(TunerIcons.Delete, label, tint = c.muted) }
        }
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
    }
}

@Composable
private fun DoneDialog(tuning: Tuning, a4: Int, onDone: () -> Unit, onAgain: () -> Unit) {
    val c = LocalTunerColors.current
    Dialog(onDismissRequest = onDone) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(c.surface).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(76.dp).clip(RoundedCornerShape(50)).background(c.tuned.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(TunerIcons.Check, null, tint = c.tuned, modifier = Modifier.size(40.dp))
            }
            Text(pluralStringResource(Res.plurals.done_title, tuning.strings, tuning.strings), fontWeight = FontWeight.Bold, fontSize = 22.sp, color = c.onSurface)
            Text(stringResource(Res.string.done_subtitle, tuningName(tuning), a4), color = c.muted, fontSize = 13.sp)
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.done)) }
            TextButton(onClick = onAgain) { Text(stringResource(Res.string.tune_again)) }
        }
    }
}
