package app.plainoss.tuner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.ToneKind
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.ui.res.*
import app.plainoss.tuner.ui.theme.LocalTunerColors
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun WelcomeScreen(onStart: () -> Unit) {
    val c = LocalTunerColors.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Canvas(Modifier.size(64.dp)) {
            drawRoundRect(c.surface, cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()))
            // The launcher icon's dial: a gauge arc with the needle standing upright, in tune.
            val w = size.width
            val r = w * 0.3f
            val pivot = Offset(w / 2, w * 0.68f)
            drawArc(c.muted, 205f, 130f, false, Offset(pivot.x - r, pivot.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            drawLine(c.tuned, pivot, Offset(pivot.x, pivot.y - r * 1.15f), 3.5.dp.toPx(), StrokeCap.Round)
            drawCircle(c.tuned, 4.dp.toPx(), pivot)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.app_title), fontSize = 40.sp, fontWeight = FontWeight.Black, color = c.onSurface, modifier = Modifier.semantics { heading() })
            Text(stringResource(Res.string.welcome_body), fontSize = 17.sp, color = c.muted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(Res.string.welcome_point_offline, Res.string.welcome_point_ads, Res.string.welcome_point_private).forEach {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(c.tuned))
                    Text(stringResource(it), color = c.onSurface, fontSize = 15.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text(stringResource(Res.string.welcome_start), fontSize = 16.sp) }
            Text(stringResource(Res.string.welcome_mic_note), color = c.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun MicScreen(blocked: Boolean, onAllow: () -> Unit, onByEar: () -> Unit) {
    val c = LocalTunerColors.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(c.surface), contentAlignment = Alignment.Center) {
            Icon(TunerIcons.MicOff, null, tint = c.muted, modifier = Modifier.size(32.dp))
        }
        Text(stringResource(Res.string.mic_title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = c.onSurface, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(stringResource(Res.string.mic_body), color = c.muted, textAlign = TextAlign.Center)
        if (blocked) Text(stringResource(Res.string.mic_blocked_note), color = c.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Button(onClick = onAllow, modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).height(52.dp)) {
            Text(stringResource(if (blocked) Res.string.mic_open_settings else Res.string.mic_allow))
        }
        FilledTonalButton(onClick = onByEar, modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).height(52.dp)) {
            Text(stringResource(Res.string.mic_by_ear))
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    val c = LocalTunerColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(TunerIcons.Back, stringResource(Res.string.back), tint = c.onSurface) }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.onSurface, modifier = Modifier.weight(1f).semantics { heading() })
        action()
    }
}

@Composable
internal fun ReferenceScreen(
    tuning: Tuning,
    naming: NoteNaming,
    onPlay: (Int) -> Unit,
    showUseMic: Boolean,
    onUseMic: () -> Unit,
    onBack: () -> Unit,
) {
    val c = LocalTunerColors.current
    var playing by remember { mutableStateOf(-1) }
    LaunchedEffect(playing) { if (playing >= 0) { delay(2500); playing = -1 } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(stringResource(Res.string.ref_title), onBack)
        Text(stringResource(Res.string.ref_body), color = c.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.weight(1f).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(tuning.notes) { i, midi ->
                val active = playing == i
                Column(
                    Modifier.height(92.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (active) c.tuned.copy(alpha = 0.25f) else c.surface)
                        .clickable(role = Role.Button) { playing = i; onPlay(i) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(naming.letter(NoteName.of(midi).pitchClass), fontSize = 32.sp, fontWeight = FontWeight.Black, color = if (active) c.tuned else c.onSurface)
                    Text(stringResource(Res.string.custom_string, tuning.stringNumber(i)) + " · " + naming.name(midi), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted)
                }
            }
        }
        if (showUseMic) {
            TextButton(onClick = onUseMic, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp)) {
                Text(stringResource(Res.string.ref_use_mic))
            }
        }
    }
}

@Composable
internal fun SettingsScreen(settings: TunerSettings, update: ((TunerSettings) -> TunerSettings) -> Unit, onBack: () -> Unit) {
    val c = LocalTunerColors.current
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(stringResource(Res.string.settings), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Setting(stringResource(Res.string.set_a4), stringResource(Res.string.set_a4_desc)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton(TunerIcons.Remove, stringResource(Res.string.set_a4_lower), settings.a4 > Pitches.MIN_A4) { update { it.copy(a4 = it.a4 - 1) } }
                    Text(stringResource(Res.string.set_a4_value, settings.a4), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = c.onSurface, modifier = Modifier.widthIn(min = 110.dp), textAlign = TextAlign.Center)
                    StepButton(TunerIcons.Add, stringResource(Res.string.set_a4_raise), settings.a4 < Pitches.MAX_A4) { update { it.copy(a4 = it.a4 + 1) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(432, 440, 442).forEach { hz ->
                        TextButton(onClick = { update { it.copy(a4 = hz) } }) {
                            Text("$hz Hz", fontFamily = FontFamily.Monospace, color = if (settings.a4 == hz) c.tuned else c.muted)
                        }
                    }
                }
            }
            Setting(stringResource(Res.string.set_display), stringResource(Res.string.set_display_desc)) {
                Choice(settings.style, listOf(
                    DisplayStyle.Dial to Res.string.style_dial, DisplayStyle.Strobe to Res.string.style_strobe,
                    DisplayStyle.Field to Res.string.style_field, DisplayStyle.Trace to Res.string.style_trace,
                )) { s -> update { it.copy(style = s) } }
            }
            Setting(stringResource(Res.string.set_precision), stringResource(Res.string.set_precision_desc)) {
                val labels = TunerSettings.TOLERANCES.map { it to stringResource(Res.string.precision_value, it) }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    labels.forEachIndexed { i, (v, label) ->
                        SegmentedButton(settings.toleranceCents == v, { update { it.copy(toleranceCents = v) } }, SegmentedButtonDefaults.itemShape(i, labels.size), icon = {}) { Text(label) }
                    }
                }
            }
            Toggle(stringResource(Res.string.set_advance), stringResource(Res.string.set_advance_desc), settings.autoAdvance) { v -> update { it.copy(autoAdvance = v) } }
            Toggle(stringResource(Res.string.set_haptics), null, settings.haptics) { v -> update { it.copy(haptics = v) } }
            Toggle(stringResource(Res.string.set_lock_sound), null, settings.lockSound) { v -> update { it.copy(lockSound = v) } }
            Toggle(stringResource(Res.string.set_keep_on), null, settings.keepScreenOn) { v -> update { it.copy(keepScreenOn = v) } }
            Setting(stringResource(Res.string.set_tone), null) {
                Choice(settings.tone, listOf(ToneKind.Pluck to Res.string.tone_pluck, ToneKind.Sine to Res.string.tone_sine)) { t -> update { it.copy(tone = t) } }
            }
            Setting(stringResource(Res.string.set_naming), null) {
                Choice(settings.naming, listOf(
                    NoteNaming.English to Res.string.naming_english, NoteNaming.German to Res.string.naming_german,
                    NoteNaming.Solfege to Res.string.naming_solfege,
                )) { n -> update { it.copy(naming = n) } }
            }
            Toggle(stringResource(Res.string.set_left), null, settings.leftHanded) { v -> update { it.copy(leftHanded = v) } }
            Setting(stringResource(Res.string.set_theme), null) {
                Choice(settings.theme, listOf(
                    ThemeChoice.System to Res.string.theme_system, ThemeChoice.Light to Res.string.theme_light,
                    ThemeChoice.Dark to Res.string.theme_dark, ThemeChoice.Black to Res.string.theme_black,
                )) { t -> update { it.copy(theme = t) } }
            }
            Text(stringResource(Res.string.about), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(20.dp))
        }
    }
}

@Composable
private fun Setting(title: String, description: String?, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalTunerColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.onSurface)
        content()
        if (description != null) Text(description, fontSize = 12.sp, color = c.muted)
    }
}

@Composable
private fun Toggle(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalTunerColors.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.onSurface)
            if (description != null) Text(description, fontSize = 12.sp, color = c.muted)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> Choice(value: T, options: List<Pair<T, StringResource>>, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (v, label) ->
            SegmentedButton(value == v, { onPick(v) }, SegmentedButtonDefaults.itemShape(i, options.size), icon = {}) {
                Text(stringResource(label), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalTunerColors.current
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surface2)) {
        Icon(icon, label, tint = if (enabled) c.onSurface else c.muted)
    }
}

/** Editor for a new custom tuning, starting from the current tuning's notes. */
@Composable
internal fun CustomTuningScreen(
    base: Tuning,
    naming: NoteNaming,
    a4: Int,
    onPlay: (Int) -> Unit,
    onSave: (Tuning) -> Unit,
    onBack: () -> Unit,
) {
    val c = LocalTunerColors.current
    var notes by rememberSaveable { mutableStateOf(base.notes) }
    var name by rememberSaveable { mutableStateOf("") }
    val defaultName = stringResource(Res.string.custom_name_default)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(stringResource(Res.string.custom_title), onBack) {
            Button(onClick = {
                val id = "c" + kotlin.random.Random.nextLong(1L shl 40).toString(36)
                onSave(Tuning(id, name.trim().ifEmpty { defaultName }, base.instrument, notes, custom = true))
            }, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(Res.string.save)) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { if (it.length <= 32) name = it.replace('\n', ' ').replace('\r', ' ').replace('|', ' ') },
                label = { Text(stringResource(Res.string.custom_name)) }, placeholder = { Text(defaultName) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.custom_string_count), color = c.onSurface, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                StepButton(TunerIcons.Remove, stringResource(Res.string.custom_fewer), notes.size > base.instrument.minStrings) { notes = notes.dropLast(1) }
                Text("${notes.size}", fontFamily = FontFamily.Monospace, color = c.onSurface, modifier = Modifier.padding(horizontal = 14.dp))
                StepButton(TunerIcons.Add, stringResource(Res.string.custom_more), notes.size < base.instrument.maxStrings) { notes = notes + (notes.last() + 5).coerceAtMost(MAX_NOTE) }
            }
            Text(stringResource(Res.string.custom_strings).uppercase(), fontSize = 11.sp, letterSpacing = 1.sp, color = c.muted, modifier = Modifier.padding(top = 12.dp))
            notes.forEachIndexed { i, midi ->
                val number = notes.size - i
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.custom_string, number), color = c.muted, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onPlay(midi) }) { Icon(TunerIcons.Play, stringResource(Res.string.custom_play, number), tint = c.tuned) }
                    StepButton(TunerIcons.Remove, stringResource(Res.string.custom_lower, number), midi > MIN_NOTE) { notes = notes.toMutableList().also { it[i] = midi - 1 } }
                    Text(naming.name(midi), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = c.onSurface, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 52.dp))
                    StepButton(TunerIcons.Add, stringResource(Res.string.custom_raise, number), midi < MAX_NOTE) { notes = notes.toMutableList().also { it[i] = midi + 1 } }
                }
            }
            Text(stringResource(Res.string.ref_hint), fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
}

/** The tracker hears 27–1600 Hz, so custom notes stay within A0 (21) … G6 (91). */
private const val MIN_NOTE = 21
private const val MAX_NOTE = 91
