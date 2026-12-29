package app.plainoss.tuner.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.tuner.R
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.ui.theme.LocalTunerColors

/**
 * The strings as a guitar headstock (3+3 for six strings, a row of pegs otherwise). The active
 * string is outlined, locked strings turn green with a check. Tap picks a string; long-press
 * plays its reference tone.
 */
@Composable
fun Headstock(
    tuning: Tuning,
    naming: NoteNaming,
    active: Int?,
    done: List<Boolean>,
    leftHanded: Boolean,
    onSelect: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tuning.strings == 6) ThreePlusThree(tuning, naming, active, done, leftHanded, onSelect, onPlay, modifier)
    else PegRow(tuning, naming, active, done, leftHanded, onSelect, onPlay, modifier)
}

@Composable
private fun ThreePlusThree(
    tuning: Tuning,
    naming: NoteNaming,
    active: Int?,
    done: List<Boolean>,
    leftHanded: Boolean,
    onSelect: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    modifier: Modifier,
) {
    val c = LocalTunerColors.current
    // Peg slots top to bottom, as on a real 3+3 headstock: the outer strings (both E) have the
    // tuners nearest the nut, D and G the ones at the tip. Bass side is left for right-handers.
    val bassSide = listOf(2, 1, 0)
    val trebleSide = listOf(3, 4, 5)
    BoxWithConstraints(modifier.fillMaxWidth().widthIn(max = 360.dp).height(184.dp)) {
        val w = maxWidth
        val pegX = w * 0.2f
        val ys = listOf(28.dp, 80.dp, 132.dp)
        fun sideX(left: Boolean) = if (left) pegX else w - pegX
        val bassLeft = !leftHanded
        // Static headstock silhouette and nut cached separately from active/done string lines.
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val nutY = size.height - 8.dp.toPx()
                val half = size.width * 0.13f
                val mid = size.width / 2
                val body = Path().apply {
                    moveTo(mid - half * 0.85f, nutY)
                    lineTo(mid - half * 1.05f, 44.dp.toPx())
                    quadraticTo(mid - half * 1.1f, 4.dp.toPx(), mid, 2.dp.toPx())
                    quadraticTo(mid + half * 1.1f, 4.dp.toPx(), mid + half * 1.05f, 44.dp.toPx())
                    lineTo(mid + half * 0.85f, nutY)
                    close()
                }
                val bodyFill = if (c.isDark) c.surface else c.surface2
                val bodyStroke = Stroke(1.5.dp.toPx())
                val nutL = mid - half * 0.7f
                val nutR = mid + half * 0.7f
                val nutPad = 4.dp.toPx()
                val nutStroke = 5.dp.toPx()
                onDrawBehind {
                    drawPath(body, bodyFill)
                    drawPath(body, c.track, style = bodyStroke)
                    drawLine(Color(0xFFC9C2B0), Offset(nutL - nutPad, nutY), Offset(nutR + nutPad, nutY), nutStroke, cap = StrokeCap.Round)
                }
            },
        )
        Canvas(Modifier.fillMaxSize()) {
            val nutY = size.height - 8.dp.toPx()
            val half = size.width * 0.13f
            val mid = size.width / 2
            val nutL = mid - half * 0.7f
            val nutR = mid + half * 0.7f
            fun drawString(index: Int, slot: Int, left: Boolean) {
                val postX = if (left) mid - half * 0.75f else mid + half * 0.75f
                val y = ys[slot].toPx()
                val order = if (leftHanded) 5 - index else index
                val nx = nutL + (nutR - nutL) * order / 5f
                val color = when {
                    done.getOrElse(index) { false } -> c.tuned
                    index == active -> c.onSurface
                    else -> c.track
                }
                drawLine(color, Offset(postX, y), Offset(nx, nutY), if (index == active) 1.8.dp.toPx() else 1.2.dp.toPx())
                drawCircle(c.track, 4.dp.toPx(), Offset(postX, y))
                drawLine(c.track, Offset(postX, y), Offset(sideX(left).toPx() + if (left) 18.dp.toPx() else -18.dp.toPx(), y), 3.dp.toPx())
            }
            bassSide.forEachIndexed { slot, i -> drawString(i, slot, bassLeft) }
            trebleSide.forEachIndexed { slot, i -> drawString(i, slot, !bassLeft) }
        }
        bassSide.forEachIndexed { slot, i ->
            Peg(tuning, naming, i, active, done, onSelect, onPlay, Modifier.offset(sideX(bassLeft) - 24.dp, ys[slot] - 24.dp), checkLeft = bassLeft)
        }
        trebleSide.forEachIndexed { slot, i ->
            Peg(tuning, naming, i, active, done, onSelect, onPlay, Modifier.offset(sideX(!bassLeft) - 24.dp, ys[slot] - 24.dp), checkLeft = !bassLeft)
        }
    }
}

@Composable
private fun Peg(
    tuning: Tuning,
    naming: NoteNaming,
    index: Int,
    active: Int?,
    done: List<Boolean>,
    onSelect: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    modifier: Modifier,
    checkLeft: Boolean,
) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val isDone = done.getOrElse(index) { false }
    val isActive = index == active
    val targetFill = if (isDone) c.tuned.copy(alpha = 0.22f).compositeOverSurface(c.surface2) else c.surface2
    val fill = if (reducedMotion) targetFill else animateColorAsState(targetFill, label = "peg").value
    val midi = tuning.notes[index]
    val number = tuning.stringNumber(index)
    val description = if (isDone) stringResource(R.string.a11y_string_done, number, naming.name(midi))
    else stringResource(R.string.a11y_string, number, naming.name(midi))
    Box(modifier.size(48.dp)) {
        Box(
            Modifier.fillMaxSize()
                .clip(CircleShape)
                .background(fill)
                .then(
                    when {
                        isActive -> Modifier.border(2.5.dp, c.onSurface, CircleShape)
                        !c.isDark -> Modifier.border(1.dp, c.track.copy(alpha = 0.6f), CircleShape)
                        else -> Modifier
                    },
                )
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.play_tone),
                    onLongClick = { onPlay(index) },
                    onClick = { onSelect(index) },
                )
                .semantics {
                    contentDescription = description
                    selected = isActive
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(naming.letter(NoteName.of(midi).pitchClass), color = if (isDone) c.tuned else c.onSurface, fontWeight = FontWeight.Black, fontSize = 16.sp, lineHeight = 17.sp)
                Text("$number", color = c.muted, fontSize = 9.sp, lineHeight = 10.sp)
            }
        }
        if (isDone) {
            Spacer(
                Modifier.size(14.dp).offset(x = if (checkLeft) (-22).dp else 56.dp, y = 17.dp).drawWithCache {
                    val p = Path().apply {
                        moveTo(0f, size.height * 0.55f)
                        lineTo(size.width * 0.38f, size.height * 0.9f)
                        lineTo(size.width, size.height * 0.15f)
                    }
                    val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
                    onDrawBehind {
                        drawPath(p, c.tuned, style = stroke)
                    }
                },
            )
        }
    }
}

private fun Color.compositeOverSurface(surface: Color): Color = Color(
    red = red * alpha + surface.red * (1 - alpha),
    green = green * alpha + surface.green * (1 - alpha),
    blue = blue * alpha + surface.blue * (1 - alpha),
)

/** Pegs in a row for 4, 5, 7 or more strings; mirrored for left-handed players. */
@Composable
private fun PegRow(
    tuning: Tuning,
    naming: NoteNaming,
    active: Int?,
    done: List<Boolean>,
    leftHanded: Boolean,
    onSelect: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    modifier: Modifier,
) {
    val c = LocalTunerColors.current
    val pegWidth = if (tuning.strings <= 5) 54.dp else 48.dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            val order = if (leftHanded) tuning.notes.indices.reversed() else tuning.notes.indices
            order.forEach { i ->
                val midi = tuning.notes[i]
                val isDone = done.getOrElse(i) { false }
                val isActive = i == active
                val number = tuning.stringNumber(i)
                val description = if (isDone) stringResource(R.string.a11y_string_done, number, naming.name(midi))
                else stringResource(R.string.a11y_string, number, naming.name(midi))
                Box(
                    Modifier.width(pegWidth)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDone) c.tuned.copy(alpha = 0.2f).compositeOverSurface(c.surface) else c.surface)
                        .then(
                            when {
                                isActive -> Modifier.border(2.dp, c.onSurface, RoundedCornerShape(14.dp))
                                !c.isDark -> Modifier.border(1.dp, c.track.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                                else -> Modifier
                            },
                        )
                        .combinedClickable(
                            role = Role.Button,
                            onLongClickLabel = stringResource(R.string.play_tone),
                            onLongClick = { onPlay(i) },
                            onClick = { onSelect(i) },
                        )
                        .semantics {
                            contentDescription = description
                            selected = isActive
                        },
                ) {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(naming.letter(NoteName.of(midi).pitchClass), color = if (isDone) c.tuned else c.onSurface, fontWeight = FontWeight.Black, fontSize = 16.sp)
                        Text("$number", color = c.muted, fontSize = 10.sp)
                    }
                    if (isDone) {
                        Spacer(
                            Modifier.align(Alignment.TopEnd).size(18.dp).drawWithCache {
                                val pad = 5.dp.toPx()
                                val w = size.width - 2 * pad
                                val h = size.height - 2 * pad
                                val p = Path().apply {
                                    moveTo(pad, pad + h * 0.55f)
                                    lineTo(pad + w * 0.38f, pad + h * 0.9f)
                                    lineTo(pad + w, pad + h * 0.15f)
                                }
                                val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                                onDrawBehind {
                                    drawPath(p, c.tuned, style = stroke)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
