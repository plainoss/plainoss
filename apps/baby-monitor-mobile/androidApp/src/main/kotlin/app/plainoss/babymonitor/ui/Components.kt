package app.plainoss.babymonitor.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.R
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberReducedMotion
import app.plainoss.foundation.compose.rememberWindowWidthClass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A full-height screen with safe-area padding and the theme background. Adapts width to [WindowWidthClass]. */
@Composable
fun Screen(
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    padding: Dp = 22.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val widthClass = rememberWindowWidthClass()
    val maxW = when (widthClass) {
        WindowWidthClass.Compact -> 560.dp
        WindowWidthClass.Medium -> 640.dp
        WindowWidthClass.Expanded -> 720.dp
    }
    val horizPad = when (widthClass) {
        WindowWidthClass.Compact -> padding
        WindowWidthClass.Medium -> maxOf(padding, 32.dp)
        WindowWidthClass.Expanded -> maxOf(padding, 40.dp)
    }
    Box(Modifier.fillMaxSize().background(Bm.c.bg), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .widthIn(max = maxW)
                .fillMaxSize()
                .let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
                .padding(horizontal = horizPad, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.headlineMedium, color = Bm.c.fg)
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = Bm.c.muted, align: TextAlign? = null) {
    Text(text, modifier, style = MaterialTheme.typography.bodyLarge, color = color, textAlign = align)
}

@Composable
fun Small(text: String, modifier: Modifier = Modifier, color: Color = Bm.c.muted, align: TextAlign? = null) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), color = color, textAlign = align)
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, sub: String? = null) {
    val reduced = rememberReducedMotion()
    val bg by animateColorAsState(if (enabled) Bm.c.accent else Bm.c.surface2, tween(if (reduced) 0 else 180))
    val ink = if (enabled) Bm.c.accentInk else Bm.c.muted
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (sub != null) 14.dp else 20.dp, vertical = if (sub != null) 10.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, sub: String? = null) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(Bm.c.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = if (sub != null) 14.dp else 20.dp, vertical = if (sub != null) 10.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = Bm.c.fg, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = Bm.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    Box(
        modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = Bm.c.surface, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(color)
            .let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** A big choice card with an icon tile, used on the role screen. */
@Composable
fun ChoiceCard(icon: BmIcon, title: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(Bm.c.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Bm.c.surface2), contentAlignment = Alignment.Center) {
            Icon(icon, Bm.c.accent, 28.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = Bm.c.fg)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = Bm.c.muted)
        }
        Text("›", style = MaterialTheme.typography.headlineSmall, color = Bm.c.muted)
    }
}

@Composable
fun Chip(
    text: String,
    modifier: Modifier = Modifier,
    dot: Color? = null,
    color: Color = Bm.c.muted,
    background: Color = Bm.c.surface,
    icon: BmIcon? = null,
    iconTint: Color = color,
) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (icon != null) Icon(icon, iconTint, 14.dp)
    }
}

/** Two or three options in a pill. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Bm.c.surface).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) Bm.c.surface2 else Color.Transparent, tween(if (reduced) 0 else 180))
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), color = if (on) Bm.c.fg else Bm.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * An action tile (Watch, Talk, Glow). [onPress] supports both press-and-hold and a quick tap-to-toggle fallback
 * (WCAG 2.5.7). [hint] adds a secondary cue (e.g. "hold", "Soft").
 */
@Composable
fun ActionTile(
    icon: BmIcon,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    hint: String? = null,
    onClick: (() -> Unit)? = null,
    onPress: ((Boolean) -> Unit)? = null,
) {
    val reduced = rememberReducedMotion()
    val bg by animateColorAsState(if (active) Bm.c.accent else Bm.c.surface, tween(if (reduced) 0 else 180))
    val fg by animateColorAsState(if (active) Bm.c.accentInk else Bm.c.fg, tween(if (reduced) 0 else 180))
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed && !reduced) 0.94f else 1f, tween(if (reduced) 0 else 120))
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .let { m ->
                when {
                    onPress != null -> m.pointerInput(active) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            if (active) {
                                val up = waitForUpOrCancellation()
                                if (up != null) onPress(false)
                                return@awaitEachGesture
                            }
                            val downAt = System.nanoTime()
                            pressed = true
                            onPress(true)
                            val up = waitForUpOrCancellation()
                            pressed = false
                            if (up == null) {
                                onPress(false)
                            } else {
                                val heldMs = (System.nanoTime() - downAt) / 1_000_000L
                                if (heldMs >= 350L) onPress(false)
                            }
                        }
                    }.semantics { onClick(label) { onPress(!active); true } }
                    onClick != null -> m.clickable(role = Role.Button, onClick = onClick)
                    else -> m
                }
            }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size((24 * scale).dp), contentAlignment = Alignment.Center) { Icon(icon, fg, 24.dp) }
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp, lineHeight = 14.sp), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp), color = fg.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/**
 * A button that acts after being held for [holdMs], with a tap-to-confirm fallback (WCAG 2.5.7) so users who cannot
 * sustain a long press can still stop monitoring in two discrete taps while stray toddler taps stay guarded.
 */
@Composable
fun HoldButton(text: String, onHeld: () -> Unit, modifier: Modifier = Modifier, holdMs: Int = 1500) {
    val reduced = rememberReducedMotion()
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var confirmTap by remember { mutableStateOf(false) }
    LaunchedEffect(confirmTap) {
        if (confirmTap) {
            delay(6_000)
            confirmTap = false
        }
    }
    if (confirmTap) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Small(stringResource(R.string.stop_confirm_title), color = Bm.c.fg, align = TextAlign.Center)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.cancel), { confirmTap = false }, Modifier.weight(1f))
                PrimaryButton(stringResource(R.string.stop), { confirmTap = false; onHeld() }, Modifier.weight(1f))
            }
        }
        return
    }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(50))
            .background(Bm.c.surface)
            .drawBehind {
                drawRect(Bm_alertFill, size = size.copy(width = size.width * progress.value))
            }
            .pointerInput(reduced) {
                awaitEachGesture {
                    awaitFirstDown()
                    var completed = false
                    val job = scope.launch {
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        completed = true
                        onHeld()
                    }
                    val up = waitForUpOrCancellation()
                    job.cancel()
                    if (!completed && up != null) confirmTap = true
                    scope.launch { progress.animateTo(0f, tween(if (reduced) 0 else 200)) }
                }
            }
            .semantics { role = Role.Button; contentDescription = text; onClick(text) { onHeld(); true } }
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Bm.c.fg)
    }
}

private val Bm_alertFill = Color(0x66FF8F7A)

/** A slow breathing dot, for the nursery night screen; steady when reduced motion is enabled. */
@Composable
fun BreathingDot(color: Color, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    if (reduced) {
        Canvas(modifier.size(28.dp)) {
            drawCircle(color.copy(alpha = 0.85f), radius = 7.dp.toPx())
        }
        return
    }
    val t = rememberInfiniteTransition()
    val s by t.animateFloat(1f, 1.8f, infiniteRepeatable(tween(2000), RepeatMode.Reverse))
    val a by t.animateFloat(0.85f, 0.35f, infiniteRepeatable(tween(2000), RepeatMode.Reverse))
    Canvas(modifier.size(28.dp)) {
        drawCircle(color.copy(alpha = a), radius = 7.dp.toPx() * s)
    }
}

/** A thin level meter. */
@Composable
fun LevelBar(level: Float, modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    val reduced = rememberReducedMotion()
    val shown by animateFloatAsState(level, tween(if (reduced) 0 else 120))
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Bm.c.surface2)) {
        Box(Modifier.fillMaxWidth(shown.coerceIn(0f, 1f)).height(4.dp).background(color))
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    val reduced = rememberReducedMotion()
    val track = Bm.c.surface2
    if (reduced) {
        Canvas(modifier.size(40.dp)) {
            val w = 4.dp.toPx()
            drawCircle(track, style = Stroke(w))
            drawArc(color, -90f, 120f, false, style = Stroke(w))
        }
        return
    }
    val t = rememberInfiniteTransition()
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)))
    Canvas(modifier.size(40.dp)) {
        val w = 4.dp.toPx()
        drawCircle(track, style = Stroke(w))
        drawArc(color, angle, 90f, false, style = Stroke(w))
    }
}

/** Theme-aware confirmation before stopping active monitoring. */
@Composable
fun StopConfirmDialog(isParent: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Bm.c.surface,
        titleContentColor = Bm.c.fg,
        textContentColor = Bm.c.muted,
        title = { Text(stringResource(R.string.stop_confirm_title)) },
        text = { Text(stringResource(if (isParent) R.string.stop_confirm_text_parent else R.string.stop_confirm_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.stop_confirm_yes), color = Bm.c.alert)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.stop_confirm_no), color = Bm.c.accent)
            }
        },
    )
}

/** Localized duration string ("5 s", "12 min", "2 h 14 min"). */
@Composable
fun formatDurationLocalized(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> stringResource(R.string.dur_sec, s.toInt())
        s < 3600 -> stringResource(R.string.dur_min, (s / 60).toInt())
        else -> {
            val h = (s / 3600).toInt()
            val m = ((s % 3600) / 60).toInt()
            if (m == 0) stringResource(R.string.dur_hr, h) else stringResource(R.string.dur_hr_min, h, m)
        }
    }
}

/** Centered content in a box (for overlays). */
@Composable
fun Centered(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)

@Composable
fun RowScope.Weighted(content: @Composable () -> Unit) = Box(Modifier.weight(1f)) { content() }

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
