package app.plainoss.suntracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.BuildConfig

private const val PRIVACY_URL = "https://github.com/plainoss/plainoss/blob/main/docs/sun-tracker-privacy.md"
private const val SOURCE_URL = "https://github.com/plainoss/plainoss/tree/main/apps/sun-tracker-mobile"
private const val ISSUES_URL = "https://github.com/plainoss/plainoss/issues"

/** Version, credits and links to the privacy policy and source code. */
@Composable
fun AboutFooter(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    // A device without a browser throws; the links are optional, so ignore that.
    val open = { url: String -> runCatching { uriHandler.openUri(url) }; Unit }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.testTag("about_footer"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Sun Tracker ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
        Text(
            "Free and open source by PlainOSS. No ads, no tracking: sun calculations run on your phone.",
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        Text(
            "Sun positions: NOAA solar algorithm. Maps: OpenFreeMap, © OpenMapTiles, © OpenStreetMap contributors. Satellite: Sentinel-2 cloudless by EOX (Copernicus Sentinel data). Time zones: IANA tz database and timezone-boundary-builder (ODbL, © OpenStreetMap contributors).",
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { open(PRIVACY_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Privacy policy") }
            TextButton(onClick = { open(SOURCE_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Source code") }
            TextButton(onClick = { open(ISSUES_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Report an issue") }
        }
    }
}
