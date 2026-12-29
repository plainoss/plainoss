package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.components.LocationChip
import app.plainoss.suntracker.ui.theme.PhaseColors

/** Place chip and favourite toggle; both tinted to read on the current sky. */
@Composable
internal fun SkyTopBar(
    place: Place,
    isFavorite: Boolean,
    chrome: SkyChrome,
    onOpenSearch: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            LocationChip(place, onOpenSearch, containerColor = chrome.container, contentColor = chrome.content)
        }
        IconButton(
            onClick = onToggleFavorite,
            colors = IconButtonDefaults.iconButtonColors(contentColor = if (isFavorite) PhaseColors.Sun else chrome.content),
        ) {
            Icon(
                if (isFavorite) AppIcons.Star else AppIcons.StarOutline,
                contentDescription = stringResource(if (isFavorite) R.string.sky_favorite_remove else R.string.sky_favorite_add, place.name),
            )
        }
    }
}

/** Shown while the device location is being looked up. */
@Composable
internal fun LocatingHint(chrome: SkyChrome, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(horizontal = 24.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), color = chrome.content, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sky_locating), style = MaterialTheme.typography.labelLarge, color = chrome.content)
    }
}

/** Invites the user to swap the fallback place for their own location. */
@Composable
internal fun FallbackPlaceCard(
    place: Place,
    locating: Boolean,
    chrome: SkyChrome,
    onUseLocation: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = chrome.container,
        contentColor = chrome.content,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.sky_fallback_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                stringResource(R.string.sky_fallback_body, place.name),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.content.copy(alpha = 0.8f),
            )
            FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = onUseLocation,
                    enabled = !locating,
                    colors = ButtonDefaults.buttonColors(containerColor = PhaseColors.Sun, contentColor = Color(0xFF2A1A00)),
                    modifier = Modifier.testTag(SkyTags.USE_LOCATION),
                ) {
                    Icon(AppIcons.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sky_use_my_location))
                }
                OutlinedButton(
                    onClick = onSearch,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = chrome.content),
                    modifier = Modifier.testTag("sky_search"),
                ) {
                    Icon(AppIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sky_search))
                }
            }
        }
    }
}
