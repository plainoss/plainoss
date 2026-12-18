package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.i18n.labelRes

/** Layers button that switches the base map between the available [styles]. */
@Composable
fun MapStylePicker(
    current: MapStyle,
    styles: List<MapStyle>,
    onSelect: (MapStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        SmallFloatingActionButton(onClick = { open = true }, modifier = Modifier.size(48.dp).testTag("map_style_button")) {
            Icon(AppIcons.Layers, contentDescription = stringResource(R.string.map_style_button_description, stringResource(current.labelRes)))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                stringResource(R.string.map_style_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            styles.forEach { style ->
                val isCurrent = style == current
                DropdownMenuItem(
                    text = { Text(stringResource(style.labelRes)) },
                    leadingIcon = { RadioButton(selected = isCurrent, onClick = null) },
                    onClick = {
                        open = false
                        onSelect(style)
                    },
                    modifier = Modifier
                        .testTag("map_style_${style.name}")
                        .semantics {
                            role = Role.RadioButton
                            selected = isCurrent
                        },
                )
            }
        }
    }
}
