package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.AlertStyle
import app.plainoss.babymonitor.session.gentleAlert
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.ParentEngine
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsScreen(
    controller: AppController,
    onBack: () -> Unit,
    /** Pair one more baby phone: null while a session runs. */
    onAddBabyPhone: (() -> Unit)? = null,
    /** Pair one more parent phone (baby mode): null while a session runs. */
    onAddParentPhone: (() -> Unit)? = null,
) {
    val app by controller.state.collectAsState()
    val s = app.settings
    val isParent = app.mode == PhoneMode.PARENT
    val perms = controller.platform.permissions
    Screen {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundIcon(BmIcon.BACK, stringResource(R.string.back), onBack)
            Text(stringResource(R.string.settings), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
        }
        if (isParent) {
            Section(stringResource(R.string.set_alerts)) {
                AlertModeSetting(controller, app.parent, s.alerts)
                Small(stringResource(R.string.set_alert_style))
                Segmented(
                    listOf(stringResource(R.string.set_alert_loud), stringResource(R.string.set_alert_gentle)),
                    if (s.style == AlertStyle.GENTLE) 1 else 0,
                    { i -> controller.updateSettings { it.copy(alertStyle = if (i == 1) AlertStyle.GENTLE.name else AlertStyle.LOUD.name) } },
                )
                // Plays the chosen style: the looping alarm, or the chime and vibration.
                SecondaryButton(stringResource(if (s.style == AlertStyle.GENTLE) R.string.set_test_gentle else R.string.set_test_alarm), {
                    if (s.style == AlertStyle.GENTLE) gentleAlert(controller.platform)
                    else {
                        controller.testAlarm()
                    }
                })
            }
        }
        if (isParent) {
            Section(stringResource(R.string.set_video)) {
                Small(stringResource(R.string.set_video_auto_off))
                val opts = listOf(5, 10, 20)
                Segmented(
                    opts.map { stringResource(R.string.set_minutes, it) },
                    opts.indexOf(s.videoAutoStopMinutes).coerceAtLeast(0),
                    { i -> controller.updateSettings { it.copy(videoAutoStopMinutes = opts[i]) } },
                )
            }
            Section(stringResource(R.string.set_display)) {
                Small(stringResource(R.string.set_night_mode))
                val modes = listOf("auto", "on", "off")
                Segmented(
                    listOf(stringResource(R.string.set_night_auto), stringResource(R.string.set_night_on), stringResource(R.string.set_night_off)),
                    modes.indexOf(s.nightMode).coerceAtLeast(0),
                    { i -> controller.updateSettings { it.copy(nightMode = modes[i]) } },
                )
                Small(stringResource(R.string.set_night_mode_body))
                ToggleRow(stringResource(R.string.set_show_hears), s.showHears) { on -> controller.updateSettings { it.copy(showHears = on) } }
                Small(stringResource(R.string.set_show_hears_body))
            }
        }
        var optimized by remember { mutableStateOf(perms.batteryOptimized()) }
        var fullScreenAllowed by remember(isParent) { mutableStateOf(if (isParent) perms.fullScreenAlertsAllowed() else null) }
        // Re-check after the user taps "Fix" and comes back from OS Settings.
        LaunchedEffect(optimized, fullScreenAllowed, isParent) {
            while (optimized == true || fullScreenAllowed == false) {
                delay(1_500)
                optimized = perms.batteryOptimized()
                if (isParent) fullScreenAllowed = perms.fullScreenAlertsAllowed()
            }
        }
        if (optimized != null || fullScreenAllowed == false) {
            Section(stringResource(R.string.set_reliability)) {
                if (optimized != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Body(stringResource(if (optimized == true) R.string.set_battery_limited else R.string.set_battery_ok), Modifier.weight(1f), color = if (optimized == true) Bm.c.warn else Bm.c.fg)
                        if (optimized == true) TextLink(stringResource(R.string.set_fix), { perms.requestBatteryExemption() })
                    }
                }
                if (fullScreenAllowed == false) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Body(stringResource(R.string.set_fullscreen_limited), Modifier.weight(1f), color = Bm.c.warn)
                        TextLink(stringResource(R.string.set_fix), { perms.requestFullScreenAlerts() })
                    }
                }
            }
        }
        if (isParent) {
            if (app.pairings.parents.isNotEmpty()) Section(stringResource(R.string.set_baby_phones)) {
                app.pairings.parents.forEach { p ->
                    key(p.roomId) {
                        val label = listOfNotNull(babyPhoneLabel(p, app.pairings.parents), p.babyName.ifBlank { null }).joinToString(" · ")
                        PairedPhoneRow(
                            label,
                            currentName = p.babyName,
                            nameHint = stringResource(R.string.baby_name_label),
                            onRename = { controller.setBabyName(p.roomId, it) },
                            onUnpair = { controller.forgetBabyPhone(p.roomId) },
                        )
                    }
                }
                onAddBabyPhone?.let { TextLink("+ " + stringResource(R.string.picker_add), it) }
            }
        } else app.pairings.nursery?.let { room ->
            Section(stringResource(R.string.set_parent_phones)) {
                val labels = parentPhoneLabels(room.parents, room.parentNames)
                room.parents.forEach { p ->
                    key(p.id) {
                        PairedPhoneRow(
                            labels.getValue(p.id),
                            currentName = room.parentNames[p.id].orEmpty(),
                            nameHint = stringResource(R.string.set_phone_name_label),
                            onRename = { controller.setParentName(p.id, it) },
                            onUnpair = { controller.unpairParentPhone(p.id) },
                        )
                    }
                }
                onAddParentPhone?.let { TextLink("+ " + stringResource(R.string.add_parent_phone), it) }
                var confirmAll by remember { mutableStateOf(false) }
                if (confirmAll) {
                    AlertDialog(
                        onDismissRequest = { confirmAll = false },
                        title = { Text(stringResource(R.string.set_unpair_nursery)) },
                        text = { Text(stringResource(R.string.set_unpair_confirm)) },
                        confirmButton = {
                            TextButton(onClick = { controller.deleteNurseryRoom(); confirmAll = false }) {
                                Text(stringResource(R.string.set_unpair_nursery), color = Bm.c.alert)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmAll = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }
                if (room.parents.isNotEmpty()) {
                    SecondaryButton(stringResource(R.string.set_unpair_nursery), { confirmAll = true })
                }
            }
        }
        Section(stringResource(R.string.set_about)) {
            Body(stringResource(R.string.set_privacy))
            Body(stringResource(R.string.set_safety))
            if (!controller.api.baseUrl.startsWith(PROD_SERVER_URL)) Small(controller.api.baseUrl)
        }
    }
}

private const val PROD_SERVER_URL = "https://babymonitor.plainoss.app"

/** What alerts: while monitoring through the [engine] (on to the baby phone), otherwise stored for the next session. */
@Composable
private fun AlertModeSetting(controller: AppController, engine: ParentEngine?, stored: AlertMode) {
    if (engine == null) {
        AlertModeChoice(stored) { m -> controller.updateSettings { it.copy(alertMode = m.name) } }
        return
    }
    val ui by engine.ui.collectAsState()
    AlertModeChoice(ui.alertMode, engine::setAlertMode)
}

/** A paired phone in Settings, with inline "Rename" and "Unpair" (asked again before unpairing). */
@Composable
private fun PairedPhoneRow(
    label: String,
    currentName: String,
    nameHint: String,
    onRename: (String) -> Unit,
    onUnpair: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var draft by remember(currentName) { mutableStateOf(currentName) }
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Body(label, Modifier.weight(1f), color = Bm.c.fg)
            if (!confirm && !renaming) {
                TextLink(stringResource(R.string.set_rename), { draft = currentName; renaming = true }, color = Bm.c.muted)
                TextLink(stringResource(R.string.set_unpair_short), { confirm = true })
            }
        }
        if (renaming) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(40) },
                label = { Text(nameHint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onRename(draft); renaming = false }),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Bm.c.accent, unfocusedBorderColor = Bm.c.surface2,
                    focusedLabelColor = Bm.c.accent, cursorColor = Bm.c.accent,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.cancel), { renaming = false }, Modifier.weight(1f))
                PrimaryButton(stringResource(R.string.save), { onRename(draft); renaming = false }, Modifier.weight(1f))
            }
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.set_unpair_short)) },
                text = { Text(stringResource(R.string.set_unpair_confirm)) },
                confirmButton = {
                    TextButton(onClick = { confirm = false; onUnpair() }) {
                        Text(stringResource(R.string.set_unpair_short), color = Bm.c.alert)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Bm.c.accent)
        content()
    }
}

@Composable
private fun ToggleRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Body(label, Modifier.weight(1f), color = Bm.c.fg)
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Bm.c.accent, checkedThumbColor = Bm.c.accentInk))
    }
}
