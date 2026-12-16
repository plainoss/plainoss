package app.plainoss.babymonitor.ui

import androidx.activity.compose.BackHandler

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.noise.SoundCategories
import app.plainoss.babymonitor.noise.YamnetLabels
import app.plainoss.babymonitor.protocol.HeardSound
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt

/**
 * Behind the "Hears: …" line: what the nursery's sound model hears right now, live while open (only then does this
 * phone ask the nursery for it). Its top sounds with their scores, named as the model names them (English).
 */
@Composable
fun HearsSheet(ui: ParentUi, onClose: () -> Unit) {
    BackHandler(true, onClose)
    BottomSheet(onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.hears_detail_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
            RoundIcon(BmIcon.CLOSE, stringResource(R.string.done), onClose)
        }
        // Room for every row whether or not they have arrived, so the sheet doesn't jump when they do.
        Column(Modifier.fillMaxWidth().heightIn(min = TOP_ROWS_MIN), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val top = ui.top
            if (top == null) {
                Box(Modifier.fillMaxWidth().height(TOP_ROWS_MIN), contentAlignment = Alignment.Center) {
                    Small(stringResource(R.string.hears_detail_waiting))
                }
            } else {
                top.forEach { sound -> key(sound.i) { SoundRow(sound) } }
            }
        }
        Small(stringResource(R.string.hears_detail_note))
    }
}

/** Three rows of a name line and a bar: what [HearsSheet] keeps free for them. */
private val TOP_ROWS_MIN = 128.dp

/** "Whistling  72%" over a slim bar; the two crying classes in the alert colour. */
@Composable
private fun SoundRow(sound: HeardSound) {
    val crying = sound.i == SoundCategories.BABY_CRY || sound.i == SoundCategories.CRYING_SOBBING
    val color = if (crying) Bm.c.alert else Bm.c.accent
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                YamnetLabels.name(sound.i) ?: "#${sound.i}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = Bm.c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                percent(sound.s),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = Bm.c.fg,
            )
        }
        ScoreBar(sound.s, color)
    }
}

@Composable
private fun ScoreBar(score: Float, color: Color) {
    val reduced = rememberReducedMotion()
    val fill by animateFloatAsState(score.coerceIn(0f, 1f), tween(if (reduced) 0 else 500), label = "score")
    val track = Bm.c.surface2
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (fill > 0f) drawRoundRect(color.copy(alpha = 0.7f), size = Size(fill * size.width, size.height), cornerRadius = r)
    }
}

/** A score as a localized percentage: "72%". */
@Composable
private fun percent(score: Float): String = stringResource(R.string.percent, (score.coerceIn(0f, 1f) * 100).roundToInt())
