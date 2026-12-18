package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.session.formatClock
import app.plainoss.babymonitor.session.formatTimeOfDay
import app.plainoss.babymonitor.session.friendlyName
import app.plainoss.babymonitor.session.nextNightSwitch
import app.plainoss.babymonitor.session.numberRepeats
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberReducedMotion
import app.plainoss.foundation.compose.rememberWindowWidthClass

import androidx.activity.compose.BackHandler

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.ask
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CallState
import app.plainoss.babymonitor.session.ListenMode
import app.plainoss.babymonitor.session.NightLight
import app.plainoss.babymonitor.session.ParentEngine
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentPairing
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

/**
 * How a baby phone is called on screen, the same everywhere (start screen, the list, the monitor's header, settings):
 * its own name ("Pixel 6") when it has a useful one, else "Baby phone"; when [paired] has that name more than once,
 * the later ones carry their place among them, in pairing order ("Baby phone (2)").
 */
@Composable
fun babyPhoneLabel(pairing: ParentPairing, paired: List<ParentPairing>): String {
    val fallback = stringResource(R.string.mode_baby)
    val all = paired.takeIf { list -> list.any { it.roomId == pairing.roomId } } ?: listOf(pairing)
    val labels = numberRepeats(all.map { friendlyName(it.babyPhoneName) ?: fallback })
    return labels[all.indexOfFirst { it.roomId == pairing.roomId }]
}

/**
 * How each paired parent phone is called on the baby phone (its settings and "Listened to by"), keyed by device id:
 * a user-chosen label first, else its own name when it has a useful one, else "Parent phone"; repeats numbered in
 * pairing order ("Parent phone (2)").
 */
@Composable
fun parentPhoneLabels(paired: List<DeviceInfo>, customNames: Map<String, String> = emptyMap()): Map<String, String> {
    val fallback = stringResource(R.string.mode_parent)
    return paired.map { it.id }.zip(
        numberRepeats(paired.map { customNames[it.id]?.takeIf { n -> n.isNotBlank() } ?: friendlyName(it.name) ?: fallback }),
    ).toMap()
}

/** The parent phone during a session. */
@Composable
fun ParentSessionScreen(controller: AppController, engine: ParentEngine, views: PlatformViews) {
    val ui by engine.ui.collectAsState()
    val device = controller.platform.device
    var now by remember { mutableStateOf(device.nowMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = device.nowMs()
        }
    }
    var full by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var talkHint by remember { mutableStateOf(false) }
    var lightSheet by remember { mutableStateOf(false) }
    var tonightSheet by remember { mutableStateOf(false) }
    var hearsSheet by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var showZoomHint by remember { mutableStateOf(false) }
    var zoomHintDone by remember { mutableStateOf(false) }
    LaunchedEffect(ui.videoActive) {
        if (ui.videoActive && !zoomHintDone) {
            zoomHintDone = true
            showZoomHint = true
            try {
                delay(3_500)
            } finally {
                showZoomHint = false
            }
        }
    }
    val scope = rememberCoroutineScope()
    val perms = controller.platform.permissions
    val app by controller.state.collectAsState()
    val pairing = engine.pairing
    val baby = pairing.babyName.ifBlank { null } ?: stringResource(R.string.baby_default)
    val babyPhone = babyPhoneLabel(pairing, app.pairings.parents)
    val onSwitch: (() -> Unit)? = if (app.pairings.parents.size > 1) ({ switching = true }) else null

    // The parent screen stays on while open so a glance works; it is dark at night.
    DisposableEffect(device) {
        device.keepScreenOn(true)
        onDispose { device.keepScreenOn(false) }
    }

    if (showSettings) {
        SettingsScreen(controller, onBack = { showSettings = false })
        BackHandler(true) { showSettings = false }
        return
    }

    // While this screen shows, the baby phone reports every couple of seconds: "Monitoring" turns amber on a gap.
    DisposableEffect(engine) {
        engine.setScreenShown(true)
        onDispose { engine.setScreenShown(false) }
    }

    // What the nursery hears: asked for only while this screen shows it (the engine also stops in the background).
    val showHears = app.settings.showHears
    DisposableEffect(engine, showHears) {
        engine.setHearsShown(showHears)
        onDispose { engine.setHearsShown(false) }
    }
    // Its details (the nursery's top sounds) only while their sheet is open.
    val showDetail = hearsSheet && showHears
    DisposableEffect(engine, showDetail) {
        engine.setHearsDetailShown(showDetail)
        onDispose { engine.setHearsDetailShown(false) }
    }

    LaunchedEffect(talkHint) {
        if (talkHint) {
            delay(5_000)
            talkHint = false
        }
    }

    fun talk(on: Boolean) {
        if (on && !perms.has(Permission.MICROPHONE)) {
            scope.launch {
                if (perms.ask(Permission.MICROPHONE)) talkHint = false
                else talkHint = true
            }
            return
        }
        if (on) talkHint = false
        engine.setTalking(on)
    }

    // The baby's name, or the app's: the baby phone's name sits right under it.
    val title = pairing.babyName.ifBlank { null } ?: stringResource(R.string.app_name)
    // The moon button: flip night colours for the rest of this evening or night; automatic again at the next switch.
    val isNight = Bm.c.night
    val toggleNight = { controller.updateSettings { it.copy(nightOverride = !isNight, nightOverrideUntil = nextNightSwitch(device.nowMs())) } }
    val conn = ui.conn
    // Without sound from the baby phone the parent sees only its state and what to do (an alert still shows on top);
    // the monitor fades in once sound arrives. A short gap stays on the monitor, with an amber "Checking connection…".
    val minimal = !conn.monitoring

    val reduced = rememberReducedMotion()
    val widthClass = rememberWindowWidthClass()
    val maxW = when (widthClass) {
        WindowWidthClass.Compact -> 560.dp
        WindowWidthClass.Medium -> 640.dp
        WindowWidthClass.Expanded -> 720.dp
    }

    Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
        AnimatedContent(
            minimal,
            transitionSpec = {
                if (reduced) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(700)) + scaleIn(tween(700), initialScale = 0.96f)) togetherWith fadeOut(tween(350))
            },
            label = "connection",
        ) { isMinimal ->
        if (isMinimal) {
            ParentStateScreen(
                conn, ui, now, title, babyPhone,
                onSettings = { showSettings = true },
                onStop = {
                    if (conn is ParentConn.Stopped) controller.stopSession()
                    else confirmStop = true
                },
                onMoon = toggleNight,
                onPauseAlarm = { engine.snooze(5) }, onPairAgain = { controller.forgetBabyPhone(engine.roomId) }, onSwitch = onSwitch,
            )
            return@AnimatedContent
        }
        BoxWithConstraints(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .align(Alignment.TopCenter)
                .widthIn(max = maxW)
                .fillMaxSize(),
        ) {
            val heroHeight = (maxHeight - 385.dp).coerceAtLeast(if (ui.watching) 240.dp else 210.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ParentTopBar(title, babyPhone, onSettings = { showSettings = true }, onStop = { confirmStop = true }, onMoon = toggleNight, onSwitch = onSwitch)
                Banners(ui)
                Box(Modifier.fillMaxWidth().height(heroHeight), contentAlignment = Alignment.Center) {
                    if (ui.watching) {
                        VideoBox(views, ui, now, fullScreen = false, onFull = { full = true }, engine = engine, onHears = { hearsSheet = true }, showZoomHint = showZoomHint)
                    } else {
                        Hero(ui, now, showHears = showHears, onHears = { hearsSheet = true })
                    }
                    // Short-lived hints float over the bottom of this area, so nothing below moves when they come and go.
                    val hint: Pair<String, Color>? = when {
                        // Talk needs the audio call; in "alerts only" it starts when Talk is pressed, so say when the nursery hears it.
                        ui.talking -> stringResource(if (ui.call == CallState.LIVE) R.string.talk_live else R.string.talk_connecting) to
                            (if (ui.call == CallState.LIVE) Bm.c.ok else Bm.c.warn)
                        talkHint -> stringResource(R.string.mic_needed_to_talk) to Bm.c.warn
                        else -> null
                    }
                    if (hint != null) {
                        val hintMod = if (talkHint && !ui.talking) {
                            Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(50)).clickable(role = Role.Button) {
                                talkHint = false
                                perms.openAppSettings()
                            }
                        } else Modifier.align(Alignment.BottomCenter)
                        Chip(hint.first, hintMod, dot = hint.second, color = hint.second)
                    }
                }
                Segmented(
                    listOf(stringResource(R.string.mode_alerts, stringResource(alertModeName(ui.alertMode))), stringResource(R.string.mode_live)),
                    if (ui.mode == ListenMode.LIVE) 1 else 0,
                    { engine.setMode(if (it == 1) ListenMode.LIVE else ListenMode.ALERTS_ONLY) },
                )
                // Always shown (switching modes mustn't move the screen): how loud the nursery plays here, and a mute.
                // The slider shows how loud it really plays: the howl guard's cut moves it down, and back up as it ends.
                VolumeRow(ui.loweredVolume ?: ui.listenVolume, muted = ui.soundMuted(now), engine::setListenVolume, engine::setSoundMuted)
                if (ui.loweredVolume != null && !ui.soundMuted(now)) SoundLoweredLine(engine::restoreSound)
                else if (ui.alertSound && !ui.soundMuted(now)) AlertSoundLine(engine::stopAlertSound)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTile(BmIcon.CAMERA, stringResource(R.string.act_watch), ui.watching, Modifier.weight(1f), onClick = { engine.setWatching(!ui.watching) })
                    ActionTile(BmIcon.MIC, stringResource(R.string.act_talk), ui.talking, Modifier.weight(1f), hint = stringResource(R.string.light_hold), onPress = { on -> talk(on) })
                    val lightHint = if (!ui.light.on) null else when {
                        ui.light.torch && ui.torchOffAt > now -> formatClock(ui.torchOffAt - now)
                        ui.light.torch -> stringResource(R.string.light_torch)
                        ui.light.level >= 0.5f -> stringResource(R.string.light_bright)
                        else -> stringResource(R.string.light_soft)
                    }
                    ActionTile(BmIcon.BULB, stringResource(R.string.act_glow), ui.light.on, Modifier.weight(1f), hint = lightHint, onClick = { lightSheet = true })
                }
                TonightButton(ui, onOpen = { tonightSheet = true })
            }
        }
        }

        // Overlays, most urgent last so it sits on top.
        if (full && ui.watching) BackHandler(true) { full = false }
        AnimatedVisibility(
            full && ui.watching,
            enter = if (reduced) EnterTransition.None else fadeIn(),
            exit = if (reduced) ExitTransition.None else fadeOut(),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                VideoBox(views, ui, now, fullScreen = true, onFull = { full = false }, engine = engine, onHears = { hearsSheet = true }, showZoomHint = showZoomHint)
            }
        }
        val alert = ui.alert
        AnimatedVisibility(
            alert != null && !alert.acknowledged,
            enter = if (reduced) EnterTransition.None else fadeIn() + slideInVertically { it / 8 },
            exit = if (reduced) ExitTransition.None else fadeOut() + slideOutVertically { it / 8 },
        ) {
            if (alert != null) AlertOverlay(baby, ui, now, views, engine, ::talk, onStop = { confirmStop = true })
        }
        if (tonightSheet) TonightSheet(ui, onClose = { tonightSheet = false })
        if (showDetail) HearsSheet(ui, onClose = { hearsSheet = false })
        if (switching) {
            // Another baby phone instead, without Stop in between.
            BabyPhoneSheet(
                controller, selected = engine.roomId, current = engine.roomId,
                onPick = { roomId -> switching = false; controller.switchBabyPhone(roomId) },
                onClose = { switching = false },
            )
            BackHandler(true) { switching = false }
        }
        if (lightSheet) LightSheet(ui.light, ui.hasTorch, engine::setLight, onClose = { lightSheet = false }, status = { ParentLightStatus(ui, now) })
        if (confirmStop) {
            StopConfirmDialog(
                isParent = true,
                onConfirm = { confirmStop = false; controller.stopSession() },
                onDismiss = { confirmStop = false },
            )
        }
    }
}

@Composable
fun RoundIcon(icon: BmIcon, label: String, onClick: () -> Unit, tint: Color = Bm.c.muted, background: Color = Bm.c.surface) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(background).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, tint, 20.dp) }
}

@Composable
private fun Banners(ui: ParentUi) {
    when (ui.nurseryProblem) {
        NurseryProblem.MICROPHONE -> Banner(stringResource(R.string.problem_mic) + " · " + stringResource(R.string.problem_mic_body), Bm.c.alert)
        NurseryProblem.DETECTION -> Banner(stringResource(R.string.problem_detection) + " · " + stringResource(R.string.problem_detection_body), Bm.c.alert)
        null -> Unit
    }
    if (ui.lowBattery) Banner(stringResource(R.string.nursery_battery_low, ui.battery), Bm.c.warn)
    if (ui.securityProblem) Banner(stringResource(R.string.security_problem), Bm.c.alert)
}

@Composable
private fun Banner(text: String, color: Color) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Bm.c.fg)
    }
}

@Composable
private fun stateText(state: SessionState, mode: AlertMode): String = stringResource(
    when (state) {
        SessionState.QUIET -> R.string.state_quiet
        SessionState.STIRRING -> R.string.state_stirring
        SessionState.ALERT -> when (mode) {
            AlertMode.CRYING -> R.string.state_crying
            AlertMode.BABY_SOUNDS -> R.string.state_baby
            AlertMode.ANY_SOUND -> R.string.state_sound
        }
    },
)

/** What the latest alert was for, or what alerts now. */
private val ParentUi.alertingFor: AlertMode get() = alert?.mode ?: alertMode

@Composable
private fun Hero(ui: ParentUi, now: Long, showHears: Boolean, onHears: () -> Unit) {
    val alert = ui.alert != null
    val state = if (alert) SessionState.ALERT else ui.state
    // During a gap ("Checking connection…") nothing may look calm by mistake.
    val live = ui.conn == ParentConn.Monitoring || alert
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    // On the very shortest screens the battery chip steps aside (a low battery still shows as a banner): the texts
    // below need about 120 dp, the "Hears" line 28 more.
    val batteryFits = maxHeight >= 120.dp + if (showHears) HEARS_LINE + 4.dp else 0.dp
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The baby takes the height the texts leave (up to 230 dp) and steps aside when that's under 80 dp. It only
        // shows while the nursery is really heard; otherwise a dashed outline, never a calm baby.
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            val babySize = minOf(230.dp, maxHeight, maxWidth)
            if (babySize >= 80.dp) {
                if (live) BabyIllustration(state, ui.level, Modifier.size(babySize)) else BabyOutline(Modifier.size(babySize))
            }
        }
        val reduced = rememberReducedMotion()
        val color by animateColorAsState(
            when {
                !live -> Bm.c.muted
                state == SessionState.ALERT -> Bm.c.alert
                state == SessionState.STIRRING -> Bm.c.accent
                else -> Bm.c.fg
            },
            tween(if (reduced) 0 else 250),
        )
        Text(
            if (live) stateText(state, ui.alertingFor) else stringResource(R.string.hero_not_hearing),
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp), color = color,
        )
        val sub = when {
            !live -> ui.lastHeardAt.takeIf { it > 0 }?.let { stringResource(R.string.last_heard_at, formatTimeOfDay(it)) } ?: ""
            state == SessionState.QUIET -> stringResource(R.string.for_duration, formatDurationLocalized(now - ui.stateSince))
            ui.hearing && ui.soundMuted(now) -> stringResource(R.string.hero_sound_off)
            ui.hearing -> stringResource(R.string.hearing_now)
            else -> stringResource(R.string.sound_off_until_needed)
        }
        // Never green without data arriving: the dot follows the connection, not the alert.
        LiveLine(ui.conn, sub)
        if (showHears) HearsLine(if (live) ui.hears else null, onHears)
        if (ui.battery >= 0 && live && batteryFits) {
            Chip(
                stringResource(R.string.nursery_battery_short, ui.battery),
                dot = if (ui.lowBattery) Bm.c.alert else null,
                color = if (ui.lowBattery) Bm.c.alert else Bm.c.muted,
                icon = if (ui.charging) BmIcon.BOLT else null,
                iconTint = if (ui.lowBattery) Bm.c.alert else Bm.c.accent,
            )
        }
    }
    }
}

@Composable
private fun VideoBox(
    views: PlatformViews, ui: ParentUi, now: Long, fullScreen: Boolean, onFull: (() -> Unit)?, engine: ParentEngine,
    /** A tap on the "Hears" line opens its details; null: not here. */
    onHears: (() -> Unit)? = null,
    showZoomHint: Boolean = false,
) {
    val reduced = rememberReducedMotion()
    var zoom by remember { mutableFloatStateOf(1f) }
    var resetZoomToken by remember { mutableIntStateOf(0) }
    var targetZoom by remember { mutableStateOf<Float?>(null) }
    val shape = if (fullScreen) RoundedCornerShape(0.dp) else MaterialTheme.shapes.large
    val scrimBg = Color(0xB8000000)
    val strongScrimBg = Color(0xCC000000)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Color.Black),
    ) {
        if (ui.videoActive && ui.videoHandle != null) {
            views.VideoView(
                ui.videoHandle,
                Modifier.fillMaxSize(),
                onZoomChange = { zoom = it },
                resetZoomToken = resetZoomToken,
                targetZoom = targetZoom,
            )
            // Horizon keeps even the video red-shifted at night.
            if (Bm.c.night) Box(Modifier.fillMaxSize().background(Color(0x66FF3A00)))
        } else {
            val waitMs = if (ui.videoRequestedAt > 0) now - ui.videoRequestedAt else 0L
            val noCamera = waitMs > 8_000 && ui.call == CallState.LIVE
            val timedOut = waitMs > 12_000 && ui.call != CallState.LIVE
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (noCamera || timedOut) {
                    Icon(BmIcon.CAMERA, Color(0xFFB9BCD0), 32.dp)
                    Small(stringResource(if (noCamera) R.string.video_no_camera else R.string.video_timeout), color = Color.White, align = TextAlign.Center)
                    TextLink(stringResource(R.string.pair_retry), {
                        engine.setWatching(false)
                        engine.setWatching(true, pinned = ui.videoPinned)
                    })
                } else {
                    Spinner()
                    Small(stringResource(R.string.video_starting), color = Color.White)
                }
            }
        }
        val insets = if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier
        Column(insets.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(R.string.video_live), dot = Color(0xFFFF4D4D), color = Color.White, background = scrimBg)
                Spacer(Modifier.weight(1f))
                // Watching keeps the listening mode; the speaker shows whether the nursery is heard and toggles it here.
                val audible = ui.hearing && !ui.soundMuted(now)
                RoundIcon(
                    if (audible) BmIcon.SPEAKER else BmIcon.SPEAKER_OFF,
                    stringResource(if (audible) R.string.sound_mute else R.string.sound_unmute),
                    { engine.setVideoSound(!audible) },
                    if (audible) Color.White else Color(0xCCFFFFFF), scrimBg,
                )
                if (ui.canFlip) RoundIcon(BmIcon.FLIP, stringResource(R.string.video_flip), engine::flipCamera, Color.White, scrimBg)
                if (onFull != null) {
                    RoundIcon(if (fullScreen) BmIcon.SHRINK else BmIcon.EXPAND, stringResource(if (fullScreen) R.string.video_exit_full else R.string.video_full), onFull, Color.White, scrimBg)
                }
                RoundIcon(BmIcon.CLOSE, stringResource(R.string.video_close), { engine.setWatching(false) }, Color.White, scrimBg)
            }
            if (!ui.videoPinned && ui.videoEndsAt > 0) {
                val left = ((ui.videoEndsAt - now + 59_999) / 60_000).toInt().coerceAtLeast(1)
                Box(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) { engine.setWatching(true, pinned = true) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Chip(stringResource(R.string.video_auto_off, left) + " · " + stringResource(R.string.video_pin), color = Color.White, background = scrimBg)
                }
            }
        }
        // Dark bottom scrim so the state and "Hears" labels remain readable over bright cot/wall video.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(96.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, strongScrimBg))),
        )
        // One-time subtle hint that pinch & double-tap zoom are available (drawn above the bottom scrim).
        AnimatedVisibility(
            ui.videoActive && showZoomHint,
            (if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier).align(Alignment.BottomCenter).padding(bottom = 56.dp),
            enter = if (reduced) EnterTransition.None else fadeIn(),
            exit = if (reduced) ExitTransition.None else fadeOut(),
        ) {
            Chip(stringResource(R.string.video_zoom_hint), color = Color.White, background = strongScrimBg)
        }
        val state = if (ui.alert != null) SessionState.ALERT else ui.state
        Column((if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier).align(Alignment.BottomStart).padding(14.dp)) {
            Text(stateText(state, ui.alertingFor), style = MaterialTheme.typography.titleMedium, color = Color.White)
            ui.hears?.let {
                val tap = if (onHears != null) {
                    Modifier.clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.hears_detail_open), onClick = onHears)
                } else Modifier
                Text(
                    stringResource(R.string.hears_now, heardText(it)) + if (onHears != null) "  ›" else "",
                    tap, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE6E8F2),
                )
            }
        }
        if (ui.videoActive && ui.videoHandle != null) {
            val zoomed = zoom > 1.05f
            Box(
                (if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button) {
                        targetZoom = if (zoomed) 1f else 2f
                        resetZoomToken++
                    },
                contentAlignment = Alignment.Center,
            ) {
                Chip(
                    stringResource(if (zoomed) R.string.video_zoom_reset else R.string.video_zoom_1x),
                    color = Color.White,
                    background = strongScrimBg,
                )
            }
        }
        // Light at thumb height on the right edge, away from the cot in the middle: most useful while watching.
        VideoLightRail(
            ui, engine,
            (if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                .align(if (fullScreen) Alignment.CenterEnd else Alignment.BottomEnd).padding(10.dp),
        )
    }
}

/** Under the volume slider while the howl guard holds it down: why, and a way back to the parent's volume. */
/** The nursery plays only because of an alert, though "Alerts" is chosen: one line saying so, and "Turn off". */
@Composable
private fun AlertSoundLine(onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.sound_alert_playing), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Bm.c.muted)
        TextLink(stringResource(R.string.sound_alert_stop), onStop)
    }
}

@Composable
private fun SoundLoweredLine(onRestore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.sound_lowered_howl), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Bm.c.warn)
        TextLink(stringResource(R.string.sound_restore), onRestore)
    }
}

@Composable
private fun VolumeRow(value: Float, muted: Boolean, onChange: (Float) -> Unit, onMute: (Boolean) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // The speaker button mutes; muted, the row says so in words with a clear way back.
        RoundIcon(
            if (muted) BmIcon.SPEAKER_OFF else BmIcon.SPEAKER,
            stringResource(if (muted) R.string.sound_unmute else R.string.sound_mute),
            { onMute(!muted) },
            tint = if (muted) Bm.c.warn else Bm.c.fg,
        )
        if (muted) {
            Text(stringResource(R.string.sound_muted), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Bm.c.warn)
            TextLink(stringResource(R.string.sound_unmute), { onMute(false) })
            return@Row
        }
        Text(stringResource(R.string.listen_volume), style = MaterialTheme.typography.bodyMedium, color = Bm.c.muted)
        Slider(
            value = local,
            onValueChange = { local = it; onChange(it) },
            valueRange = app.plainoss.babymonitor.platform.MIN_LISTEN_VOLUME..app.plainoss.babymonitor.platform.MAX_PLAYBACK_GAIN,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Bm.c.accent, activeTrackColor = Bm.c.accent, inactiveTrackColor = Bm.c.surface2),
        )
    }
}

/** Height of the "Hears: …" line, kept whether or not there is something to show, so nothing moves. */
private val HEARS_LINE = 24.dp

/** "Hears: talking ›": what the nursery hears now, a calm line that cross-fades when it changes; a tap opens its details. */
@Composable
private fun HearsLine(heard: Heard?, onClick: () -> Unit) {
    val reduced = rememberReducedMotion()
    val tap = if (heard == null) Modifier else Modifier
        .clip(RoundedCornerShape(50))
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.hears_detail_open), onClick = onClick)
        .padding(horizontal = 10.dp)
    Box(Modifier.height(HEARS_LINE).then(tap), contentAlignment = Alignment.Center) {
        AnimatedContent(
            heard,
            transitionSpec = {
                if (reduced) EnterTransition.None togetherWith ExitTransition.None
                else fadeIn(tween(400)) togetherWith fadeOut(tween(400))
            },
            label = "hears",
        ) { h ->
            if (h == null) return@AnimatedContent
            val color = when (h) {
                Heard.CRYING -> Bm.c.alert
                Heard.BABY -> Bm.c.accent
                else -> Bm.c.muted
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(BmIcon.WAVE, color, 16.dp)
                Text(stringResource(R.string.hears_now, heardText(h)), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("›", style = MaterialTheme.typography.bodyMedium, color = Bm.c.muted)
            }
        }
    }
}

@Composable
fun heardText(heard: Heard): String = stringResource(
    when (heard) {
        Heard.QUIET -> R.string.hears_quiet
        Heard.CRYING -> R.string.hears_crying
        Heard.BABY -> R.string.hears_baby
        Heard.TALKING -> R.string.hears_talking
        Heard.MUSIC -> R.string.hears_music
        Heard.BREATHING -> R.string.hears_breathing
        Heard.COUGHING -> R.string.hears_coughing
        Heard.NOISE -> R.string.hears_noise
    },
)

/** Tonight's log stays out of the way: one row with the latest event, the full list in a sheet. */
@Composable
private fun TonightButton(ui: ParentUi, onOpen: () -> Unit) {
    val last = tonightEvents(ui).firstOrNull()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(Bm.c.surface)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.tonight), style = MaterialTheme.typography.titleSmall, color = Bm.c.fg)
        Text(
            last?.let { formatTimeOfDay(it.at) + "  " + eventText(it) } ?: stringResource(R.string.started_monitoring),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = Bm.c.muted,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text("›", style = MaterialTheme.typography.titleLarge, color = Bm.c.muted)
    }
}

@Composable
private fun TonightSheet(ui: ParentUi, onClose: () -> Unit) {
    BackHandler(true, onClose)
    BottomSheet(onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tonight), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
            RoundIcon(BmIcon.CLOSE, stringResource(R.string.done), onClose)
        }
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            val items = tonightEvents(ui)
            if (items.isEmpty()) EventRow(formatTimeOfDay(ui.startedAt), stringResource(R.string.started_monitoring))
            items.forEach { e -> EventRow(formatTimeOfDay(e.at), eventText(e)) }
        }
    }
}

/** Newest first. */
private fun tonightEvents(ui: ParentUi): List<NightEvent> = ui.events.filter { it !is NightEvent.Stopped }.reversed()

@Composable
private fun eventText(e: NightEvent): String = when (e) {
    // This phone's own start (the baby phone may have been listening long before).
    is NightEvent.Started -> stringResource(R.string.started_monitoring)
    is NightEvent.Stopped -> stringResource(R.string.stop)
    is NightEvent.Alert -> stringResource(
        when (e.mode) {
            AlertMode.CRYING -> if (e.missed) R.string.ev_cry_missed else R.string.ev_cry
            AlertMode.BABY_SOUNDS -> if (e.missed) R.string.ev_baby_missed else R.string.ev_baby
            AlertMode.ANY_SOUND -> if (e.missed) R.string.ev_sound_missed else R.string.ev_sound
        },
    ) + " · " + formatDurationLocalized(e.endedAt - e.at)
    is NightEvent.LinkLost -> stringResource(R.string.ev_lost) + " · " + formatDurationLocalized(e.endedAt - e.at)
    is NightEvent.Action -> stringResource(
        when (e.name) {
            "video" -> R.string.ev_video
            else -> R.string.ev_going
        },
    )
}

@Composable
private fun EventRow(time: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(time, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = Bm.c.muted)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Bm.c.fg)
    }
}

@Composable
private fun AlertOverlay(baby: String, ui: ParentUi, now: Long, views: PlatformViews, engine: ParentEngine, talk: (Boolean) -> Unit, onStop: () -> Unit) {
    val alert = ui.alert ?: return
    val c = Bm.c
    val widthClass = rememberWindowWidthClass()
    val maxW = when (widthClass) {
        WindowWidthClass.Compact -> 560.dp
        WindowWidthClass.Medium -> 640.dp
        WindowWidthClass.Expanded -> 720.dp
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(c.alert.copy(alpha = 0.38f).compositeOver(c.bg), c.bg, c.bg)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        BoxWithConstraints(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).align(Alignment.TopCenter).widthIn(max = maxW).fillMaxSize(),
        ) {
            val compactHeight = maxHeight < 560.dp
            val videoHeight = (maxHeight * 0.44f).coerceAtLeast(210.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (ui.watching) {
                        Box(Modifier.fillMaxWidth().height(videoHeight)) {
                            VideoBox(views, ui, now, fullScreen = false, onFull = null, engine = engine)
                        }
                    } else {
                        Spacer(Modifier.height(if (compactHeight) 2.dp else 8.dp))
                        BabyIllustration(SessionState.ALERT, ui.level, Modifier.size(if (compactHeight) 150.dp else 220.dp))
                    }
                    val title = if (alert.test) stringResource(R.string.alert_test) else when (alert.mode) {
                        AlertMode.CRYING -> stringResource(R.string.alert_crying, baby)
                        AlertMode.BABY_SOUNDS -> stringResource(R.string.alert_baby, baby)
                        AlertMode.ANY_SOUND -> stringResource(R.string.alert_sound)
                    }
                    Text(title, style = MaterialTheme.typography.headlineLarge, color = c.fg, textAlign = TextAlign.Center)
                    Text(
                        stringResource(R.string.alert_for, formatClock(now - alert.startedAt)),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = c.muted,
                        textAlign = TextAlign.Center,
                    )
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionTile(BmIcon.CAMERA, stringResource(R.string.act_watch), ui.watching, Modifier.weight(1f), onClick = { engine.setWatching(!ui.watching) })
                        ActionTile(BmIcon.MIC, stringResource(R.string.act_talk), ui.talking, Modifier.weight(1f), hint = stringResource(R.string.light_hold), onPress = talk)
                        ActionTile(
                            BmIcon.BULB, stringResource(R.string.act_glow), ui.light.on, Modifier.weight(1f),
                            hint = stringResource(if (ui.light.on) R.string.light_off else R.string.light_soft),
                            onClick = { engine.setLight(if (ui.light.on) NightLight.OFF else NightLight(NightLight.SOFT)) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(stringResource(R.string.alert_snooze), { engine.snooze(5) }, Modifier.weight(1f), sub = stringResource(R.string.alert_snooze_sub))
                        PrimaryButton(stringResource(R.string.alert_going), { engine.acknowledgeAlert() }, Modifier.weight(1f), sub = stringResource(R.string.alert_going_sub))
                    }
                    StopMonitoringLink(onStop)
                }
            }
        }
    }
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

/** A quiet way out of an alert screen: stops this phone (the baby phone can be stopped too right after). */
@Composable
private fun StopMonitoringLink(onStop: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onStop).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(BmIcon.STOP, Bm.c.muted, 16.dp)
        Text(stringResource(R.string.stop_monitoring), style = MaterialTheme.typography.labelLarge, color = Bm.c.muted)
    }
}
