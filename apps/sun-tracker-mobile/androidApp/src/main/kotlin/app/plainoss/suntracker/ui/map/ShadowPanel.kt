package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.theme.SunTheme
import app.plainoss.suntracker.ui.theme.TabularNumbers

/**
 * Pole shadow controls and readouts: height (log slider, numeric field, presets), unit,
 * shadow length, direction and ratio, and a side-elevation drawing.
 */
@Composable
fun ShadowPanel(
    sun: SunState,
    onPoleHeight: (Double) -> Unit,
    onUnit: (LengthUnit) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.map_shadow_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            UnitToggle(sun.unit, onUnit)
        }
        ShadowReadout(sun)
        PoleHeightEditor(sun.poleHeightMeters, sun.unit, onPoleHeight)
    }
}

@Composable
private fun UnitToggle(unit: LengthUnit, onUnit: (LengthUnit) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.testTag("unit_toggle")) {
        LengthUnit.entries.forEachIndexed { i, u ->
            val unitName = stringResource(u.spokenNameRes)
            SegmentedButton(
                selected = u == unit,
                onClick = { onUnit(u) },
                shape = SegmentedButtonDefaults.itemShape(i, LengthUnit.entries.size),
                modifier = Modifier.semantics { contentDescription = unitName },
            ) { Text(u.symbol) }
        }
    }
}

@Composable
private fun ShadowReadout(sun: SunState) {
    val shadow = sun.shadow
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            ElevationDiagram(sun.sun.altitude, Modifier.size(width = 112.dp, height = 80.dp).padding(4.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = shadow?.let { Format.length(it.length, sun.unit) } ?: stringResource(R.string.map_no_shadow),
                style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                modifier = Modifier.testTag("map_shadow_length"),
            )
            val secondary = MaterialTheme.colorScheme.onSurfaceVariant
            if (shadow == null) {
                Text(stringResource(R.string.map_sun_below_horizon), style = MaterialTheme.typography.bodyMedium, color = secondary)
            } else {
                Text(
                    stringResource(R.string.map_shadow_toward, Format.degrees(shadow.azimuth, 0), Format.compass(shadow.azimuth)),
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers),
                    color = secondary,
                )
                val ratio = shadow.length / sun.poleHeightMeters
                Text(
                    stringResource(R.string.map_shadow_ratio, Format.fixed(ratio, 2)),
                    style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                    color = secondary,
                )
            }
        }
    }
}

@Composable
private fun PoleHeightEditor(meters: Double, unit: LengthUnit, onPoleHeight: (Double) -> Unit) {
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(PoleHeight.format(meters, unit)) }
    val input = PoleHeight.parse(text, unit)
    val fieldLabel = stringResource(
        when (unit) {
            LengthUnit.Meters -> R.string.map_pole_height_in_metres
            LengthUnit.Feet -> R.string.map_pole_height_in_feet
        },
    )
    val sliderLabel = stringResource(R.string.map_pole_height)
    val sliderState = stringResource(
        when (unit) {
            LengthUnit.Meters -> R.string.map_height_metres
            LengthUnit.Feet -> R.string.map_height_feet
        },
        PoleHeight.format(meters, unit),
    )

    // Follow outside changes (slider, preset, unit) unless the text already means this height.
    LaunchedEffect(meters, unit) {
        val current = PoleHeight.parse(text, unit)
        if (current !is HeightInput.Valid || !PoleHeight.isSame(current.meters, meters)) text = PoleHeight.format(meters, unit)
    }

    val errorMessage = heightError(input, unit)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Pole, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(sliderLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            OutlinedTextField(
                value = text,
                onValueChange = { value ->
                    text = value
                    (PoleHeight.parse(value, unit) as? HeightInput.Valid)?.let { onPoleHeight(it.meters) }
                },
                singleLine = true,
                isError = errorMessage != null,
                suffix = { Text(unit.symbol) },
                textStyle = MaterialTheme.typography.bodyLarge.merge(TabularNumbers),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier
                    .width(132.dp)
                    .testTag("pole_height_field")
                    .semantics {
                        contentDescription = fieldLabel
                        if (errorMessage != null) error(errorMessage)
                    },
            )
        }
        errorMessage?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.End).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Slider(
            value = PoleHeight.toSlider(meters),
            onValueChange = { onPoleHeight(PoleHeight.fromSlider(it, unit)) },
            modifier = Modifier.semantics {
                contentDescription = sliderLabel
                stateDescription = sliderState
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PoleHeight.presets(unit).forEach { preset ->
                FilterChip(
                    selected = PoleHeight.isSame(preset.meters, meters),
                    onClick = { onPoleHeight(preset.meters) },
                    label = { Text(if (preset.person) stringResource(R.string.map_pole_preset_person, preset.label) else preset.label) },
                )
            }
        }
    }
}

@Composable
private fun heightError(input: HeightInput, unit: LengthUnit): String? = when (input) {
    is HeightInput.Valid -> null
    HeightInput.Empty -> stringResource(R.string.map_pole_height_empty)
    HeightInput.NotANumber -> stringResource(R.string.map_pole_height_not_a_number)
    HeightInput.OutOfRange -> stringResource(R.string.map_pole_height_out_of_range, PoleHeight.rangeText(unit))
}

/** Unit name for screen readers. */
private val LengthUnit.spokenNameRes: Int
    get() = when (this) {
        LengthUnit.Meters -> R.string.map_unit_metres
        LengthUnit.Feet -> R.string.map_unit_feet
    }

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ShadowPanelPreview() {
    SunTheme(dark = false) {
        Surface { ShadowPanel(previewSun(), onPoleHeight = {}, onUnit = {}, modifier = Modifier.padding(16.dp)) }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ShadowPanelNightPreview() {
    SunTheme(dark = true) {
        Surface {
            ShadowPanel(
                previewSun(epochMillis = 1_795_899_600_000L, unit = LengthUnit.Feet),
                onPoleHeight = {},
                onUnit = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** Munich on 28 Nov 2026, 12:30 local time, unless told otherwise. */
internal fun previewSun(epochMillis: Long = 1_795_865_400_000L, unit: LengthUnit = LengthUnit.Meters) = SunState(
    place = Place("Munich", "Marienplatz, Bavaria, Germany", GeoPoint(48.1374, 11.5755), "Europe/Berlin"),
    placeSource = PlaceSource.Saved,
    epochMillis = epochMillis,
    followNow = false,
    poleHeightMeters = 1.8,
    unit = unit,
)
