package app.plainoss.babymonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.AlertStyle
import app.plainoss.babymonitor.session.gentleAlert
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun SettingsScreen(
    controller: AppController,
    onBack: () -> Unit,
    /** Pair one more baby phone: null while a session runs. */
    onAddBabyPhone: (() -> Unit)? = null,
) {
    val app by controller.state.collectAsState()
    val s = app.settings
    val isParent = app.mode == PhoneMode.PARENT
    val perms = controller.platform.permissions
    Screen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(BmIcon.BACK, stringResource(Res.string.back), onBack)
            Text(stringResource(Res.string.settings), Modifier.weight(1f).height(44.dp).let { it }, style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
        }
        if (isParent) {
            Section(stringResource(Res.string.set_alerts)) {
                AlertModeSetting(controller, app.parent, s.alerts)
                Small(stringResource(Res.string.set_alert_style))
                Segmented(
                    listOf(stringResource(Res.string.set_alert_loud), stringResource(Res.string.set_alert_gentle)),
                    if (s.style == AlertStyle.GENTLE) 1 else 0,
                    { i -> controller.updateSettings { it.copy(alertStyle = if (i == 1) AlertStyle.GENTLE.name else AlertStyle.LOUD.name) } },
                )
                // Plays the chosen style: the looping alarm, or the chime and vibration.
                SecondaryButton(stringResource(if (s.style == AlertStyle.GENTLE) Res.string.set_test_gentle else Res.string.set_test_alarm), {
                    if (s.style == AlertStyle.GENTLE) gentleAlert(controller.platform)
                    else {
                        controller.testAlarm()
                    }
                })
                ToggleRow(stringResource(Res.string.set_speaker), s.loudspeaker) { on ->
                    controller.updateSettings { it.copy(loudspeaker = on) }
                    controller.platform.media.setLoudspeaker(on)
                }
            }
        }
        if (isParent) {
            Section(stringResource(Res.string.set_video)) {
                Small(stringResource(Res.string.set_video_auto_off))
                val opts = listOf(5, 10, 20)
                Segmented(
                    opts.map { stringResource(Res.string.set_minutes, it) },
                    opts.indexOf(s.videoAutoStopMinutes).coerceAtLeast(0),
                    { i -> controller.updateSettings { it.copy(videoAutoStopMinutes = opts[i]) } },
                )
            }
            Section(stringResource(Res.string.set_display)) {
                Small(stringResource(Res.string.set_night_mode))
                val modes = listOf("auto", "on", "off")
                Segmented(
                    listOf(stringResource(Res.string.set_night_auto), stringResource(Res.string.set_night_on), stringResource(Res.string.set_night_off)),
                    modes.indexOf(s.nightMode).coerceAtLeast(0),
                    { i -> controller.updateSettings { it.copy(nightMode = modes[i]) } },
                )
                ToggleRow(stringResource(Res.string.set_show_hears), s.showHears) { on -> controller.updateSettings { it.copy(showHears = on) } }
                Small(stringResource(Res.string.set_show_hears_body))
            }
        }
        perms.batteryOptimized()?.let { optimized ->
            Section(stringResource(Res.string.set_reliability)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Body(stringResource(if (optimized) Res.string.set_battery_limited else Res.string.set_battery_ok), Modifier.weight(1f), color = if (optimized) Bm.c.warn else Bm.c.fg)
                    if (optimized) TextLink(stringResource(Res.string.set_fix), { perms.requestBatteryExemption() })
                }
            }
        }
        if (isParent) {
            if (app.pairings.parents.isNotEmpty()) Section(stringResource(Res.string.set_baby_phones)) {
                app.pairings.parents.forEach { p ->
                    val label = listOfNotNull(babyPhoneLabel(p, app.pairings.parents), p.babyName.ifBlank { null }).joinToString(" · ")
                    PairedPhoneRow(label, onUnpair = { controller.forgetBabyPhone(p.roomId) })
                }
                onAddBabyPhone?.let { TextLink("+ " + stringResource(Res.string.picker_add), it) }
            }
        } else app.pairings.nursery?.let { room ->
            Section(stringResource(Res.string.set_parent_phones)) {
                val labels = parentPhoneLabels(room.parents)
                room.parents.forEach { p -> PairedPhoneRow(labels.getValue(p.id), onUnpair = { controller.unpairParentPhone(p.id) }) }
                var confirmAll by remember { mutableStateOf(false) }
                if (confirmAll) {
                    Body(stringResource(Res.string.set_unpair_confirm), color = Bm.c.fg)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(stringResource(Res.string.cancel), { confirmAll = false }, Modifier.weight(1f))
                        PrimaryButton(stringResource(Res.string.set_unpair_nursery), { controller.deleteNurseryRoom(); confirmAll = false }, Modifier.weight(1f))
                    }
                } else if (room.parents.isNotEmpty()) {
                    SecondaryButton(stringResource(Res.string.set_unpair_nursery), { confirmAll = true })
                }
            }
        }
        Section(stringResource(Res.string.set_about)) {
            Body(stringResource(Res.string.set_privacy))
            Body(stringResource(Res.string.set_safety))
            Small(controller.api.baseUrl)
        }
    }
}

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

/** A paired phone in Settings, with "Unpair" (asked again before it happens). */
@Composable
private fun PairedPhoneRow(label: String, onUnpair: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Body(label, Modifier.weight(1f), color = Bm.c.fg)
            if (!confirm) TextLink(stringResource(Res.string.set_unpair_short), { confirm = true })
        }
        if (confirm) {
            Small(stringResource(Res.string.set_unpair_confirm))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(Res.string.cancel), { confirm = false }, Modifier.weight(1f))
                PrimaryButton(stringResource(Res.string.set_unpair_short), { confirm = false; onUnpair() }, Modifier.weight(1f))
            }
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
