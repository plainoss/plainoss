package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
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

/** Compact single-pill prompt below the hero to swap the fallback place for the device location. */
@Composable
internal fun FallbackLocationPill(
    locating: Boolean,
    onUseLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        Button(
            onClick = onUseLocation,
            enabled = !locating,
            colors = ButtonDefaults.buttonColors(containerColor = PhaseColors.Sun, contentColor = Color(0xFF2A1A00)),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag(SkyTags.USE_LOCATION),
        ) {
            Icon(AppIcons.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.sky_use_my_location))
        }
    }
}
