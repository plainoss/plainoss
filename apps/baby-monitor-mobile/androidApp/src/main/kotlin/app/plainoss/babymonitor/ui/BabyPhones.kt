package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.session.formatSince

import androidx.activity.compose.BackHandler

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.AppState
import app.plainoss.babymonitor.session.BabyPhoneStatus
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentPairing
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.preselectBabyPhone
import app.plainoss.babymonitor.R
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import kotlin.math.abs

/**
 * A paired baby phone as the parent sees it now: the one this phone monitors, where that session stands ([conn]), or
 * how another one stands ([status]).
 */
private class BabyPhoneRow(val pairing: ParentPairing, val status: BabyPhoneStatus, val conn: ParentConn?) {
    val listening: Boolean get() =
        if (conn != null) conn.monitoring || conn == ParentConn.Checking else status == BabyPhoneStatus.Listening
}

/**
 * In a stable order, so nothing jumps while the states come in: the one used last first, then as they were paired.
 * The state changes only how a row looks (the ones not listening are dashed and dimmed). [conn]: where this phone's
 * session stands with the one it monitors.
 */
private fun rows(app: AppState, last: String?, conn: ParentConn?): List<BabyPhoneRow> = app.pairings.parents
    .sortedBy { if (it.roomId == last) 0 else 1 }
    .map { p ->
        val monitored = app.parent?.roomId == p.roomId
        BabyPhoneRow(p, app.babyPhones[p.roomId] ?: BabyPhoneStatus.Checking, if (monitored) conn ?: ParentConn.Checking else null)
    }

/**
 * The parent phone's start screen: one baby phone (preselected, a chip to pick another when there are several), how
 * it stands, and one big Start, offered only while that baby phone listens; until then the same circle says what it
 * waits for, and the state is asked again every few seconds. Nothing starts without the tap on Start (not even when
 * the baby phone starts listening); the back arrow leads to the mode screen.
 */
@Composable
fun ParentHomeScreen(
    controller: AppController,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onAdd: () -> Unit,
) {
    val app by controller.state.collectAsState()
    WatchBabyPhones(controller)
    val now by minuteClock(controller)
    val online by controller.platform.device.online.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    val paired = app.pairings.parents
    // The one picked (in the sheet, or the one this phone was sent here for), else the likeliest.
    val selectedId = app.homePick?.takeIf { id -> paired.any { it.roomId == id } }
        ?: preselectBabyPhone(paired.map { it.roomId }, app.babyPhones, controller.store.lastBabyPhone)
    val selected = paired.firstOrNull { it.roomId == selectedId }
    val status = selected?.let { app.babyPhones[it.roomId] } ?: BabyPhoneStatus.Checking
    val listening = online && status == BabyPhoneStatus.Listening
    val several = paired.size > 1
    DisposableEffect(controller, selectedId) {
        controller.awaitBabyPhone(selectedId)
        onDispose { controller.awaitBabyPhone(null) }
    }

    val widthClass = rememberWindowWidthClass()
    val maxW = when (widthClass) {
        WindowWidthClass.Compact -> 560.dp
        WindowWidthClass.Medium -> 640.dp
        WindowWidthClass.Expanded -> 720.dp
    }
    Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .align(Alignment.TopCenter)
                .widthIn(max = maxW)
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            ModeHeader(
                BmIcon.EAR, stringResource(R.string.mode_parent), onBack, onSettings,
                extra = { RoundIcon(BmIcon.PLUS, stringResource(R.string.picker_add), onAdd, background = Bm.c.bg) },
            )
            // The baby phone in the middle, Start at the bottom; scrolls when it doesn't fit (small phones, large text).
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // The picture gives way (down to 96 dp) before Start would be pushed down; for the few seconds of the
                // offer after Stop, all the way if need be (a small phone with large text). Everything else is measured
                // as it lays out.
                val offer = app.parentStopped?.takeIf { it.roomId == selected?.roomId }
                val density = LocalDensity.current
                var aroundBaby by remember { mutableStateOf(0.dp) }
                var belowBaby by remember { mutableStateOf(0.dp) }
                val fullBaby = (maxHeight * 0.3f).coerceIn(96.dp, 200.dp)
                val babySize = (maxHeight - aroundBaby - belowBaby).coerceIn(if (offer != null) 0.dp else 96.dp, fullBaby)
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 12.dp).onSizeChanged {
                            // Sizes round to whole pixels, so each pass can be a fraction off the last; ignoring
                            // changes under a pixel stops the picture and the layout from chasing each other forever.
                            val around = with(density) { it.height.toDp() } - babySize
                            if (abs((around - aroundBaby).value) * density.density >= 1f) aroundBaby = around
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // A still picture: nothing is heard yet, so nothing may look like a live monitor.
                        if (babySize >= 32.dp) BabyIllustration(SessionState.QUIET, 0f, Modifier.size(babySize), animate = false)
                        else Spacer(Modifier.size(babySize))
                        if (selected != null) {
                            PhoneChip(babyPhoneLabel(selected, paired), onClick = if (several) ({ choosing = true }) else null)
                            // Right after Stop, the offer to stop this baby phone too takes the state line's place for
                            // a few seconds, then the line comes back; the height eases, so Start stays put.
                            val reduced = reducedMotion()
                            AnimatedContent(
                                offer,
                                transitionSpec = {
                                    if (reduced) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                    else (fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90))).using(SizeTransform(clip = false))
                                },
                                contentAlignment = Alignment.TopCenter,
                                contentKey = { it?.nursery },
                            ) { stopped ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (stopped != null) {
                                        StopOffer(
                                            stopped, babyPhoneLabel(selected, paired), controller.platform.device::nowMs,
                                            onStopToo = controller::stopNurseryToo,
                                        )
                                    } else {
                                        StatusLine(status, online, now)
                                        val name = babyPhoneLabel(selected, paired)
                                        val hint = when {
                                            !online -> stringResource(R.string.bp_offline_hint, name)
                                            status is BabyPhoneStatus.NotListening -> stringResource(R.string.bp_start_listening_hint, name)
                                            status is BabyPhoneStatus.Unreachable -> stringResource(R.string.bp_unreachable_hint, name)
                                            status == BabyPhoneStatus.Unknown -> stringResource(R.string.bp_unknown_hint)
                                            else -> null
                                        }
                                        if (hint != null) Body(hint, Modifier.widthIn(max = 420.dp), color = Bm.c.muted, align = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(top = 24.dp).onSizeChanged {
                            val below = with(density) { it.height.toDp() }
                            if (abs((below - belowBaby).value) * density.density >= 1f) belowBaby = below
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (selected != null) {
                            val name = babyPhoneLabel(selected, paired)
                            StartButton(
                                name, { controller.startParent(selected.roomId) },
                                waiting = when {
                                    listening -> null
                                    !online -> stringResource(R.string.home_waiting_connection)
                                    status == BabyPhoneStatus.Checking -> stringResource(R.string.bp_checking)
                                    status == BabyPhoneStatus.Unknown -> stringResource(R.string.home_trying_again)
                                    else -> stringResource(R.string.home_waiting_for, name)
                                },
                            )
                            // With two listening only one is heard: say which one won't alert.
                            val others = paired.filter { it !== selected && app.babyPhones[it.roomId] == BabyPhoneStatus.Listening }
                            if (listening && others.isNotEmpty()) {
                                val names = others.map { babyPhoneLabel(it, paired) }.joinToString(", ")
                                Small(stringResource(R.string.picker_one_at_a_time, names), align = TextAlign.Center)
                            }
                        }
                        ReliabilityCard(controller)
                        Small(stringResource(R.string.not_medical), Modifier.fillMaxWidth(), align = TextAlign.Center)
                    }
                }
            }
        }
        if (choosing) {
            BabyPhoneSheet(
                controller, selected = selectedId,
                onPick = { controller.pickBabyPhone(it); choosing = false },
                onAdd = { choosing = false; onAdd() },
                onClose = { choosing = false },
            )
            BackHandler(true) { choosing = false }
        }
    }
}

/** The chosen baby phone's name; with several paired, a ▾ to pick another. */
@Composable
private fun PhoneChip(name: String, onClick: (() -> Unit)?) {
    val c = Bm.c
    val tap = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.switch_baby_phone), onClick = onClick)
    } else Modifier
    Row(
        Modifier
            .widthIn(max = 360.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(c.surface)
            .border(1.dp, c.surface2, RoundedCornerShape(50))
            .then(tap)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = c.fg, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (onClick != null) Text(" ▾", style = MaterialTheme.typography.titleMedium, color = c.muted)
    }
}

/** "● Listening", "○ Not listening · since 22:14", "● Can't reach · since 22:14", …: read out when it changes. */
@Composable
private fun StatusLine(status: BabyPhoneStatus, online: Boolean, now: Long) {
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(statusDot(status, online))
        Text(
            statusText(status, online, now), style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            color = if (online && status == BabyPhoneStatus.Listening) Bm.c.fg else Bm.c.muted, textAlign = TextAlign.Center,
        )
    }
}

/** A filled dot in [color], or (null) an empty ring: not listening, nothing wrong. */
@Composable
private fun StatusDot(color: Color?) {
    if (color != null) Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    else Box(Modifier.size(10.dp).border(1.5.dp, Bm.c.muted, CircleShape))
}

@Composable
private fun statusDot(status: BabyPhoneStatus, online: Boolean): Color? = when {
    !online -> Bm.c.warn
    status == BabyPhoneStatus.Listening -> Bm.c.ok
    status is BabyPhoneStatus.NotListening -> null
    else -> Bm.c.warn
}

/** The monitored one's dot: the session screen's colour, green only while monitoring; a ring when it isn't running. */
@Composable
private fun connDot(conn: ParentConn): Color? = when (conn) {
    is ParentConn.Stopped, ParentConn.Unpaired -> null
    else -> connTint(conn)
}

/**
 * The one big round Start, naming the phone it listens to. While that phone isn't listening (or this one is offline)
 * the same circle, quiet and dashed, says what it waits for ([waiting]) and can't be tapped. It is always sized for
 * Start's own words, so nothing moves when Start appears.
 */
@Composable
private fun StartButton(name: String, onClick: () -> Unit, waiting: String?, modifier: Modifier = Modifier) {
    val c = Bm.c
    val shape = CircleShape
    val listening = waiting == null
    val look = if (listening) {
        Modifier.background(c.accent).clickable(role = Role.Button, onClick = onClick)
    } else {
        // One element for screen readers, read as what it waits for: not a button, nothing happens on a tap.
        Modifier.semantics(mergeDescendants = true) {}.background(c.surface).drawBehind {
            val stroke = 2.dp.toPx()
            drawCircle(
                c.muted.copy(alpha = 0.6f), radius = (size.minDimension - stroke) / 2,
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
            )
        }
    }
    Layout(
        content = {
            // Start's words: shown while it listens, else only holding their room (and hidden from screen readers).
            Column(
                if (listening) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(R.string.home_start), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.accentInk, textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.home_listen_to, name), Modifier.alpha(0.8f), style = MaterialTheme.typography.labelLarge,
                    color = c.accentInk, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            if (waiting != null) {
                Text(
                    // Balanced lines: "Waiting for / Old Pixel", not "Waiting for Old / Pixel".
                    waiting, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading), color = c.muted,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        },
        modifier = modifier.clip(shape).then(look),
    ) { measurables, constraints ->
        // Always a circle: 172–220 dp across, wrapping Start's words inside, and bigger with very large text.
        val padX = 24.dp.roundToPx()
        val padY = 20.dp.roundToPx()
        val words = measurables.first()
        val w = (words.maxIntrinsicWidth(Constraints.Infinity) + 2 * padX).coerceIn(172.dp.roundToPx(), 220.dp.roundToPx())
        val side = maxOf(w, words.minIntrinsicHeight(w - 2 * padX) + 2 * padY).coerceAtMost(constraints.maxWidth)
        val inside = Constraints(maxWidth = (side - 2 * padX).coerceAtLeast(0), maxHeight = (side - 2 * padY).coerceAtLeast(0))
        val placeables = measurables.map { it.measure(inside) }
        layout(side, side) { placeables.forEach { it.place((side - it.width) / 2, (side - it.height) / 2) } }
    }
}

/**
 * "Which baby phone?" as a sheet: every paired baby phone with its state, in the start screen's words ("Listening",
 * "Not listening · since 22:14", "Can't reach · since 22:14", "Checking…"). A tap picks one ([onPick]); [current], the
 * one being monitored, just closes the sheet (nothing to switch to). [onAdd]: "Add a baby phone", when it fits here.
 */
@Composable
fun BabyPhoneSheet(
    controller: AppController,
    selected: String?,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    current: String? = null,
    onAdd: (() -> Unit)? = null,
) {
    val app by controller.state.collectAsState()
    WatchBabyPhones(controller)
    val now by minuteClock(controller)
    val online by controller.platform.device.online.collectAsState()
    // The order is fixed when the sheet opens: states coming in don't reorder it under the finger.
    val last = remember { controller.store.lastBabyPhone }
    val conn = app.parent?.ui?.collectAsState()?.value?.conn
    val all = rows(app, last, conn)
    BottomSheet(onDismiss = onClose) {
        Text(stringResource(R.string.picker_title), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            all.forEach { row ->
                val id = row.pairing.roomId
                BabyPhoneItem(row, babyPhoneLabel(row.pairing, app.pairings.parents), online, now, selected = id == selected) { if (id == current) onClose() else onPick(id) }
            }
        }
        onAdd?.let { TextLink("+ " + stringResource(R.string.picker_add), it) }
    }
}

/** This phone's clock, a little fresher than "since 22:14" needs. */
@Composable
private fun minuteClock(controller: AppController) = remember { mutableLongStateOf(controller.platform.device.nowMs()) }.also { now ->
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now.longValue = controller.platform.device.nowMs()
        }
    }
}

/** Keeps the baby phones' states fresh while they show. */
@Composable
private fun WatchBabyPhones(controller: AppController) {
    DisposableEffect(controller) {
        controller.watchBabyPhones(true)
        onDispose { controller.watchBabyPhones(false) }
    }
}

/** One baby phone: its name, the baby's name and its state; the ones not listening dashed and dimmed. */
@Composable
private fun BabyPhoneItem(row: BabyPhoneRow, label: String, online: Boolean, now: Long, selected: Boolean, onClick: () -> Unit) {
    val c = Bm.c
    val status = if (row.conn != null) monitoredText(row.conn, now) else statusText(row.status, online, now)
    val baby = row.pairing.babyName.takeIf { it.isNotBlank() }
    val shape = MaterialTheme.shapes.large
    val border = when {
        selected -> Modifier.border(2.dp, c.accent, shape)
        row.listening -> Modifier.border(1.dp, c.surface2, shape)
        else -> Modifier.drawBehind {
            val r = 20.dp.toPx()
            drawRoundRect(
                c.muted.copy(alpha = 0.5f), cornerRadius = CornerRadius(r),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(if (row.listening) c.surface2 else c.surface)
            .then(border)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (row.listening) 1f else 0.75f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (row.listening) c.fg else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(listOfNotNull(baby, status).joinToString(" · "), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = c.muted, maxLines = 2)
        }
        StatusDot(if (row.conn != null) connDot(row.conn) else statusDot(row.status, online))
    }
}

/** The one vocabulary for a baby phone's state, on the start screen and in the list. */
@Composable
private fun statusText(status: BabyPhoneStatus, online: Boolean, now: Long): String = when {
    !online -> stringResource(R.string.conn_offline_title)
    status == BabyPhoneStatus.Checking -> stringResource(R.string.bp_checking)
    status == BabyPhoneStatus.Listening -> stringResource(R.string.nursery_listening)
    status is BabyPhoneStatus.NotListening -> notListeningText(status.since, now)
    status is BabyPhoneStatus.Unreachable -> stringResource(R.string.bp_unreachable_since, formatSince(status.since, now))
    else -> stringResource(R.string.bp_unknown)
}

/** "Not listening · since 22:14", or without a time when it isn't known. */
@Composable
private fun notListeningText(since: Long?, now: Long): String =
    since?.let { stringResource(R.string.bp_not_listening_since, formatSince(it, now)) } ?: stringResource(R.string.bp_not_listening)

/** The one this phone monitors, in the same words as the others: "Monitoring" only while it really is. */
@Composable
private fun monitoredText(conn: ParentConn, now: Long): String = when (conn) {
    ParentConn.Monitoring -> stringResource(R.string.state_monitoring)
    ParentConn.Gap -> stringResource(R.string.strip_checking)
    ParentConn.Checking -> stringResource(R.string.bp_checking)
    is ParentConn.Stopped -> notListeningText(conn.at, now)
    is ParentConn.ThisPhoneOffline -> stringResource(R.string.conn_offline_title)
    is ParentConn.Dropped -> stringResource(R.string.st_dropped_title)
    is ParentConn.Lost -> stringResource(R.string.lost_title)
    ParentConn.Unpaired -> stringResource(R.string.st_not_monitoring)
}
