package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.theme.PhaseColors

/** Whether the AR view can show the camera, and if not, why. */
enum class CameraAccess {
    /** Not asked yet: show the explanation first. */
    NeedsExplanation,
    Granted,

    /** Declined once or skipped; asking again is still possible. */
    Declined,

    /** Denied permanently: only system settings can grant it. */
    Blocked,
    NoCamera,

    /** The camera exists but could not be opened. */
    Failed,
    ;

    val showsCamera: Boolean get() = this == Granted
}

/** Explains why the camera is useful before the system permission dialog appears. */
@Composable
fun CameraExplanation(onContinue: () -> Unit, onUseDrawnSky: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().safeDrawingPadding().padding(32.dp).testTag("ar_permission"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(AppIcons.Camera, contentDescription = null, tint = PhaseColors.Sun, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.ar_camera_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.ar_camera_body),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onContinue, modifier = Modifier.widthIn(min = 200.dp)) { Text(stringResource(R.string.ar_camera_continue)) }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onUseDrawnSky) { Text(stringResource(R.string.ar_camera_use_drawn_sky), color = Color.White) }
    }
}

/** Shown over the drawn sky to say why there is no camera image and how to turn it on. */
@Composable
fun DrawnSkyNotice(
    access: CameraAccess,
    onAllowCamera: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    suppressNonActionable: Boolean = false,
) {
    val (message, action) = when (access) {
        CameraAccess.Declined, CameraAccess.NeedsExplanation -> R.string.ar_camera_off to (R.string.ar_camera_use to onAllowCamera)
        CameraAccess.Blocked -> R.string.ar_camera_blocked to (R.string.ar_camera_open_settings to onOpenSettings)
        CameraAccess.NoCamera -> if (suppressNonActionable) return else R.string.ar_camera_none to null
        CameraAccess.Failed -> if (suppressNonActionable) return else R.string.ar_camera_failed to null
        CameraAccess.Granted -> return
    }
    val compact = action == null
    Surface(color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White, shape = RoundedCornerShape(50), modifier = modifier) {
        Row(
            Modifier.padding(start = if (compact) 12.dp else 16.dp, end = if (compact) 12.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(message),
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(vertical = if (compact) 6.dp else 14.dp),
            )
            if (action != null) {
                TextButton(onClick = action.second) { Text(stringResource(action.first), color = PhaseColors.Sun) }
            }
        }
    }
}
