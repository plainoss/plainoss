package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CodeState
import app.plainoss.babymonitor.session.NurseryEngine
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.PairingError
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource

/**
 * The nursery phone during a session: almost black, so it doesn't light up the room. A tap wakes the controls
 * for ten seconds; stopping opens a confirmation dialog so a curious toddler can't accidentally end the session.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NurserySessionScreen(
    controller: AppController,
    engine: NurseryEngine,
    views: PlatformViews,
    showCameraCheckBanner: Boolean = false,
    onDismissCameraCheckBanner: () -> Unit = {},
) {
    val ui by engine.ui.collectAsState()
    val device = controller.platform.device
    var wokeAt by remember { mutableLongStateOf(device.nowMs()) }
    LaunchedEffect(showCameraCheckBanner) {
        if (showCameraCheckBanner) wokeAt = device.nowMs()
    }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            tick++
        }
    }
    val awake = remember(tick, wokeAt) { device.nowMs() - wokeAt < WAKE_MS }
    var lightSheet by remember { mutableStateOf(false) }
    var cameraCheck by remember { mutableStateOf(false) }
    var pairSheet by remember { mutableStateOf(false) }
    var testSent by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(testSent) {
        if (testSent) {
            delay(6_000)
            testSent = false
        }
    }
    val requests by controller.parentRequests.requests.collectAsState()
    // Someone asks to listen: the screen wakes (and closes the QR sheet) so the approval card gets full focus.
    LaunchedEffect(requests.isNotEmpty()) {
        if (requests.isNotEmpty()) {
            pairSheet = false
            wokeAt = device.nowMs()
        }
    }

    // The glow sets the screen to its own brightness and keeps it on; otherwise the screen dims when asleep and
    // stays on only while the camera runs (iOS can't film from the background) or while pairing another phone.
    val glow = ui.light.level
    LaunchedEffect(awake, glow, cameraCheck, pairSheet) {
        if (cameraCheck) return@LaunchedEffect
        device.setScreenBrightness(if (glow > 0f) glow else if (awake || pairSheet) null else 0f)
    }
    LaunchedEffect(ui.cameraOn, glow, cameraCheck, pairSheet) { device.keepScreenOn(ui.cameraOn || glow > 0f || cameraCheck || pairSheet) }
    DisposableEffect(Unit) {
        onDispose {
            device.setScreenBrightness(null)
            device.keepScreenOn(false)
        }
    }

    val bg by animateColorAsState(if (awake) Color(0xFF0B0B12) else Color.Black, tween(600))
    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { wokeAt = device.nowMs() },
    ) {
        if (glow > 0f) GlowLight(glow)
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            // On the glow, text turns dark brown so it stays readable on the warm light.
            val onGlow = glow > 0f
            val ink = if (onGlow) GLOW_INK else Moonlight.fg
            BreathingDot(if (onGlow) GLOW_INK else Moonlight.accent)
            Spacer(Modifier.height(14.dp))
            val dim = if (awake || onGlow) 1f else 0.45f
            // Says "Listening" only while it is true: not while the microphone fails, the pairing is gone or the
            // parents can't be reached (the status below says what to do).
            val headline = when {
                ui.unpaired -> R.string.nursery_headline_unpaired
                ui.problem == NurseryProblem.MICROPHONE -> R.string.nursery_headline_no_mic
                !ui.connected -> R.string.nursery_headline_offline
                else -> R.string.nursery_listening
            }
            val healthy = headline == R.string.nursery_listening
            Text(
                stringResource(headline),
                Modifier.alpha(if (healthy) dim else 1f),
                style = MaterialTheme.typography.headlineSmall,
                color = if (healthy || onGlow) ink else Moonlight.warn,
            )
            Spacer(Modifier.height(12.dp))
            LevelBar(ui.level, Modifier.width(120.dp).alpha(dim), if (onGlow) GLOW_INK else Moonlight.accent)
            Spacer(Modifier.height(16.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val nightChip = Color(0xFF1B1B26)
                val nurseryRoom = controller.state.collectAsState().value.pairings.nursery
                NurseryStatus(ui, nurseryRoom?.parents.orEmpty(), nurseryRoom?.parentNames.orEmpty(), dimmed = !awake && !onGlow, onGlow = onGlow)
                val chipBg = if (onGlow) Color(0x26000000) else nightChip
                if (ui.cameraOn) Chip(stringResource(R.string.nursery_camera_on), dot = Color(0xFFFF5A5A), color = ink, background = chipBg)
                if (ui.parentTalking) Chip(stringResource(R.string.nursery_parent_talking), dot = Moonlight.accent, color = ink, background = chipBg)
            }
            ui.problem?.let { problem ->
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(if (problem == NurseryProblem.MICROPHONE) R.string.nursery_no_mic else R.string.nursery_no_detection),
                    color = Moonlight.alert,
                    textAlign = TextAlign.Center,
                )
            }
            if (ui.unpaired) {
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.nursery_unpaired), color = Moonlight.alert, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.weight(1f))
            if (!awake) {
                Small(
                    stringResource(R.string.nursery_tap_hint),
                    Modifier.alpha(if (onGlow) 0.5f else 0.38f),
                    color = if (onGlow) GLOW_INK else Moonlight.muted,
                    align = TextAlign.Center,
                )
            }
            AnimatedVisibility(awake, enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (ui.batteryPercent >= 0) {
                        val text = if (ui.charging) stringResource(R.string.nursery_battery_charging, ui.batteryPercent)
                        else stringResource(R.string.nursery_battery, ui.batteryPercent) + " · " + stringResource(R.string.nursery_plug_in)
                        Text(text, style = MaterialTheme.typography.bodySmall, color = if (glow > 0f) GLOW_INK else if (ui.charging) Moonlight.muted else Moonlight.warn)
                    }
                    BmTheme(Moonlight) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionTile(BmIcon.BULB, stringResource(R.string.act_glow), ui.light.on, Modifier.weight(1f), onClick = {
                                wokeAt = device.nowMs()
                                lightSheet = true
                            })
                            ActionTile(BmIcon.CAMERA, stringResource(R.string.camera_check), false, Modifier.weight(1f), onClick = {
                                cameraCheck = true
                            })
                            ActionTile(BmIcon.MOON, stringResource(R.string.dim_screen), false, Modifier.weight(1f), onClick = {
                                wokeAt = device.nowMs() - WAKE_MS - 1L
                            })
                        }
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (ui.listeners.isNotEmpty()) {
                                TextLink(
                                    stringResource(if (testSent) R.string.test_alert_sent else R.string.test_alert),
                                    { wokeAt = device.nowMs(); engine.testAlert(); testSent = true },
                                    color = Moonlight.accent,
                                )
                            }
                            TextLink(
                                stringResource(R.string.add_parent_phone),
                                { wokeAt = device.nowMs(); pairSheet = true },
                                color = Moonlight.muted,
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Moonlight.alert.copy(alpha = 0.14f))
                                .border(1.dp, Moonlight.alert.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable(role = Role.Button) {
                                    wokeAt = device.nowMs()
                                    showStopConfirm = true
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(BmIcon.STOP, Moonlight.alert, 18.dp)
                            Text(
                                stringResource(R.string.stop_listening),
                                style = MaterialTheme.typography.labelLarge,
                                color = Moonlight.alert,
                            )
                        }
                    }
                }
            }
        }
        if (showCameraCheckBanner && requests.isEmpty() && !cameraCheck) BmTheme(Moonlight) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(Bm.c.surface2)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(BmIcon.CAMERA, Bm.c.accent, 22.dp)
                Text(
                    stringResource(R.string.banner_check_camera),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = Bm.c.fg,
                )
                TextLink(stringResource(R.string.camera_check), {
                    onDismissCameraCheckBanner()
                    cameraCheck = true
                })
                RoundIcon(BmIcon.CLOSE, stringResource(R.string.interrupted_dismiss), onDismissCameraCheckBanner, tint = Bm.c.muted, background = Bm.c.surface)
            }
        }
        if (requests.isNotEmpty() && !cameraCheck) BmTheme(Moonlight) {
            Column(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp).widthIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                requests.forEach { request ->
                    ParentRequestCard(
                        request,
                        onAllow = { wokeAt = device.nowMs(); controller.approveParent(request.id) },
                        onDeny = { wokeAt = device.nowMs(); controller.denyParent(request.id) },
                    )
                }
            }
        }
        if (lightSheet) BmTheme(Moonlight) {
            LightSheet(ui.light, controller.platform.media.cameras.hasTorch, { wokeAt = device.nowMs(); engine.setLight(it) }, onClose = { lightSheet = false; wokeAt = device.nowMs() })
        }
        if (pairSheet && requests.isEmpty()) BmTheme(Moonlight) {
            InSessionPairSheet(controller, onClose = { pairSheet = false; wokeAt = device.nowMs() })
        }
        if (cameraCheck) BmTheme(Moonlight) {
            val torchWasOn = remember { ui.light.torch }
            val latestLight by rememberUpdatedState(ui.light)
            DisposableEffect(Unit) {
                onDispose {
                    if (!torchWasOn && latestLight.torch) engine.setLight(latestLight.copy(torch = false))
                }
            }
            CameraCheck(
                controller, views, ui.frontCamera, onFlip = { engine.setFrontCamera(!ui.frontCamera) },
                torch = ui.light.torch, onTorch = { engine.setLight(ui.light.copy(torch = !ui.light.torch)) },
                onClose = { cameraCheck = false; wokeAt = device.nowMs() },
            )
        }
        if (showStopConfirm) BmTheme(Moonlight) {
            AlertDialog(
                onDismissRequest = {
                    showStopConfirm = false
                    wokeAt = device.nowMs()
                },
                title = { Text(stringResource(R.string.stop_confirm_title)) },
                text = { Text(stringResource(R.string.stop_confirm_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        showStopConfirm = false
                        controller.stopSession()
                    }) {
                        Text(stringResource(R.string.stop_confirm_yes), color = Moonlight.alert)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showStopConfirm = false
                        wokeAt = device.nowMs()
                    }) {
                        Text(stringResource(R.string.stop_confirm_no))
                    }
                },
            )
        }
    }
}

/**
 * Says in words who hears this phone right now: "Listened to by" with the parent phones that monitor it (live, not
 * merely paired), or "No parent phone listening" with what to do. Muted colours at night so it doesn't light the
 * room, but always readable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NurseryStatus(
    ui: app.plainoss.babymonitor.session.NurseryUi,
    paired: List<app.plainoss.babymonitor.protocol.DeviceInfo>,
    customNames: Map<String, String>,
    dimmed: Boolean,
    onGlow: Boolean,
) {
    val parentPhone = stringResource(R.string.mode_parent)
    // Numbered among all paired parent phones, so "Parent phone (2)" is the same phone here and in Settings.
    val labels = parentPhoneLabels(paired, customNames)
    val listening = ui.connected && ui.listeners.isNotEmpty()
    val color = if (listening) Moonlight.ok else Moonlight.warn
    val ink = if (onGlow) GLOW_INK else Color(0xFFE4E0F0)
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .alpha(if (dimmed) 0.7f else 1f)
            .clip(MaterialTheme.shapes.medium)
            .background(if (onGlow) Color(0x26000000) else color.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (listening) {
            Text(stringResource(R.string.listened_by), style = MaterialTheme.typography.labelMedium, color = if (onGlow) GLOW_INK else Color(0xFFB9B5C8))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.listeners.forEach { parent ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Text(labels[parent.id] ?: friendlyName(parent.name) ?: parentPhone, style = MaterialTheme.typography.titleMedium, color = ink)
                    }
                }
            }
            return@Column
        }
        val (title, hint) = if (!ui.connected) stringResource(R.string.nursery_connecting) to stringResource(R.string.nursery_connecting_hint)
        else stringResource(R.string.nursery_no_parent) to stringResource(R.string.nursery_no_parent_hint)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Text(title, style = MaterialTheme.typography.titleMedium, color = ink)
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, color = if (onGlow) GLOW_INK else Color(0xFFB9B5C8), textAlign = TextAlign.Center)
    }
}

/**
 * A warm night light drawn by the whole screen. The screen's own brightness follows [level]; the colour stays
 * strong so even "soft" gives usable light, with a slow breathing so it feels alive rather than broken.
 */
@Composable
private fun GlowLight(level: Float) {
    val a = if (reducedMotion()) {
        1f
    } else {
        val t = rememberInfiniteTransition()
        t.animateFloat(0.9f, 1f, infiniteRepeatable(tween(6000), RepeatMode.Reverse)).value
    }
    Box(
        Modifier.fillMaxSize().alpha(a).drawBehind {
            drawRect(Color(0xFFFF9A4A).copy(alpha = 0.55f + 0.35f * level))
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFFFFD9A0), Color(0xFFFFB061).copy(alpha = 0.6f), Color.Transparent),
                    center = Offset(size.width / 2, size.height * 0.45f),
                    radius = size.maxDimension * 0.75f,
                ),
            )
        },
    )
}

/**
 * Lets a second parent phone pair while the baby phone keeps listening uninterrupted (the active session's socket
 * delivers incoming approval requests directly to [NurserySessionScreen]).
 */
@Composable
private fun InSessionPairSheet(controller: AppController, onClose: () -> Unit) {
    val flow = remember { controller.inSessionPairing() }
    DisposableEffect(flow) {
        flow.start()
        onDispose { flow.stop() }
    }
    val state by flow.state.collectAsState()
    BackHandlerCompat(true, onClose)
    BottomSheet(onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.add_parent_phone), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Bm.c.fg)
            RoundIcon(BmIcon.CLOSE, stringResource(R.string.done), onClose)
        }
        Small(stringResource(R.string.pair_show_body))
        when (val s = state) {
            NurseryPairingState.Preparing, is NurseryPairingState.Paired -> {
                Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center) { Spinner() }
                Small(stringResource(R.string.pair_preparing), Modifier.fillMaxWidth(), align = TextAlign.Center)
            }
            is NurseryPairingState.Ready -> {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(210.dp)
                            .border(4.dp, Bm.c.surface2, RoundedCornerShape(24.dp))
                            .padding(4.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            rememberQrCodePainter(s.invite.link()),
                            contentDescription = stringResource(R.string.pair_show_title),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                when (val code = s.code) {
                    CodeState.Hidden -> TextLink(stringResource(R.string.pair_show_code), { flow.showCode() }, Modifier.align(Alignment.CenterHorizontally))
                    CodeState.Loading -> Small(stringResource(R.string.pair_preparing), Modifier.fillMaxWidth(), align = TextAlign.Center)
                    is CodeState.Shown -> {
                        Small(stringResource(R.string.pair_or_code), Modifier.fillMaxWidth(), align = TextAlign.Center)
                        Text(
                            Pairing.formatCode(code.code),
                            Modifier.fillMaxWidth().semantics { contentDescription = code.code.toList().joinToString(" ") },
                            style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 6.sp, fontWeight = FontWeight.SemiBold),
                            color = Bm.c.fg,
                            textAlign = TextAlign.Center,
                        )
                        TextLink(stringResource(R.string.pair_new_code), { flow.showCode(refresh = true) }, Modifier.align(Alignment.CenterHorizontally), Bm.c.muted)
                    }
                    CodeState.Failed -> {
                        Small(stringResource(R.string.pair_code_failed), Modifier.fillMaxWidth(), align = TextAlign.Center)
                        TextLink(stringResource(R.string.pair_retry), { flow.showCode(refresh = true) }, Modifier.align(Alignment.CenterHorizontally))
                    }
                }
            }
            is NurseryPairingState.Failed -> {
                Body(
                    stringResource(if (s.error == PairingError.NETWORK) R.string.pair_failed_network else R.string.pair_failed_generic),
                    color = Bm.c.fg,
                )
                PrimaryButton(stringResource(R.string.pair_retry), { flow.start() })
            }
        }
    }
}

private const val WAKE_MS = 10_000L
private val GLOW_INK = Color(0xFF3B2210)
