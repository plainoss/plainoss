package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.resources.*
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
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.platform.LocalSunPlatform

private const val PRIVACY_URL = "https://github.com/plainoss/plainoss/blob/main/docs/sun-tracker-privacy.md"
private const val SOURCE_URL = "https://github.com/plainoss/plainoss/tree/main/apps/sun-tracker-mobile"
private const val ISSUES_URL = "https://github.com/plainoss/plainoss/issues"

/** Version, credits and links to the privacy policy and source code. */
@Composable
fun AboutFooter(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val platform = LocalSunPlatform.current
    // A device without a browser throws; the links are optional, so ignore that.
    val open = { url: String -> runCatching { uriHandler.openUri(url) }; Unit }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.testTag("about_footer"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(stringResource(Res.string.about_version, platform.appName, platform.versionName), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(Res.string.about_summary),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        Text(
            stringResource(Res.string.about_credits),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { open(PRIVACY_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.about_privacy_policy)) }
            TextButton(onClick = { open(SOURCE_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.about_source_code)) }
            TextButton(onClick = { open(ISSUES_URL) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.about_report_issue)) }
        }
    }
}
