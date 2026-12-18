package app.plainoss.babymonitor.ui

import androidx.activity.compose.BackHandler

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.session.NightLight
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.R
import app.plainoss.foundation.compose.rememberReducedMotion
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

/** A big selectable button with an optional icon (light level). */
@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: BmIcon? = null, height: Dp = 64.dp, onClick: () -> Unit) {
    Column(
        modifier
            .heightIn(min = height)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) Bm.c.surface2 else Bm.c.bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) Bm.c.accent else Bm.c.surface2, MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        icon?.let { Icon(it, if (selected) Bm.c.accent else Bm.c.fg, 22.dp) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = Bm.c.fg, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Off / Soft / Bright / Flashlight as four big buttons: one tap applies, Off is always first. The flashlight needs a
 * press-and-hold, so a sleepy tap can't blast the room. [vertical] lays them out as a slim rail for the video.
 */
@Composable
fun LightButtons(light: NightLight, hasTorch: Boolean, onChange: (NightLight) -> Unit, vertical: Boolean = false, onHint: (Boolean) -> Unit = {}) {
    val off = !light.on
    val soft = !light.torch && light.level in 0.01f..0.49f
    val bright = !light.torch && light.level >= 0.5f
    @Composable
    fun Items(itemMod: @Composable () -> Modifier) {
        Choice(stringResource(R.string.light_off), off, itemMod(), BmIcon.BULB_OFF, height = 80.dp) { onChange(NightLight.OFF) }
        Choice(stringResource(R.string.light_soft), soft, itemMod(), BmIcon.BULB, height = 80.dp) { onChange(NightLight(NightLight.SOFT)) }
        Choice(stringResource(R.string.light_bright), bright, itemMod(), BmIcon.SUN, height = 80.dp) { onChange(NightLight(NightLight.BRIGHT)) }
        if (hasTorch) TorchButton(light.torch, itemMod(), onHint) { onChange(if (light.torch) NightLight.OFF else light.copy(torch = true)) }
    }
    if (vertical) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Items { Modifier.width(76.dp) } }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Items { Modifier.weight(1f) } }
}

/** The flashlight: off with a tap; turns on with a 0.6 s hold or via tap-to-confirm fallback (WCAG 2.5.7). */
@Composable
private fun TorchButton(on: Boolean, modifier: Modifier, onHint: (Boolean) -> Unit, onToggle: () -> Unit) {
    val reduced = rememberReducedMotion()
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var tapArmed by remember(on) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(tapArmed) {
        if (tapArmed) {
            kotlinx.coroutines.delay(4_000)
            tapArmed = false
            onHint(false)
        }
    }
    val label = stringResource(R.string.light_torch)
    val accent = Bm.c.accent
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(if (on) Bm.c.surface2 else Bm.c.bg)
                .border(if (on) 2.dp else 1.dp, if (on) Bm.c.accent else Bm.c.surface2, MaterialTheme.shapes.medium)
                .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = label; onClick { onToggle(); true } }
                .pointerInput(on, tapArmed) {
                    awaitEachGesture {
                        awaitFirstDown()
                        if (on) {
                            waitForUpOrCancellation()?.let { onToggle() }
                            return@awaitEachGesture
                        }
                        var completed = false
                        val job = scope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(1f, tween(if (reduced) 300 else 600, easing = LinearEasing))
                            completed = true
                            tapArmed = false
                            onHint(false)
                            onToggle()
                        }
                        val up = waitForUpOrCancellation()
                        if (!completed) {
                            job.cancel()
                            if (up != null) {
                                if (tapArmed) {
                                    tapArmed = false
                                    onHint(false)
                                    onToggle()
                                } else {
                                    tapArmed = true
                                    onHint(true)
                                }
                            }
                        }
                        scope.launch { progress.snapTo(0f) }
                    }
                }
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(BmIcon.TORCH, if (on) Bm.c.accent else Bm.c.fg, 22.dp)
                if (progress.value > 0f) Canvas(Modifier.size(30.dp)) {
                    drawArc(accent, -90f, 360f * progress.value, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round), size = Size(size.width, size.height), topLeft = Offset.Zero)
                }
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = Bm.c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!on) {
                Text(
                    stringResource(if (tapArmed) R.string.turn_on else R.string.light_hold),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (tapArmed) Bm.c.accent else Bm.c.muted,
                )
            }
        }
    }
}

/**
 * The night light card: four big buttons (one tap applies; Off first), a thin brightness slider while the glow is
 * on, and the confirmed state from the nursery. Swipe down or tap outside to close.
 */
@Composable
fun LightSheet(
    light: NightLight,
    hasTorch: Boolean,
    onChange: (NightLight) -> Unit,
    onClose: () -> Unit,
    status: (@Composable () -> Unit)? = null,
) {
    var hint by remember { mutableStateOf(false) }
    BackHandler(true, onClose)
    BottomSheet(onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.light_title), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
                status?.invoke()
            }
            RoundIcon(BmIcon.CLOSE, stringResource(R.string.done), onClose)
        }
        LightButtons(light, hasTorch, onChange, onHint = { hint = it })
        if (hint) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Small(stringResource(R.string.light_torch_hold_hint), color = Bm.c.warn, align = TextAlign.Center)
                TextLink(stringResource(R.string.turn_on), { hint = false; onChange(light.copy(torch = true)) })
            }
        }
        if (light.level > 0f) {
            var local by remember(light.level) { mutableFloatStateOf(light.level) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(BmIcon.BULB, Bm.c.muted, 18.dp)
                val brightnessLabel = stringResource(R.string.light_brightness)
                Slider(
                    value = local, onValueChange = { local = it }, onValueChangeFinished = { onChange(light.copy(level = local.coerceAtLeast(0.05f))) },
                    valueRange = 0.05f..1f, modifier = Modifier.weight(1f).semantics { contentDescription = brightnessLabel },
                    colors = SliderDefaults.colors(thumbColor = Bm.c.accent, activeTrackColor = Bm.c.accent, inactiveTrackColor = Bm.c.surface2),
                )
                Icon(BmIcon.SUN, Bm.c.muted, 22.dp)
            }
        }
        if (hasTorch) Small(stringResource(R.string.light_torch_hint), Modifier.fillMaxWidth(), align = TextAlign.Center)
    }
}

/** The status shown in the parent's light card: "Sending…" until the nursery confirms. */
@Composable
fun ParentLightStatus(ui: ParentUi, now: Long) {
    // Only the uncertain moment needs words; once the nursery confirms, the selected button says it all.
    if (ui.sending > now) Text(stringResource(R.string.sending), style = MaterialTheme.typography.bodyMedium, color = Bm.c.warn)
}

/** Light controls on top of the video: a bulb at thumb height that opens the slim four-button rail. */
@Composable
fun VideoLightRail(ui: ParentUi, engine: ParentEngine, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(open, ui.light) {
        if (open) {
            kotlinx.coroutines.delay(5_000)
            open = false
            hint = false
        }
    }
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open) {
            Column(Modifier.clip(MaterialTheme.shapes.large).background(Color(0xCC000000)).padding(8.dp)) {
                BmTheme(Bm.c) { LightButtons(ui.light, ui.hasTorch, engine::setLight, vertical = true, onHint = { hint = it }) }
            }
            if (hint) Text(stringResource(R.string.light_torch_hold_hint), Modifier.widthIn(max = 160.dp), style = MaterialTheme.typography.labelSmall, color = Color.White, textAlign = TextAlign.End)
        } else {
            RoundIcon(
                BmIcon.BULB, stringResource(R.string.light_title), { open = true },
                tint = if (ui.light.on) Bm.c.accentInk else Color.White,
                background = if (ui.light.on) Bm.c.accent else Color(0xB8000000),
            )
        }
    }
}
