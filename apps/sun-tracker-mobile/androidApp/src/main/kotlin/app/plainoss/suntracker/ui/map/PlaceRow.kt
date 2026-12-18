package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.theme.TabularNumbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/**
 * A place in search results, favorites or recents: name, address line, and that place's
 * sunrise and sunset on [date]. Trailing buttons star the place and, for recents, remove it.
 */
@Composable
fun PlaceRow(
    place: Place,
    date: LocalDate,
    icon: ImageVector,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
) {
    // The sun day takes a few hundred solar positions, so it is computed off the main thread.
    val preview by produceState<SunPreview?>(null, place.key, place.zoneId, date) {
        value = withContext(Dispatchers.Default) {
            SearchModel.sunPreview(SunCalendar.sunDay(date, place.point.latitude, place.point.longitude, place.zoneId), place.zoneId)
        }
    }
    val showLabel = stringResource(R.string.place_show_sun_for, place.name)
    ListItem(
        modifier = modifier.clickable(onClickLabel = showLabel, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(place.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(place.detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                preview?.let {
                    val (text, spoken) = when (it) {
                        SunPreview.UpAllDay -> stringResource(R.string.place_sun_up_all_day).let { s -> s to s }
                        SunPreview.DownAllDay -> stringResource(R.string.place_sun_down_all_day).let { s -> s to s }
                        is SunPreview.Times -> stringResource(R.string.place_sun_times, it.sunrise, it.sunset) to
                            stringResource(R.string.place_sun_times_spoken, it.sunrise, it.sunset)
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { contentDescription = spoken },
                    )
                }
            }
        },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) AppIcons.Star else AppIcons.StarOutline,
                        contentDescription = stringResource(if (isFavorite) R.string.place_remove_favorite else R.string.place_add_favorite, place.name),
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(AppIcons.Close, contentDescription = stringResource(R.string.place_remove_recent, place.name))
                    }
                }
            }
        },
    )
}
