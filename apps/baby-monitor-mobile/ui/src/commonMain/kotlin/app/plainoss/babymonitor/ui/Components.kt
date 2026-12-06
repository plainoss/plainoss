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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** A full-height screen with safe-area padding and the theme background. Scrolls when content is taller. */
@Composable
fun Screen(
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    padding: Dp = 22.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Bm.c.bg), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
                .padding(horizontal = padding, vertical = 12.dp),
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
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val bg by animateColorAsState(if (enabled) Bm.c.accent else Bm.c.surface2)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = if (enabled) Bm.c.accentInk else Bm.c.muted)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(Bm.c.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Bm.c.fg)
    }
}

@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    Text(
        text,
        modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        style = MaterialTheme.typography.labelLarge,
        color = color,
    )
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
    }
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, dot: Color? = null, color: Color = Bm.c.muted, background: Color = Bm.c.surface) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1)
    }
}

/** Two or three options in a pill. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Bm.c.surface).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) Bm.c.surface2 else Color.Transparent)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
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

/** An action tile (Watch, Talk, Glow). [onPress] makes it a hold-to-use control. */
@Composable
fun ActionTile(
    icon: BmIcon,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onPress: ((Boolean) -> Unit)? = null,
) {
    val bg by animateColorAsState(if (active) Bm.c.accent else Bm.c.surface)
    val fg by animateColorAsState(if (active) Bm.c.accentInk else Bm.c.fg)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f)
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .let { m ->
                when {
                    onPress != null -> m.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            pressed = true
                            onPress(true)
                            waitForUpOrCancellation()
                            pressed = false
                            onPress(false)
                        }
                    }.semantics { onClick(label) { onPress(true); onPress(false); true } }
                    onClick != null -> m.clickable(role = Role.Button, onClick = onClick)
                    else -> m
                }
            }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size((24 * scale).dp), contentAlignment = Alignment.Center) { Icon(icon, fg, 24.dp) }
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp, lineHeight = 14.sp), color = fg, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** A button that only acts after being held for [holdMs], with a fill showing progress. Prevents accidental stops. */
@Composable
fun HoldButton(text: String, onHeld: () -> Unit, modifier: Modifier = Modifier, holdMs: Int = 1500) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(50))
            .background(Bm.c.surface)
            .drawBehind {
                drawRect(Bm_alertFill, size = size.copy(width = size.width * progress.value))
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val job = scope.launch {
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        onHeld()
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    scope.launch { progress.animateTo(0f, tween(200)) }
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

/** The breathing rings: the sound level swells them; the dashed ring is the alert line. */
@Composable
fun SoundRings(level: Float, threshold: Float, alert: Boolean, modifier: Modifier = Modifier, history: FloatArray? = null) {
    val c = Bm.c
    val t = rememberInfiniteTransition()
    val breath by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart))
    val shown by animateFloatAsState(level, tween(140))
    val color = if (alert) c.alert else c.accent
    Canvas(modifier) {
        val cx = size.width / 2
        val cy = size.height / 2
        val base = minOf(size.width, size.height) * 0.25f
        val b = sin(breath) * 0.035f
        val spread = 1.15f
        drawCircle(c.muted.copy(alpha = 0.55f), radius = base * (1 + threshold * spread), center = Offset(cx, cy),
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()))))
        for (i in 4 downTo 0) {
            val lv = history?.let { h -> h.getOrNull(h.size - 1 - i * 6) } ?: shown * (1 - i * 0.12f)
            val r = base * (1 + b + lv * spread) + i * 4.dp.toPx()
            drawCircle(color.copy(alpha = (0.6f - i * 0.11f).coerceAtLeast(0.05f)), r, Offset(cx, cy), style = Stroke(if (i == 0) 3.dp.toPx() else 1.5.dp.toPx()))
        }
        drawCircle(color.copy(alpha = 0.12f), base * (1 + b + shown * spread), Offset(cx, cy))
    }
}

/** A slow breathing dot, for the nursery night screen. */
@Composable
fun BreathingDot(color: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition()
    val s by t.animateFloat(1f, 1.8f, infiniteRepeatable(tween(2000), RepeatMode.Reverse))
    val a by t.animateFloat(0.55f, 0.15f, infiniteRepeatable(tween(2000), RepeatMode.Reverse))
    Canvas(modifier.size(28.dp)) {
        drawCircle(color.copy(alpha = a), radius = 7.dp.toPx() * s)
    }
}

/** A thin level meter. */
@Composable
fun LevelBar(level: Float, modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    val shown by animateFloatAsState(level, tween(120))
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Bm.c.surface2)) {
        Box(Modifier.fillMaxWidth(shown.coerceIn(0f, 1f)).height(4.dp).background(color))
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = Bm.c.accent) {
    val t = rememberInfiniteTransition()
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)))
    val track = Bm.c.surface2
    Canvas(modifier.size(40.dp)) {
        val w = 4.dp.toPx()
        drawCircle(track, style = Stroke(w))
        drawArc(color, angle, 90f, false, style = Stroke(w))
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

@Composable
fun AutoDismiss(key: Any?, ms: Long, onDone: () -> Unit) {
    LaunchedEffect(key) {
        kotlinx.coroutines.delay(ms)
        onDone()
    }
}
