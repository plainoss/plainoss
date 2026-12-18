package app.plainoss.speedometer.ui.onboarding

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.gauge.GaugeModel
import app.plainoss.speedometer.gauge.GaugeScale
import app.plainoss.speedometer.state.LocationGate
import app.plainoss.speedometer.ui.gauge.DigitsGauge
import app.plainoss.speedometer.ui.gauge.LimitBar
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt

const val LOCATION_CARD_TAG = "location_card"

/**
 * A gently moving sample speed shown behind the permission card, so the first screen
 * already looks like the app. Decorative: hidden from screen readers.
 */
@Composable
fun SpeedPreview(unit: SpeedUnit, modifier: Modifier = Modifier) {
    val limit = when (unit) {
        SpeedUnit.KMH -> 80
        SpeedUnit.MPH -> 50
        SpeedUnit.KNOTS -> 40
    }
    val reduced = rememberReducedMotion()
    val wobble = if (reduced) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "preview")
        val animated by transition.animateFloat(-1f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "preview-speed")
        animated
    }
    val speed = (limit * (0.6f + 0.06f * wobble)).roundToInt()
    val model = GaugeModel(
        speed = speed,
        speedMps = unit.toMps(speed.toDouble()),
        unit = unit,
        limit = limit,
        limitMps = unit.toMps(limit.toDouble()),
        over = false,
        overBy = 0,
        dimmed = false,
        scale = GaugeScale.forSpeeds(unit, 0.0, unit.toMps(limit.toDouble())),
    )
    Column(modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
        DigitsGauge(model, Modifier.weight(1f).fillMaxWidth(), digitsTag = null)
        LimitBar(model, Modifier.widthIn(max = 200.dp).fillMaxWidth().padding(top = 8.dp))
    }
}

/** Callbacks of the location card. */
data class LocationCardActions(
    val requestPermission: () -> Unit,
    val openAppSettings: () -> Unit,
)

/**
 * Asks for location in place (intro), or explains a refusal or approximate-only access with
 * Try again and Open settings.
 */
@Composable
fun LocationCard(gate: LocationGate, actions: LocationCardActions, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Column(
        modifier = modifier.testTag(LOCATION_CARD_TAG).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (gate) {
            LocationGate.Denied, LocationGate.Approximate -> {
                val approximate = gate == LocationGate.Approximate
                Text(
                    stringResource(if (approximate) R.string.location_approximate_title else R.string.location_denied_title),
                    style = LabelStyle.copy(fontSize = 26.sp, letterSpacing = 0.sp, lineHeight = 30.sp),
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(if (approximate) R.string.location_approximate_text else R.string.location_denied_text),
                    fontSize = 15.sp,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (approximate) {
                    PrimaryButton(stringResource(R.string.action_try_again), actions.requestPermission)
                    OutlinedButton(
                        onClick = actions.openAppSettings,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(stringResource(R.string.action_open_settings), color = colors.ink, style = LabelStyle.copy(fontSize = 16.sp))
                    }
                } else {
                    PrimaryButton(stringResource(R.string.action_open_settings), actions.openAppSettings)
                }
            }
            else -> {
                Text(
                    stringResource(R.string.location_intro),
                    style = LabelStyle.copy(fontSize = 21.sp, letterSpacing = 0.sp, lineHeight = 27.sp),
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                PrimaryButton(stringResource(R.string.location_allow), actions.requestPermission)
                Text(stringResource(R.string.location_fine_print), fontSize = 12.sp, color = colors.muted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    val colors = SpeedTheme.colors
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.amber, contentColor = colors.onAmber),
    ) {
        Text(text, style = LabelStyle.copy(fontSize = 16.sp))
    }
}

/** Preview speed above the card; used by the live screen while location is not ready. */
@Composable
fun LocationGateLayout(
    gate: LocationGate,
    unit: SpeedUnit,
    landscape: Boolean,
    actions: LocationCardActions,
    modifier: Modifier = Modifier,
) {
    if (landscape) {
        Row(
            modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            SpeedPreview(unit, Modifier.weight(1f).fillMaxSize())
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { LocationCard(gate, actions) }
        }
    } else {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val previewHeight = (maxHeight * 0.42f).coerceIn(140.dp, 360.dp)
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SpeedPreview(unit, Modifier.fillMaxWidth().height(previewHeight))
                LocationCard(gate, actions, Modifier.widthIn(max = 520.dp).padding(top = 24.dp))
            }
        }
    }
}
