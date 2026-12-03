package app.plainoss.speedometer.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.speedometer.BuildConfig
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.settings_float_battery_body
import app.plainoss.speedometer.resources.settings_float_battery_open
import app.plainoss.speedometer.resources.settings_float_battery_optimized
import app.plainoss.speedometer.resources.settings_float_battery_title
import app.plainoss.speedometer.resources.settings_float_battery_unrestricted
import app.plainoss.speedometer.ui.settings.SETTINGS_BATTERY_TAG
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

/** Android's [SpeedPlatform]: window flags, the animator setting and Float's battery help. */
@Stable
object AndroidSpeedPlatform : SpeedPlatform {
    override val versionName: String = BuildConfig.VERSION_NAME

    override val floatSettings: (@Composable () -> Unit) = { BatteryCard() }

    @Composable
    override fun reducedMotion(): Boolean {
        val context = LocalContext.current
        return remember(context) {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }
    }

    @Composable
    override fun KeepScreenOn(enabled: Boolean) {
        val view = LocalView.current
        DisposableEffect(view, enabled) {
            view.keepScreenOn = enabled
            onDispose { view.keepScreenOn = false }
        }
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
        Text(stringResource(Res.string.settings_float_battery_title), style = MaterialTheme.typography.titleMedium, color = colors.ink)
        Text(stringResource(Res.string.settings_float_battery_body), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Box(Modifier.size(7.dp).background(if (unrestricted) colors.green else colors.amber, RoundedCornerShape(50)))
            Text(
                stringResource(if (unrestricted) Res.string.settings_float_battery_unrestricted else Res.string.settings_float_battery_optimized),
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
            Text(stringResource(Res.string.settings_float_battery_open), style = LabelStyle.copy(fontSize = 14.sp), color = colors.ink)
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

