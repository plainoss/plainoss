package app.plainoss.speedometer.ui.float

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.action_back
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val OVERLAY_EXPLAINER_TAG = "overlay_explainer"

/**
 * Before Android's alarming "Display over other apps" page: what Float draws and what it
 * cannot see. "Not now" is never a dead end: it offers picture-in-picture when available.
 */
@Composable
fun OverlayExplainer(
    visible: Boolean,
    pipAvailable: Boolean,
    onOpenSetting: () -> Unit,
    onPip: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 12 },
        exit = fadeOut() + slideOutVertically { it / 12 },
    ) {
        val colors = SpeedTheme.colors
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                // Swallow touches so the live screen below stays inert.
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = null) { }
                .semantics { }
                .systemBarsPadding()
                .testTag(OVERLAY_EXPLAINER_TAG),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .fillMaxWidth()
                        .heightIn(min = maxHeight)
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        IconButton(onClick = onDismiss, Modifier.offset(x = (-12).dp)) {
                            Icon(AppIcons.Back, stringResource(Res.string.action_back), tint = colors.ink)
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Illustration(Modifier.padding(vertical = 18.dp))
                        Text(
                            stringResource(R.string.float_explainer_title),
                            Modifier.semantics { heading() }.widthIn(max = 420.dp),
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp),
                            color = colors.ink,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(R.string.float_explainer_text),
                            Modifier.padding(top = 10.dp).widthIn(max = 420.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Column(
                        Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(onClick = onOpenSetting, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(stringResource(R.string.float_explainer_open))
                        }
                        TextButton(
                            onClick = if (pipAvailable) onPip else onDismiss,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(if (pipAvailable) R.string.float_explainer_pip else R.string.float_explainer_not_now),
                                color = colors.ink,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A navigation map on a phone with the round speed display floating over it. */
@Composable
private fun Illustration(modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val label = stringResource(R.string.float_explainer_illustration)
    Box(modifier.size(184.dp).semantics { contentDescription = label }) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 200f
            drawCircle(Color(0xFF13171A), radius = 96 * u)
            val phone = Offset(62 * u, 30 * u)
            val phoneSize = Size(76 * u, 140 * u)
            drawRoundRect(Color(0xFFE9E6DF), phone, phoneSize, CornerRadius(12 * u))
            val road = Stroke(5 * u)
            listOf(80f, 120f).forEach { y -> drawLine(Color.White, Offset(62 * u, y * u), Offset(138 * u, y * u), road.width) }
            listOf(90f, 118f).forEach { x -> drawLine(Color.White, Offset(x * u, 30 * u), Offset(x * u, 170 * u), road.width) }
            val route = Path().apply {
                moveTo(104 * u, 170 * u)
                lineTo(104 * u, 120 * u)
                lineTo(90 * u, 96 * u)
                lineTo(90 * u, 60 * u)
                lineTo(118 * u, 40 * u)
            }
            drawPath(route, Color(0xFF2F7BD8), style = Stroke(5 * u, join = StrokeJoin.Round))
        }
        // The Float widget, in the same proportions as the real one.
        Box(
            Modifier
                .offset(x = 184.dp * (115f / 200f), y = 184.dp * (77f / 200f))
                .size(184.dp * (34f / 200f))
                .background(Color(0xFF0A0C0E), CircleShape)
                .border(2.dp, colors.amber, CircleShape)
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            Text(format.int(72), color = colors.ink, style = NumeralStyle.copy(fontSize = 15.sp))
        }
    }
}
