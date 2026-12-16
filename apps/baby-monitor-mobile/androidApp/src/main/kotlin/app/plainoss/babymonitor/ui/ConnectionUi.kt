package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.session.formatSince
import app.plainoss.babymonitor.session.formatTimeOfDay
import app.plainoss.babymonitor.session.isSameDay
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberReducedMotion
import app.plainoss.foundation.compose.rememberWindowWidthClass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.R
import androidx.compose.ui.res.stringResource

/** The colour of a state, from the one vocabulary: green only while monitoring, amber for checking and this phone, grey for off. */
@Composable
fun connTint(conn: ParentConn): Color = when (conn) {
    ParentConn.Monitoring -> Bm.c.ok
    ParentConn.Checking, ParentConn.Gap -> Bm.c.warn
    is ParentConn.ThisPhoneOffline -> if (conn.alarmAt != null) Bm.c.alert else Bm.c.warn
    is ParentConn.Stopped -> Bm.c.muted
    is ParentConn.Dropped, is ParentConn.Lost -> Bm.c.alert
    ParentConn.Unpaired -> Bm.c.muted
}

private fun ParentConn.look(): ConnLook = when (this) {
    ParentConn.Checking, ParentConn.Monitoring, ParentConn.Gap -> ConnLook.CHECKING
    is ParentConn.Stopped, ParentConn.Unpaired -> ConnLook.ASLEEP
    is ParentConn.ThisPhoneOffline -> ConnLook.OFFLINE
    is ParentConn.Dropped -> ConnLook.DROPPED
    is ParentConn.Lost -> ConnLook.LOST
}

/**
 * The top of every parent session screen: the baby's name with the baby phone's under it, night colours, settings and
 * a clear Stop. With more than one baby phone paired, the name block opens the list to switch ([onSwitch]).
 */
@Composable
fun ParentTopBar(
    title: String,
    babyPhone: String,
    onSettings: () -> Unit,
    onStop: (() -> Unit)?,
    onMoon: () -> Unit,
    /** Another paired baby phone can be picked instead; null with only one. */
    onSwitch: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val tap = if (onSwitch != null) {
            // Not clipped: a rounded corner would cut into the names, which start right at the edge.
            Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.switch_baby_phone), onClick = onSwitch)
        } else Modifier
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp).then(tap).padding(end = 4.dp).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (onSwitch != null) Text(" ▾", style = MaterialTheme.typography.titleMedium, color = Bm.c.muted)
            }
            Text(babyPhone, style = MaterialTheme.typography.bodySmall, color = Bm.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundIcon(BmIcon.MOON, stringResource(R.string.night_colours), onMoon, tint = if (Bm.c.night) Bm.c.accent else Bm.c.muted)
        RoundIcon(BmIcon.GEAR, stringResource(R.string.settings), onSettings)
        onStop?.let { StopPill(it) }
    }
}

/**
 * The whole parent screen while no sound arrives: one distinct look per state (picture, colour, title), one line of
 * explanation and at most one action. Decided from the server's answer within about a second.
 */
@Composable
fun ParentStateScreen(
    conn: ParentConn,
    ui: ParentUi,
    now: Long,
    title: String,
    babyPhone: String,
    onSettings: () -> Unit,
    onStop: () -> Unit,
    onMoon: () -> Unit,
    onPauseAlarm: () -> Unit,
    /** Unpaired: forget this baby phone and pair again. */
    onPairAgain: () -> Unit,
    /** Another paired baby phone can be picked instead; null with only one. */
    onSwitch: (() -> Unit)?,
) {
    val tint by animateColorAsState(connTint(conn))
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 22.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // On Stopped, the centred "Stop here too" button is the single clear stop CTA.
        val topStop = if (conn is ParentConn.Stopped) null else onStop
        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) { ParentTopBar(title, babyPhone, onSettings, topStop, onMoon, onSwitch) }
        // Centred in the space below the bar; scrolls when it doesn't fit (small phones, large text).
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ConnIllustration(conn.look(), tint, Modifier.size(260.dp, 180.dp))
                // Which phone is which, so "the baby phone" in the text points at the picture.
                Row(Modifier.width(260.dp)) {
                    Text(stringResource(R.string.mode_baby), Modifier.width(110.dp), style = MaterialTheme.typography.labelMedium, color = Bm.c.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.conn_label_this), Modifier.width(110.dp), style = MaterialTheme.typography.labelMedium, color = Bm.c.muted, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(20.dp))
                StateCopy(conn, ui, now, tint)
                Spacer(Modifier.height(24.dp))
                Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (conn) {
                        is ParentConn.Stopped -> SecondaryButton(stringResource(R.string.st_stop_here), onStop)
                        ParentConn.Unpaired -> PrimaryButton(stringResource(R.string.pair_again), onPairAgain)
                        is ParentConn.Dropped, is ParentConn.Lost ->
                            if (now >= ui.snoozedUntil) PrimaryButton(stringResource(R.string.st_pause_alarm), onPauseAlarm)
                        is ParentConn.ThisPhoneOffline ->
                            if (conn.alarmAt != null && now >= ui.snoozedUntil) PrimaryButton(stringResource(R.string.st_pause_alarm), onPauseAlarm)
                        else -> Unit
                    }
                }
            }
        }
    }
}

/** "Not monitoring", the title and one line: read out whenever the state changes. */
@Composable
private fun StateCopy(conn: ParentConn, ui: ParentUi, now: Long, tint: Color) {
    val title: String
    val body: String
    when (conn) {
        ParentConn.Checking, ParentConn.Monitoring, ParentConn.Gap -> {
            title = stringResource(R.string.st_checking_title)
            body = stringResource(R.string.st_checking_body)
        }
        is ParentConn.Stopped -> {
            title = stringResource(R.string.st_stopped_title)
            val sameDay = isSameDay(conn.at, now)
            val whenText = if (sameDay) formatTimeOfDay(conn.at) else formatSince(conn.at, now)
            val bodyRes = if (sameDay) R.string.st_stopped_body else R.string.st_stopped_body_on
            body = stringResource(bodyRes, whenText) + " " + stringResource(R.string.st_chime_when_on)
        }
        is ParentConn.ThisPhoneOffline -> {
            title = stringResource(R.string.conn_offline_title)
            val alarm = conn.alarmAt
            body = listOfNotNull(
                stringResource(R.string.conn_offline_body),
                when {
                    alarm == null -> null
                    now < ui.snoozedUntil -> stringResource(R.string.alarm_again_at, formatTimeOfDay(ui.snoozedUntil))
                    now < alarm -> stringResource(R.string.st_dropped_body, ((alarm - now + 999) / 1000).toInt())
                    else -> null
                },
            ).joinToString("\n")
        }
        is ParentConn.Dropped -> {
            title = stringResource(R.string.st_dropped_title)
            val left = ((conn.alarmAt - now + 999) / 1000).coerceAtLeast(0).toInt()
            body = if (now < ui.snoozedUntil) stringResource(R.string.alarm_again_at, formatTimeOfDay(ui.snoozedUntil))
            else stringResource(R.string.st_dropped_body, left)
        }
        ParentConn.Unpaired -> {
            title = stringResource(R.string.unpaired_body)
            body = ""
        }
        is ParentConn.Lost -> {
            title = stringResource(R.string.lost_title)
            body = listOfNotNull(
                stringResource(R.string.st_lost_body, formatSince(conn.since, now)),
                ui.snoozedUntil.takeIf { it > now }?.let { stringResource(R.string.alarm_again_at, formatTimeOfDay(it)) },
            ).joinToString(" ")
        }
    }
    Column(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (conn != ParentConn.Checking) {
            Text(stringResource(R.string.st_not_monitoring), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = tint)
        }
        Text(
            title, Modifier.fillMaxWidth().semantics { heading() },
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Bm.c.fg, textAlign = TextAlign.Center,
        )
        if (body.isNotEmpty()) {
            Text(
                body,
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                color = Bm.c.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * The line under the monitor's big state word: a beating green dot and "Live" only while sound or status actually
 * arrives (then [detail], like "for 1 min"); after a short gap a still amber dot and "Checking connection…".
 */
@Composable
fun LiveLine(conn: ParentConn, detail: String, modifier: Modifier = Modifier, textColor: Color = Bm.c.muted) {
    val live = conn == ParentConn.Monitoring
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        // Only the signal itself is announced when it changes, not the minutes ticking by.
        Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            if (live) HeartbeatDot(Bm.c.ok) else Box(Modifier.padding(2.dp).size(10.dp).clip(CircleShape).background(Bm.c.warn))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (live) R.string.conn_live else R.string.strip_checking),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = if (live) Bm.c.fg else Bm.c.warn,
            )
        }
        if (detail.isNotEmpty()) Text(" · $detail", style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = textColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A dot with a ring that keeps beating while sound arrives; with reduced motion, a steady dot. */
@Composable
private fun HeartbeatDot(color: Color) {
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        if (!reducedMotion()) {
            val t = rememberInfiniteTransition()
            val s by t.animateFloat(1f, 2.2f, infiniteRepeatable(tween(1600), RepeatMode.Restart))
            val a by t.animateFloat(0.6f, 0f, infiniteRepeatable(tween(1600), RepeatMode.Restart))
            Box(Modifier.size(10.dp).scale(s).clip(CircleShape).background(color.copy(alpha = a)))
        }
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
}

/** A clearly labelled red Stop button for the top bar. */
@Composable
fun StopPill(onClick: () -> Unit) {
    val c = Bm.c
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(c.alert.copy(alpha = 0.2f))
            .border(1.dp, c.alert.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(BmIcon.STOP, c.alert, 18.dp)
        Text(stringResource(R.string.stop_short), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = c.fg)
    }
}

/** A modal sheet from the bottom with swipe-down dismiss, tap-outside dismiss, and focus containment. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheet(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val widthClass = rememberWindowWidthClass()
    val maxW = when (widthClass) {
        WindowWidthClass.Compact -> 560.dp
        WindowWidthClass.Medium -> 640.dp
        WindowWidthClass.Expanded -> 720.dp
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = maxW,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = Bm.c.surface,
        contentColor = Bm.c.fg,
        scrimColor = Color(0x99000000),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Bm.c.muted.copy(alpha = 0.4f)) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}
