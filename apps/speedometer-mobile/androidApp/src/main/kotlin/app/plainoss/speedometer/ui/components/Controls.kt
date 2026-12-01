package app.plainoss.speedometer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

/** A full-width row with a title, optional summary and a switch; the whole row toggles. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val colors = SpeedTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.amber,
                checkedThumbColor = colors.onAmber,
                checkedBorderColor = colors.amber,
                uncheckedTrackColor = colors.surface3,
                uncheckedThumbColor = colors.muted,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )
    }
}

/** Small upper-case tag such as "Auto". */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, dim: Boolean = false) {
    val colors = SpeedTheme.colors
    Text(
        text = text.uppercase(LocalLocale.current.platformLocale),
        modifier = modifier
            .background(if (dim) colors.surface2 else colors.amber.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        style = LabelStyle.copy(fontSize = 11.sp, letterSpacing = 0.9.sp),
        color = if (dim) colors.muted else colors.amber,
        maxLines = 1,
    )
}

/** A stat with an upper-case label over a big tabular value and a small unit. */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    dimmed: Boolean = false,
    compact: Boolean = false,
) {
    val colors = SpeedTheme.colors
    Column(
        modifier = modifier
            .background(colors.surface1, RoundedCornerShape(14.dp))
            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label.uppercase(LocalLocale.current.platformLocale),
            style = LabelStyle.copy(fontSize = 11.sp, letterSpacing = 1.sp),
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildAnnotatedString {
                append(value)
                if (unit != null) {
                    withStyle(SpanStyle(fontSize = 12.sp, color = colors.muted, fontWeight = FontWeight.Medium)) { append(" $unit") }
                }
            },
            style = if (compact) NumeralStyle.copy(fontSize = 20.sp, lineHeight = 24.sp) else NumeralStyle.copy(fontSize = 26.sp, lineHeight = 30.sp),
            color = if (dimmed) colors.muted else colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Keeps the display awake while this is composed and [enabled]. */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}
