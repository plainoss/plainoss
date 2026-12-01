package app.plainoss.speedometer.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.speedometer.BuildConfig
import app.plainoss.speedometer.R
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.gauge.GaugeScale
import app.plainoss.speedometer.state.SpeedSettings
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.components.SwitchRow
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.Gauge
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.labelRes
import app.plainoss.speedometer.ui.live.AlertSheet
import app.plainoss.speedometer.ui.live.AlertSheetActions
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val SETTINGS_TAG = "settings"
const val SETTINGS_ALERT_TAG = "settings_alert"
const val SETTINGS_ABOUT_TAG = "settings_about"
const val SETTINGS_BATTERY_TAG = "settings_battery"
const val SETTINGS_KEEP_ON_TAG = "settings_keep_screen_on"
const val SETTINGS_TRUE_BLACK_TAG = "settings_true_black"
const val SETTINGS_HUD_BOOST_TAG = "settings_hud_boost"
const val SETTINGS_AUTO_TRIP_TAG = "settings_auto_trip"
const val SETTINGS_AUTO_PAUSE_TAG = "settings_auto_pause"
const val SETTINGS_SAVE_HISTORY_TAG = "settings_save_history"

/** Test tag of the unit option [unit]. */
fun settingsUnitTag(unit: SpeedUnit) = "settings_unit_${unit.name}"

/** Test tag of the gauge style option [style]. */
fun settingsGaugeTag(style: GaugeStyle) = "settings_gauge_${style.name}"

/**
 * The few settings there are, on purpose: units and gauge style (with live previews),
 * display toggles, the speed alert (the live screen's sheet), trip recording, the Float
 * battery help, and About & privacy.
 */
@Composable
fun SettingsScreen(ui: SpeedUi, actions: SpeedUiActions, onBack: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val app = ui.app
    val speed = ui.speed.settings
    var alertOpen by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    fun update(transform: (AppSettings) -> AppSettings) = actions.updateSettings(transform)

    ScreenScaffold(title = stringResource(R.string.settings_title), onBack = onBack, modifier = Modifier.testTag(SETTINGS_TAG)) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 32.dp),
        ) {
            Section(stringResource(R.string.settings_display))
            Label(stringResource(R.string.settings_units))
            Segmented(
                options = SpeedUnit.entries,
                selected = speed.unit,
                label = { if (it == SpeedUnit.KNOTS) stringResource(R.string.settings_unit_knots) else format.speedSymbol(it) },
                tag = ::settingsUnitTag,
                onSelect = actions::setUnit,
            )
            Text(
                stringResource(R.string.settings_gps_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            )
            Label(stringResource(R.string.settings_gauge_style))
            GaugeStylePicker(app.gaugeStyle, speed, actions::setGaugeStyle)
            SwitchRow(
                stringResource(R.string.settings_keep_screen_on),
                app.keepScreenOn,
                { on -> update { it.copy(keepScreenOn = on) } },
                Modifier.testTag(SETTINGS_KEEP_ON_TAG),
                summary = stringResource(R.string.settings_keep_screen_on_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_true_black),
                app.trueBlack,
                { on -> update { it.copy(trueBlack = on) } },
                Modifier.testTag(SETTINGS_TRUE_BLACK_TAG),
                summary = stringResource(R.string.settings_true_black_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_hud_boost),
                app.hudBoost,
                { on -> update { it.copy(hudBoost = on) } },
                Modifier.testTag(SETTINGS_HUD_BOOST_TAG),
                summary = stringResource(R.string.settings_hud_boost_summary),
            )

            Section(stringResource(R.string.settings_driving))
            NavRow(
                title = stringResource(R.string.settings_alert),
                summary = alertSummary(speed, format),
                onClick = { alertOpen = true },
                modifier = Modifier.testTag(SETTINGS_ALERT_TAG),
            )
            SwitchRow(
                stringResource(R.string.settings_auto_trip),
                speed.autoTrip,
                actions::setAutoTrip,
                Modifier.testTag(SETTINGS_AUTO_TRIP_TAG),
                summary = stringResource(R.string.settings_auto_trip_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_auto_pause),
                speed.autoPause,
                actions::setAutoPause,
                Modifier.testTag(SETTINGS_AUTO_PAUSE_TAG),
                summary = stringResource(R.string.settings_auto_pause_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_save_history),
                app.saveHistory,
                { on -> update { it.copy(saveHistory = on) } },
                Modifier.testTag(SETTINGS_SAVE_HISTORY_TAG),
                summary = stringResource(R.string.settings_save_history_summary),
            )

            Section(stringResource(R.string.settings_float))
            BatteryCard()

            Section(stringResource(R.string.settings_about))
            AboutRow(aboutOpen, onToggle = { aboutOpen = !aboutOpen })
        }
    }

    if (alertOpen) {
        AlertSheet(
            settings = speed,
            actions = AlertSheetActions(actions::setLimitInUnit, actions::stepLimit, actions::setAlertVibrate, actions::setAlertChime),
            onDismiss = { alertOpen = false },
        )
    }
}

@Composable
private fun alertSummary(settings: SpeedSettings, format: SpeedFormat): String {
    val limit = settings.limitInUnit ?: return stringResource(R.string.settings_alert_off)
    val value = format.speed(limit, settings.unit)
    return when {
        settings.alertVibrate && settings.alertChime -> stringResource(R.string.settings_alert_vibrate_chime, value)
        settings.alertVibrate -> stringResource(R.string.settings_alert_vibrate, value)
        settings.alertChime -> stringResource(R.string.settings_alert_chime, value)
        else -> stringResource(R.string.settings_alert_silent, value)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(LocalLocale.current.platformLocale),
        style = LabelStyle.copy(fontSize = 12.sp, letterSpacing = 1.6.sp),
        color = SpeedTheme.colors.amber,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun Label(text: String) {
    Text(text, fontSize = 13.sp, color = SpeedTheme.colors.muted, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
}

/** A pill-shaped segmented choice, like the prototype's unit switch. */
@Composable
private fun <T> Segmented(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    tag: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = SpeedTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(colors.surface1, RoundedCornerShape(24.dp))
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val background by animateFloatAsState(if (isSelected) 1f else 0f, label = "segment")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(colors.surface3.copy(alpha = background))
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(option) }
                    .testTag(tag(option)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = LabelStyle.copy(fontSize = 14.sp, letterSpacing = 0.4.sp),
                    color = if (isSelected) colors.ink else colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Four small live previews of the gauge styles, drawn by the real gauges at a sample speed. */
@Composable
private fun GaugeStylePicker(current: GaugeStyle, settings: SpeedSettings, onSelect: (GaugeStyle) -> Unit) {
    val colors = SpeedTheme.colors
    val sample = remember(settings.unit, settings.limitMps) { sampleModel(settings) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GaugeStyle.entries.forEach { style ->
            val selected = style == current
            val name = stringResource(style.labelRes())
            val description = stringResource(R.string.settings_gauge_style_description, name)
            val border by animateFloatAsState(if (selected) 1f else 0f, label = "gauge-border")
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .testTag(settingsGaugeTag(style))
                    .selectable(selected, role = Role.RadioButton) { onSelect(style) }
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.RadioButton
                        this.selected = selected
                    }
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.78f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.background)
                        .border(1.dp, colors.line, RoundedCornerShape(16.dp))
                        .border(1.5.dp, colors.amber.copy(alpha = border), RoundedCornerShape(16.dp))
                        .padding(6.dp),
                ) {
                    Gauge(style, sample, Modifier.fillMaxSize(), digitsTag = null)
                }
                Text(
                    name,
                    style = LabelStyle.copy(fontSize = 13.sp),
                    color = if (selected) colors.ink else colors.muted,
                    modifier = Modifier.padding(top = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 72 km/h (or the same in mph / kn) under the user's limit, for the previews. */
private fun sampleModel(settings: SpeedSettings): GaugeModel {
    val unit = settings.unit
    val mps = 20.0
    return GaugeModel(
        speed = unit.display(mps),
        speedMps = mps,
        unit = unit,
        limit = settings.limitInUnit,
        limitMps = settings.limitMps,
        over = false,
        overBy = 0,
        dimmed = false,
        scale = GaugeScale.forSpeeds(unit, mps, settings.limitMps),
        acquiring = false,
        headingDeg = 252.0,
        headingStale = false,
        altitudeM = 312.0,
        accelMps2 = 0.3,
    )
}

/** A row that opens something, with a chevron. */
@Composable
private fun NavRow(title: String, summary: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Icon(Chevron, null, Modifier.size(20.dp), tint = colors.muted)
    }
}

/**
 * Battery help for Float: why it may stop, the current state, and a button to the app's
 * system page (where Battery → Unrestricted lives). Never asks for the exemption itself.
 */
@Composable
private fun BatteryCard() {
    val colors = SpeedTheme.colors
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(isUnrestricted(context)) }
    LifecycleResumeEffect(context) {
        unrestricted = isUnrestricted(context)
        onPauseOrDispose { }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(SETTINGS_BATTERY_TAG)
            .background(colors.surface1, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.settings_float_battery_title), style = MaterialTheme.typography.titleMedium, color = colors.ink)
        Text(stringResource(R.string.settings_float_battery_body), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Box(Modifier.size(7.dp).background(if (unrestricted) colors.green else colors.amber, RoundedCornerShape(50)))
            Text(
                stringResource(if (unrestricted) R.string.settings_float_battery_unrestricted else R.string.settings_float_battery_optimized),
                fontSize = 13.sp,
                color = colors.ink,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(
            Modifier
                .padding(top = 4.dp)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface3)
                .clickable(role = Role.Button) { openBatterySettings(context) }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.settings_float_battery_open), style = LabelStyle.copy(fontSize = 14.sp), color = colors.ink)
        }
    }
}

private fun isUnrestricted(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java) ?: return false
    return power.isIgnoringBatteryOptimizations(context.packageName)
}

/** The app's own system page (Battery is one tap away there); the global list as a fallback. */
private fun openBatterySettings(context: Context) {
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    for (intent in listOf(details, fallback)) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next one.
        }
    }
}

@Composable
private fun AboutRow(open: Boolean, onToggle: () -> Unit) {
    val colors = SpeedTheme.colors
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "about-chevron")
    val state = stringResource(if (open) R.string.settings_expanded else R.string.settings_collapsed)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
            .testTag(SETTINGS_ABOUT_TAG)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_about_privacy), style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Text(stringResource(R.string.settings_about_summary), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Icon(ChevronDown, null, Modifier.size(20.dp).rotate(rotation), tint = colors.muted)
    }
    AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .background(colors.surface1, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.settings_privacy), fontSize = 14.sp, color = colors.ink.copy(alpha = 0.9f))
            AboutLine(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), null)
            AboutLine(stringResource(R.string.settings_license), stringResource(R.string.settings_license_name))
            AboutLine(stringResource(R.string.settings_source), stringResource(R.string.settings_source_url))
        }
    }
}

@Composable
private fun AboutLine(label: String, value: String?) {
    val colors = SpeedTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = colors.muted, modifier = if (value != null) Modifier.weight(0.4f) else Modifier)
        if (value != null) {
            SelectionContainer(Modifier.weight(0.6f)) { Text(value, fontSize = 13.sp, color = colors.ink) }
        }
    }
}

private fun chevron(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
    }.build()

private val Chevron = chevron("Chevron") { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
private val ChevronDown = chevron("ChevronDown") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
