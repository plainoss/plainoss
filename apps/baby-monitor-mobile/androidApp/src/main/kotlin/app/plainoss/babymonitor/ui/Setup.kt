package app.plainoss.babymonitor.ui

import app.plainoss.babymonitor.session.formatSince
import app.plainoss.babymonitor.session.formatTimeOfDay
import app.plainoss.babymonitor.session.friendlyName
import app.plainoss.babymonitor.session.isSameDay
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.ask
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CodeState
import app.plainoss.babymonitor.session.NurseryPairingFlow
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.PairingError
import app.plainoss.babymonitor.session.PairingFailure
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.RunningSession
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import app.plainoss.babymonitor.R
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

// ---------- Mode ----------

/**
 * What this phone is: the baby phone or a parent phone. Every launch starts here (nothing connects by itself), and
 * both start screens lead back here; each mode keeps its pairings. [interrupted]: the last session ended without a
 * Stop, said here so nobody believes it still runs.
 */
@Composable
fun ModeScreen(
    onBaby: () -> Unit,
    onParent: () -> Unit,
    interrupted: RunningSession? = null,
    now: Long = 0,
    onStartAgain: () -> Unit = {},
    onDismissInterrupted: () -> Unit = {},
) {
    val widthClass = rememberWindowWidthClass()
    Screen(scroll = false) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(BmIcon.MOON, Bm.c.accent, 26.dp)
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg)
                    }
                    interrupted?.let { InterruptedNote(it, now, onStartAgain, onDismissInterrupted) }
                    VSpace(6.dp)
                    Text(stringResource(R.string.role_title), style = MaterialTheme.typography.headlineLarge, color = Bm.c.fg)
                    Body(stringResource(R.string.role_subtitle))
                    VSpace(2.dp)
                    if (widthClass != WindowWidthClass.Compact) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                ChoiceCard(BmIcon.CRIB, stringResource(R.string.mode_baby), stringResource(R.string.role_nursery_hint), onBaby)
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                ChoiceCard(BmIcon.EAR, stringResource(R.string.mode_parent), stringResource(R.string.role_parent_hint), onParent)
                            }
                        }
                    } else {
                        ChoiceCard(BmIcon.CRIB, stringResource(R.string.mode_baby), stringResource(R.string.role_nursery_hint), onBaby)
                        ChoiceCard(BmIcon.EAR, stringResource(R.string.mode_parent), stringResource(R.string.role_parent_hint), onParent)
                    }
                }
                Small(
                    stringResource(R.string.role_privacy),
                    Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
                    align = TextAlign.Center,
                )
            }
        }
    }
}

/** "Monitoring stopped unexpectedly at 03:12 · Start again". */
@Composable
private fun InterruptedNote(session: RunningSession, now: Long, onStartAgain: () -> Unit, onDismiss: () -> Unit) {
    VSpace(4.dp)
    val sameDay = isSameDay(session.aliveAt, now)
    val titleRes = when {
        session.mode == PhoneMode.PARENT && sameDay -> R.string.interrupted_parent
        session.mode == PhoneMode.PARENT -> R.string.interrupted_parent_on
        sameDay -> R.string.interrupted_baby
        else -> R.string.interrupted_baby_on
    }
    val whenText = if (sameDay) formatTimeOfDay(session.aliveAt) else formatSince(session.aliveAt, now)
    Card(Modifier.semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }, color = Bm.c.surface2) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(BmIcon.BELL, Bm.c.warn, 24.dp)
            Text(
                stringResource(titleRes, whenText),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = Bm.c.fg,
            )
        }
        Body(stringResource(R.string.interrupted_body))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(stringResource(R.string.interrupted_start), onStartAgain, Modifier.weight(1f))
            TextLink(stringResource(R.string.interrupted_dismiss), onDismiss)
        }
    }
}

/** A start screen's header: back to the mode screen, which phone this is, optional extra action, and the settings. */
@Composable
fun ModeHeader(icon: BmIcon, title: String, onBack: () -> Unit, onSettings: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundIcon(BmIcon.BACK, stringResource(R.string.mode_back), onBack, background = Bm.c.bg)
        Icon(icon, Bm.c.accent, 24.dp)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg)
        extra?.invoke()
        RoundIcon(BmIcon.GEAR, stringResource(R.string.settings), onSettings, background = Bm.c.bg)
    }
}

// ---------- Permissions ----------

private data class PermStep(val permission: Permission, val icon: BmIcon, val title: Int, val body: Int, val required: Boolean)

/** Explains each permission before the system asks; the microphone is required, the rest optional. */
@Composable
fun NurserySetupScreen(controller: AppController, onDone: () -> Unit, onBack: () -> Unit = {}) {
    val perms = controller.platform.permissions
    val steps = remember {
        listOf(
            PermStep(Permission.MICROPHONE, BmIcon.MIC, R.string.perm_mic_title, R.string.perm_mic_body, true),
            PermStep(Permission.CAMERA, BmIcon.CAMERA, R.string.perm_camera_title, R.string.perm_camera_body, false),
        ).filter { !perms.has(it.permission) }
    }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(index) { if (index >= steps.size) onDone() }
    val step = steps.getOrNull(index) ?: return
    PermissionStepScreen(controller, step.permission, step.icon, stringResource(step.title), stringResource(step.body), step.required, onBack = onBack) { index++ }
}

@Composable
fun PermissionStepScreen(
    controller: AppController,
    permission: Permission,
    icon: BmIcon,
    title: String,
    body: String,
    required: Boolean,
    onBack: (() -> Unit)? = null,
    onNext: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var denied by remember(permission) { mutableStateOf(false) }
    var canRetry by remember(permission) { mutableStateOf(true) }
    val perms = controller.platform.permissions
    // Returning from OS Settings grants the permission without a callback: advance automatically.
    LaunchedEffect(denied, permission) {
        while (denied) {
            delay(1_500)
            if (perms.has(permission)) {
                onNext()
                break
            }
        }
    }
    fun retry() {
        if (perms.has(permission)) onNext()
        else scope.launch {
            if (perms.ask(permission)) onNext()
            else {
                denied = true
                canRetry = perms.canAskAgain(permission)
            }
        }
    }
    Screen {
        if (onBack != null) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(BmIcon.BACK, stringResource(R.string.back), onBack, background = Bm.c.bg)
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(88.dp).clip(RoundedCornerShape(28.dp)).background(Bm.c.surface), contentAlignment = Alignment.Center) {
            Icon(icon, Bm.c.accent, 40.dp)
        }
        Title(title)
        Body(body)
        if (denied && !canRetry) Body(stringResource(R.string.perm_denied), color = Bm.c.warn)
        Spacer(Modifier.weight(1f))
        if (denied) {
            if (canRetry) {
                PrimaryButton(stringResource(R.string.pair_retry), ::retry)
                SecondaryButton(stringResource(R.string.perm_open_settings), { perms.openAppSettings() })
            } else {
                PrimaryButton(stringResource(R.string.perm_open_settings), { perms.openAppSettings() })
                SecondaryButton(stringResource(R.string.pair_retry), ::retry)
            }
        } else {
            PrimaryButton(stringResource(R.string.perm_allow), {
                scope.launch {
                    if (perms.ask(permission) || !required) onNext()
                    else {
                        denied = true
                        canRetry = perms.canAskAgain(permission)
                    }
                }
            })
        }
        if (!required) SecondaryButton(stringResource(R.string.perm_skip), onNext)
    }
}

// ---------- Nursery pairing ----------

@Composable
fun NurseryPairScreen(
    controller: AppController,
    onPaired: (String) -> Unit,
    onBack: () -> Unit,
    flow: NurseryPairingFlow = remember { controller.nurseryPairing() },
    previewLink: String? = null,
) {
    DisposableEffect(flow) {
        flow.start()
        onDispose { flow.stop() }
    }
    val state by flow.state.collectAsState()
    LaunchedEffect(state) {
        (state as? NurseryPairingState.Paired)?.let {
            controller.refresh()
            onPaired(it.parentName)
        }
    }
    val requests by controller.parentRequests.requests.collectAsState()
    Screen {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(BmIcon.BACK, stringResource(R.string.back), onBack, background = Bm.c.bg)
        }
        if (requests.isNotEmpty()) {
            // Focus entirely on approval so the 4-digit check number never competes with the QR or 6-digit code.
            Spacer(Modifier.weight(1f))
            requests.forEach { request ->
                ParentRequestCard(request, onAllow = { controller.approveParent(request.id) }, onDeny = { controller.denyParent(request.id) })
            }
            Spacer(Modifier.weight(1f))
            return@Screen
        }
        Title(stringResource(R.string.pair_show_title))
        Body(stringResource(R.string.pair_show_body))
        when (val s = state) {
            NurseryPairingState.Preparing, is NurseryPairingState.Paired -> {
                QrFrame { Spinner(color = Color(0xFF14152E)) }
                Small(stringResource(R.string.pair_preparing), Modifier.fillMaxWidth(), align = TextAlign.Center)
            }
            is NurseryPairingState.Ready -> {
                val link = previewLink ?: s.invite.link()
                QrFrame {
                    Image(
                        rememberQrCodePainter(link),
                        contentDescription = stringResource(R.string.pair_show_title),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    BreathingDot(Bm.c.accent)
                    Small(stringResource(R.string.pair_waiting), color = Bm.c.fg)
                }
                // The QR code's secret never leaves the two phones; a code passes the server, so it is only made on request.
                when (val code = s.code) {
                    CodeState.Hidden -> TextLink(stringResource(R.string.pair_show_code), { flow.showCode() }, Modifier.align(Alignment.CenterHorizontally))
                    CodeState.Loading -> Small(stringResource(R.string.pair_preparing), Modifier.fillMaxWidth(), align = TextAlign.Center)
                    is CodeState.Shown -> {
                        Small(stringResource(R.string.pair_or_code), Modifier.fillMaxWidth(), align = TextAlign.Center)
                        Text(
                            Pairing.formatCode(code.code),
                            Modifier.fillMaxWidth().semantics { contentDescription = code.code.toList().joinToString(" ") },
                            style = MaterialTheme.typography.displayMedium.copy(letterSpacing = 6.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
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
                Card {
                    Body(
                        stringResource(if (s.error == PairingError.NETWORK) R.string.pair_failed_network else R.string.pair_failed_generic),
                        color = Bm.c.fg,
                    )
                }
                PrimaryButton(stringResource(R.string.pair_retry), { flow.start() })
            }
        }
    }
}

@Composable
private fun QrFrame(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth(0.72f)
                .aspectRatio(1f)
                .border(6.dp, Bm.c.surface, RoundedCornerShape(30.dp))
                .padding(6.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White)
                .padding(18.dp),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
fun NurseryPairedScreen(controller: AppController, views: PlatformViews, parentName: String, onStart: () -> Unit) {
    var check by remember { mutableStateOf(false) }
    if (check) return PreSessionCameraCheck(controller, views) { check = false }
    Screen(scroll = false) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            VSpace(8.dp)
            SuccessBadge()
            Title(if (friendlyName(parentName) != null) stringResource(R.string.paired_with, parentName) else stringResource(R.string.paired_title))
            Body(stringResource(R.string.paired_nursery_body))
            ReliabilityCard(controller)
            Tips()
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.camera_check), { check = true })
            PrimaryButton(stringResource(R.string.start_listening), onStart)
            Small(stringResource(R.string.not_medical), Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }
}

/**
 * Android only: asks to lift battery limits so the OS doesn't pause monitoring overnight. Hidden once allowed
 * (and on iOS, which has no such setting).
 */
@Composable
fun ReliabilityCard(controller: AppController) {
    val perms = controller.platform.permissions
    var optimized by remember { mutableStateOf(perms.batteryOptimized()) }
    LaunchedEffect(Unit) {
        // The system dialog returns without a callback: re-check while the card is visible.
        while (optimized == true) {
            delay(1_500)
            optimized = perms.batteryOptimized()
        }
    }
    if (optimized != true) return
    Card(color = Bm.c.surface2) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(BmIcon.BATTERY, Bm.c.warn, 26.dp)
            Text(stringResource(R.string.perm_battery_title), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg)
        }
        Body(stringResource(R.string.perm_battery_body))
        SecondaryButton(stringResource(R.string.perm_allow), { perms.requestBatteryExemption() })
    }
}

@Composable
private fun SuccessBadge() {
    Box(Modifier.size(76.dp).clip(CircleShape).background(Bm.c.ok), contentAlignment = Alignment.Center) {
        Icon(BmIcon.CHECK, Bm.c.bg, 38.dp)
    }
}

@Composable
private fun Tips() {
    Card {
        Text(stringResource(R.string.setup_tips_title), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg)
        listOf(R.string.tip_place, R.string.tip_power).forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(Bm.c.accent))
                Body(stringResource(it))
            }
        }
    }
}

// ---------- Parent pairing ----------

@Composable
private fun pairingErrorText(error: PairingError): String = stringResource(
    when (error) {
        PairingError.CODE_WRONG -> R.string.err_code_wrong
        PairingError.CODE_EXPIRED -> R.string.err_code_expired
        PairingError.RATE_LIMITED -> R.string.err_rate_limited
        PairingError.ROOM_FULL -> R.string.err_room_full
        PairingError.NOT_A_PAIRING_CODE -> R.string.err_not_code
        PairingError.NETWORK -> R.string.err_network
        PairingError.NOT_APPROVED -> R.string.err_not_approved
        PairingError.UNKNOWN -> R.string.pair_failed_generic
    },
)

@Composable
fun ParentScanScreen(
    controller: AppController,
    views: PlatformViews,
    onTypeCode: () -> Unit,
    onPaired: (roomId: String) -> Unit,
    onBack: () -> Unit,
) {
    val perms = controller.platform.permissions
    val scope = rememberCoroutineScope()
    var camera by remember { mutableStateOf(perms.has(Permission.CAMERA)) }
    var asked by remember { mutableStateOf(false) }
    var canRetry by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<PairingError?>(null) }
    var lastText by remember { mutableStateOf("") }
    var joinJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var joinSeq by remember { mutableStateOf(0) }
    val flow = remember { controller.parentPairing() }
    val link by controller.pairingLink.collectAsState()
    fun startJoin(text: String) {
        joinJob?.cancel()
        val seq = ++joinSeq
        busy = true
        waiting = null
        error = null
        joinJob = scope.launch {
            try {
                val paired = flow.joinWithScan(text, babyName = "", onWaiting = { if (joinSeq == seq) waiting = it })
                if (joinSeq == seq) {
                    controller.refresh()
                    onPaired(paired.roomId)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (joinSeq == seq) lastText = ""
                throw e
            } catch (e: PairingFailure) {
                if (joinSeq == seq) error = e.error
            } finally {
                if (joinSeq == seq) {
                    busy = false
                    waiting = null
                }
            }
        }
    }
    fun cancelJoin() {
        joinSeq++
        val old = joinJob
        joinJob = null
        waiting = null
        busy = false
        lastText = ""
        old?.cancel()
    }
    fun askCamera() {
        scope.launch {
            val ok = perms.ask(Permission.CAMERA)
            camera = ok
            asked = true
            if (!ok) canRetry = perms.canAskAgain(Permission.CAMERA)
        }
    }
    // Returning from OS Settings grants camera access without a callback: enable the scanner immediately.
    LaunchedEffect(camera, asked) {
        while (!camera && asked) {
            delay(1_500)
            if (perms.has(Permission.CAMERA)) camera = true
        }
    }
    LaunchedEffect(link) {
        val text = link ?: return@LaunchedEffect
        controller.consumePairingLink()
        // Not in this effect: consuming the link restarts it, and the join waits for the baby phone's approval.
        startJoin(text)
    }
    Screen {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(BmIcon.BACK, stringResource(R.string.back), onBack, background = Bm.c.bg)
        }
        if (waiting != null) {
            Spacer(Modifier.weight(1f))
            WaitingForApproval(waiting.orEmpty(), Modifier.fillMaxWidth(), onCancel = ::cancelJoin)
            Spacer(Modifier.weight(1f))
            return@Screen
        }
        Title(stringResource(R.string.scan_title))
        Body(stringResource(R.string.scan_body))
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.9f).clip(MaterialTheme.shapes.extraLarge).background(Color(0xFF0E0F1F)),
            contentAlignment = Alignment.Center,
        ) {
            if (camera && !busy) {
                views.QrScanner(
                    onResult = { text ->
                        if (busy || text == lastText) return@QrScanner
                        lastText = text
                        startJoin(text)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                ScanCorners()
            } else if (busy) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spinner()
                    Small(stringResource(R.string.joining), color = Bm.c.fg)
                }
            } else {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(BmIcon.CAMERA, Bm.c.accent, 36.dp)
                    Small(stringResource(R.string.scan_need_camera), align = TextAlign.Center, color = Bm.c.fg)
                    if (!asked) {
                        PrimaryButton(stringResource(R.string.perm_allow), ::askCamera)
                    } else if (canRetry) {
                        PrimaryButton(stringResource(R.string.pair_retry), ::askCamera)
                        TextLink(stringResource(R.string.perm_open_settings), { perms.openAppSettings() }, color = Bm.c.muted)
                    } else {
                        PrimaryButton(stringResource(R.string.perm_open_settings), { perms.openAppSettings() })
                    }
                }
            }
        }
        error?.let { Body(pairingErrorText(it), color = Bm.c.alert) }
        Spacer(Modifier.weight(1f))
        SecondaryButton(stringResource(R.string.scan_type_code), onTypeCode)
    }
}

@Composable
private fun ScanCorners() {
    val c = Bm.c.accent
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(40.dp)) {
        val l = size.minDimension * 0.18f
        val w = 4.dp.toPx()
        val r = androidx.compose.ui.graphics.StrokeCap.Round
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(c, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), w, r)
        line(0f, 0f, l, 0f); line(0f, 0f, 0f, l)
        line(size.width, 0f, size.width - l, 0f); line(size.width, 0f, size.width, l)
        line(0f, size.height, l, size.height); line(0f, size.height, 0f, size.height - l)
        line(size.width, size.height, size.width - l, size.height); line(size.width, size.height, size.width, size.height - l)
    }
}

@Composable
fun ParentCodeScreen(controller: AppController, onScan: () -> Unit, onPaired: (roomId: String) -> Unit) {
    val focus = LocalFocusManager.current
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<PairingError?>(null) }
    var joinJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var joinSeq by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val flow = remember { controller.parentPairing() }
    fun submit(c: String) {
        val clean = c.filter(Char::isDigit).take(Pairing.CODE_LENGTH)
        if (clean.length != Pairing.CODE_LENGTH || busy) return
        focus.clearFocus()
        joinJob?.cancel()
        val seq = ++joinSeq
        busy = true
        waiting = null
        error = null
        joinJob = scope.launch {
            try {
                val paired = flow.joinWithCode(clean, babyName = "", onWaiting = { if (joinSeq == seq) waiting = it })
                if (joinSeq == seq) {
                    controller.refresh()
                    onPaired(paired.roomId)
                }
            } catch (e: PairingFailure) {
                if (joinSeq == seq) {
                    error = e.error
                }
            } finally {
                if (joinSeq == seq) {
                    busy = false
                    waiting = null
                }
            }
        }
    }
    fun cancelJoin() {
        joinSeq++
        val old = joinJob
        joinJob = null
        waiting = null
        busy = false
        old?.cancel()
    }
    Screen {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(BmIcon.BACK, stringResource(R.string.back), onScan, background = Bm.c.bg)
        }
        if (waiting != null) {
            // Focus solely on the 4-digit check number so the 6-digit code doesn't distract.
            Spacer(Modifier.weight(1f))
            WaitingForApproval(waiting.orEmpty(), Modifier.fillMaxWidth(), onCancel = ::cancelJoin)
            Spacer(Modifier.weight(1f))
            return@Screen
        }
        Title(stringResource(R.string.code_title))
        Body(stringResource(R.string.code_body))
        VSpace(4.dp)
        OutlinedTextField(
            value = Pairing.formatCode(code),
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(Pairing.CODE_LENGTH)
                val changed = digits != code
                code = digits
                error = null
                if (changed && digits.length == Pairing.CODE_LENGTH) submit(digits)
            },
            placeholder = {
                Text(
                    "000 000",
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        letterSpacing = 4.sp,
                    ),
                    color = Bm.c.muted.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                )
            },
            textStyle = MaterialTheme.typography.headlineLarge.copy(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp,
                textAlign = TextAlign.Center,
                color = Bm.c.fg,
            ),
            singleLine = true,
            enabled = !busy,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit(code) }),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Bm.c.surface,
                unfocusedContainerColor = Bm.c.surface,
                errorContainerColor = Bm.c.surface,
                focusedBorderColor = Bm.c.accent,
                unfocusedBorderColor = Bm.c.surface2,
                errorBorderColor = Bm.c.alert,
                cursorColor = Bm.c.accent,
            ),
        )
        if (busy) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Small(stringResource(R.string.joining), color = Bm.c.fg)
            }
        }
        error?.let { Body(pairingErrorText(it), Modifier.fillMaxWidth(), color = Bm.c.alert, align = TextAlign.Center) }
        Spacer(Modifier.weight(1f))
        PrimaryButton(
            stringResource(R.string.code_pair_cta),
            { submit(code) },
            enabled = code.length == Pairing.CODE_LENGTH && !busy,
        )
        SecondaryButton(stringResource(R.string.code_scan_instead), onScan)
    }
}

@Composable
fun ParentPairedScreen(controller: AppController, roomId: String, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    var name by remember { mutableStateOf(controller.store.pairings.parent(roomId)?.babyName ?: "") }
    val scope = rememberCoroutineScope()
    val perms = controller.platform.permissions
    Screen(scroll = false) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            VSpace(8.dp)
            SuccessBadge()
            Title(stringResource(R.string.paired_title))
            Body(stringResource(R.string.paired_parent_body))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.baby_name_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Bm.c.accent, unfocusedBorderColor = Bm.c.surface2,
                    focusedLabelColor = Bm.c.accent, cursorColor = Bm.c.accent,
                ),
            )
            ReliabilityCard(controller)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // On to the start screen with this baby phone, which offers Start once it listens (it rarely does yet: it was
            // just on its pairing screen).
            PrimaryButton(stringResource(R.string.done), {
                controller.setBabyName(roomId, name)
                controller.pickBabyPhone(roomId)
                scope.launch {
                    if (!perms.has(Permission.NOTIFICATIONS)) perms.ask(Permission.NOTIFICATIONS)
                    onDone()
                }
            })
            Small(stringResource(R.string.not_medical), Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }
}

// ---------- Home ----------

/** The baby phone's start screen: Start listening, the camera check and pairing another parent phone. */
@Composable
fun NurseryHomeScreen(controller: AppController, views: PlatformViews, onBack: () -> Unit, onSettings: () -> Unit, onAddPhone: () -> Unit) {
    var check by remember { mutableStateOf(false) }
    if (check) return PreSessionCameraCheck(controller, views) { check = false }
    val scope = rememberCoroutineScope()
    val perms = controller.platform.permissions
    Screen {
        Box(Modifier.padding(top = 8.dp)) { ModeHeader(BmIcon.CRIB, stringResource(R.string.mode_baby), onBack, onSettings) }
        VSpace(16.dp)
        Title(stringResource(R.string.home_nursery_ready))
        Body(stringResource(R.string.home_nursery_body))
        ReliabilityCard(controller)
        Spacer(Modifier.weight(1f))
        PrimaryButton(stringResource(R.string.start_listening), {
            scope.launch {
                if (!perms.has(Permission.MICROPHONE)) perms.ask(Permission.MICROPHONE)
                controller.startNursery()
            }
        })
        SecondaryButton(stringResource(R.string.camera_check), { check = true })
        SecondaryButton(stringResource(R.string.add_parent_phone), onAddPhone)
        Small(stringResource(R.string.not_medical), Modifier.fillMaxWidth(), align = TextAlign.Center)
    }
}

/** The placement check before monitoring starts: the camera choice is remembered for the session. */
@Composable
private fun PreSessionCameraCheck(controller: AppController, views: PlatformViews, onClose: () -> Unit) {
    val media = controller.platform.media
    var front by remember { mutableStateOf(controller.store.settings.frontCamera) }
    var torch by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { media.setCameraFacing(front) }
    DisposableEffect(Unit) { onDispose { if (torch) media.setTorch(false) } }
    CameraCheck(
        controller, views, front,
        onFlip = {
            front = !front
            controller.updateSettings { it.copy(frontCamera = front) }
            media.setCameraFacing(front)
        },
        torch = torch,
        onTorch = { torch = !torch; media.setTorch(torch) },
        onClose = onClose,
    )
}
