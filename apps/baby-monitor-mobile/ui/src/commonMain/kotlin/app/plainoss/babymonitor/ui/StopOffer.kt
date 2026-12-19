package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.NurseryStop
import app.plainoss.babymonitor.session.ParentStopped
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * Right after Stop on the parent phone, in place of the baby phone's state line under its name: "● Stopped here ·
 * Old Pixel is still listening", with "Stop it too" over a thin bar counting the offer down. Then how
 * "Stop it too" went (stopping, stopped, unreachable). Nothing floats, so the Start button stays where it is.
 */
@Composable
fun StopOffer(stopped: ParentStopped, name: String, clock: () -> Long, onStopToo: () -> Unit, modifier: Modifier = Modifier) {
    val c = Bm.c
    Column(
        modifier.widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Read out when it appears and when it changes ("Both phones stopped"). The dot or icon sits in the text, so
        // it stays on the first line when the text wraps.
        val glyph: @Composable () -> Unit = when (stopped.nursery) {
            // Green: the baby phone really is still listening.
            NurseryStop.LISTENING -> ({ Box(Modifier.size(10.dp).clip(CircleShape).background(c.ok)) })
            NurseryStop.STOPPING -> ({ Spinner(Modifier.size(16.dp)) })
            NurseryStop.STOPPED -> ({ Icon(BmIcon.CHECK, c.ok, 18.dp) })
            NurseryStop.UNREACHABLE -> ({ Icon(BmIcon.WIFI_OFF, c.warn, 18.dp) })
        }
        val message = when (stopped.nursery) {
            NurseryStop.LISTENING -> stringResource(Res.string.stopped_here, name)
            NurseryStop.STOPPING -> stringResource(Res.string.stopping_nursery)
            NurseryStop.STOPPED -> stringResource(Res.string.stopped_both)
            NurseryStop.UNREACHABLE -> stringResource(Res.string.stop_nursery_unreachable, name)
        }
        Text(
            buildAnnotatedString {
                appendInlineContent("glyph", " ")
                append(message)
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
            color = c.fg,
            textAlign = TextAlign.Center,
            inlineContent = mapOf(
                "glyph" to InlineTextContent(Placeholder(1.5.em, 1.25.em, PlaceholderVerticalAlign.TextCenter)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { glyph() }
                },
            ),
        )
        if (stopped.nursery == NurseryStop.LISTENING) {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(c.surface2)
                    .clickable(role = Role.Button, onClick = onStopToo)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(BmIcon.STOP, c.alert, 16.dp)
                Text(stringResource(Res.string.stop_it_too), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = c.alert)
            }
            Countdown(stopped.offerUntil, clock, reducedMotion(), Modifier.padding(top = 2.dp).widthIn(max = 240.dp).fillMaxWidth())
        }
    }
}

/** The time left to stop the baby phone too: smooth, or in one-second steps with reduced motion. */
@Composable
private fun Countdown(until: Long, clock: () -> Long, reduced: Boolean, modifier: Modifier) {
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(until, reduced) {
        val step = if (reduced) 1_000L else 33L
        while (now < until) {
            // About 30 updates a second look smooth on a 3 dp bar.
            delay(step)
            // At least the time waited: a wall clock set back (or a test clock that stands still) can't keep
            // the bar, and this loop, running past the offer.
            now = maxOf(clock(), now + step)
        }
    }
    val left = ((until - now).toFloat() / AppController.STOP_OFFER_MS).coerceIn(0f, 1f)
    Box(modifier.height(3.dp).clip(RoundedCornerShape(50)).background(Bm.c.muted.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxWidth(left).fillMaxHeight().clip(RoundedCornerShape(50)).background(Bm.c.accent))
    }
}
