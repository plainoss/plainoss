package app.plainoss.speedometer.ui.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.hud_action_controls
import app.plainoss.speedometer.resources.hud_action_flip
import app.plainoss.speedometer.resources.hud_area_description
import app.plainoss.speedometer.resources.hud_exit
import app.plainoss.speedometer.resources.hud_hint_text
import app.plainoss.speedometer.resources.hud_hint_title
import app.plainoss.speedometer.resources.hud_mirror
import app.plainoss.speedometer.resources.hud_mirror_off
import app.plainoss.speedometer.resources.hud_mirror_on
import app.plainoss.speedometer.resources.hud_mirrored
import app.plainoss.speedometer.resources.hud_unmirrored
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.gauge.DigitsGauge
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.SpeedBar
import app.plainoss.speedometer.ui.theme.LocalSpeedColors
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val HUD_TAG = "hud"
const val HUD_MIRROR_LAYER_TAG = "hud_mirror_layer"
const val HUD_DIGITS_TAG = "hud_digits"
const val HUD_HINT_TAG = "hud_hint"
const val HUD_EXIT_TAG = "hud_exit"
const val HUD_MIRROR_TOGGLE_TAG = "hud_mirror_toggle"

/** How long the controls stay bright after a tap. */
private const val CONTROLS_MS = 3_000L
private const val HINT_MS = 5_500L
private const val TOAST_MS = 1_800L

/** Controls stay faintly visible at rest so the way out is always findable. */
private const val CONTROLS_REST_ALPHA = 0.28f

/**
 * The windshield HUD: a huge, mirrored speed on pure black so the glass reflects only the
 * number. Tap brightens Exit and the Mirror toggle for a few seconds; double-tap flips the
 * mirror. The first visit shows one line explaining the backwards digits ([showHint]),
 * reported once via [onHintShown]. [boost] draws the digits in pure white.
 */
@Composable
fun HudScreen(
    state: SpeedState,
    boost: Boolean,
    showHint: Boolean,
    onHintShown: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val base = SpeedTheme.colors
    val colors = if (boost) base.copy(ink = Color.White) else base
    val model = GaugeModel.from(state)
    var mirrored by rememberSaveable { mutableStateOf(true) }
    val flip by animateFloatAsState(
        if (mirrored) -1f else 1f,
        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "hud-flip",
    )

    // Controls: a tap brightens them; they dim again after a few seconds (longer with TalkBack).
    var reveal by remember { mutableIntStateOf(0) }
    var controlsBright by remember { mutableStateOf(false) }
    val a11y = LocalAccessibilityManager.current
    LaunchedEffect(reveal) {
        if (reveal == 0) return@LaunchedEffect
        controlsBright = true
        delay(a11y?.calculateRecommendedTimeoutMillis(CONTROLS_MS, containsText = true, containsControls = true) ?: CONTROLS_MS)
        controlsBright = false
    }
    val controlsAlpha by animateFloatAsState(if (controlsBright) 1f else CONTROLS_REST_ALPHA, tween(350), label = "hud-controls")

    // One-time hint.
    var hintStarted by rememberSaveable { mutableStateOf(false) }
    var hintVisible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showHint) {
        if (showHint && !hintStarted) {
            hintStarted = true
            hintVisible = true
            onHintShown()
        }
    }
    LaunchedEffect(hintVisible) {
        if (hintVisible) {
            delay(HINT_MS)
            hintVisible = false
        }
    }

    // Short message after a double-tap.
    var toast by remember { mutableStateOf<StringResource?>(null) }
    var toastKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(toastKey) {
        if (toastKey == 0) return@LaunchedEffect
        delay(TOAST_MS)
        toast = null
    }
    fun flipMirror() {
        mirrored = !mirrored
        toast = if (mirrored) Res.string.hud_mirrored else Res.string.hud_unmirrored
        toastKey++
        reveal++
    }

    val areaLabel = stringResource(Res.string.hud_area_description)
    val controlsLabel = stringResource(Res.string.hud_action_controls)
    val flipLabel = stringResource(Res.string.hud_action_flip)

    CompositionLocalProvider(LocalSpeedColors provides colors) {
        Box(
            modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { reveal++ },
                        onDoubleTap = { flipMirror() },
                    )
                }
                .semantics {
                    contentDescription = areaLabel
                    onClick(controlsLabel) { reveal++; true }
                    customActions = listOf(CustomAccessibilityAction(flipLabel) { flipMirror(); true })
                }
                .testTag(HUD_TAG),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .graphicsLayer { scaleX = flip }
                    .testTag(HUD_MIRROR_LAYER_TAG),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                DigitsGauge(model, Modifier.weight(1f).fillMaxWidth(), digitsTag = HUD_DIGITS_TAG)
                SpeedBar(
                    model,
                    Modifier
                        .padding(top = 18.dp, bottom = 64.dp)
                        .widthIn(max = 320.dp)
                        .fillMaxWidth(0.55f)
                        .height(14.dp),
                    barHeight = 5.dp,
                )
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Above the controls: the system's one-time full-screen notice can cover the top.
                AnimatedVisibility(
                    visible = hintVisible,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
                    enter = fadeIn(tween(400)),
                    exit = fadeOut(tween(800)),
                ) {
                    Column(
                        Modifier
                            .widthIn(max = 480.dp)
                            .background(base.surface1.copy(alpha = 0.92f), RoundedCornerShape(18.dp))
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                            .testTag(HUD_HINT_TAG),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(Res.string.hud_hint_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                            color = base.ink,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(Res.string.hud_hint_text),
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = base.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                AnimatedVisibility(visible = toast != null, enter = fadeIn(), exit = fadeOut()) {
                    Text(
                        toast?.let { stringResource(it) } ?: "",
                        Modifier
                            .padding(bottom = 12.dp)
                            .background(base.surface2, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        color = base.ink,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(
                    Modifier.graphicsLayer { alpha = controlsAlpha },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val mirrorName = stringResource(Res.string.hud_mirror)
                    FilledTonalButton(
                        onClick = {
                            mirrored = !mirrored
                            reveal++
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(HUD_MIRROR_TOGGLE_TAG)
                            .semantics {
                                role = Role.Switch
                                contentDescription = mirrorName
                                toggleableState = ToggleableState(mirrored)
                            },
                    ) {
                        Text(stringResource(if (mirrored) Res.string.hud_mirror_on else Res.string.hud_mirror_off))
                    }
                    Button(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp).testTag(HUD_EXIT_TAG)) {
                        Text(stringResource(Res.string.hud_exit))
                    }
                }
            }
        }
    }
}
