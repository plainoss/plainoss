package app.plainoss.suntracker.ui.ar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.ui.components.isLandscape
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock

private const val GUIDANCE_MILLIS = 6_000L

/**
 * The AR tab: the camera view (or a drawn sky without camera access) with the day's sun path,
 * the sun at the selected time and guidance towards it, following where the phone points.
 */
@Composable
fun ArScreen(ui: AppUiState, actions: SunUiActions, modifier: Modifier = Modifier) {
    val platform = LocalSunPlatform.current
    val poses = platform.rememberPoseSource(ui.sun.latitude, ui.sun.longitude)
    val initialAccess = remember(platform) { platform.camera.initialAccess() }
    ArContent(ui, actions, poses, initialAccess, modifier)
}

/** [ArScreen] with its orientation source and starting camera state injected, for tests. */
@Composable
internal fun ArContent(
    ui: AppUiState,
    actions: SunUiActions,
    poses: PoseSource,
    initialAccess: CameraAccess,
    modifier: Modifier = Modifier,
    clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    val platform = LocalSunPlatform.current
    val camera = platform.camera
    var access by rememberSaveable { mutableStateOf(initialAccess) }
    val requestCamera = camera.rememberPermissionRequest { access = it }
    // Coming back from system settings may have granted or revoked the permission; a revoke
    // also kills the process, after which the saved state would still say Granted.
    LifecycleResumeEffect(access) {
        val hasPermission = camera.hasPermission()
        if ((access == CameraAccess.Declined || access == CameraAccess.Blocked) && hasPermission) {
            access = CameraAccess.Granted
        } else if (access == CameraAccess.Granted && !hasPermission) {
            access = CameraAccess.NeedsExplanation
        }
        onPauseOrDispose { }
    }
    platform.KeepScreenOn()

    Box(modifier.fillMaxSize().background(Color.Black).testTag("ar_screen")) {
        if (access == CameraAccess.NeedsExplanation) {
            CameraExplanation(
                onContinue = requestCamera,
                onUseDrawnSky = { access = CameraAccess.Declined },
            )
        } else {
            ArView(
                ui = ui,
                actions = actions,
                poses = poses,
                access = access,
                onCameraFailed = { access = CameraAccess.Failed },
                onAllowCamera = requestCamera,
                onOpenSettings = camera::openAppSettings,
                clock = clock,
            )
        }
    }
}

@Composable
private fun BoxScope.ArView(
    ui: AppUiState,
    actions: SunUiActions,
    poses: PoseSource,
    access: CameraAccess,
    onCameraFailed: () -> Unit,
    onAllowCamera: () -> Unit,
    onOpenSettings: () -> Unit,
    clock: () -> Long,
) {
    val state = ui.sun
    val scope = rememberCoroutineScope()
    val pulse = remember { Animatable(0f) }
    var guiding by remember { mutableStateOf(false) }
    var guidanceJob by remember { mutableStateOf<Job?>(null) }
    var cameraFrame by remember { mutableStateOf<CameraFrame?>(null) }
    var aligning by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = aligning) { aligning = false }
    var compassHintDismissed by rememberSaveable { mutableStateOf(false) }
    val platform = LocalSunPlatform.current
    val reducedMotion = platform.reducedMotion()
    val landscape = isLandscape()
    val aligned = abs(poses.headingOffset) >= 0.5

    val model = rememberOverlayModel(state, paintSky = !access.showsCamera, clock = clock)
    val displayRotation = platform.displayRotationDegrees()

    if (access.showsCamera) {
        platform.camera.Preview(onFrame = { cameraFrame = it }, onUnavailable = onCameraFailed, modifier = Modifier.fillMaxSize())
    }
    ArOverlay(
        model = model,
        poses = poses,
        verticalFov = { w, h ->
            val frame = cameraFrame?.takeIf { access.showsCamera }
            val optics = frame?.optics
            if (frame == null || optics == null) {
                CameraFov.fallbackDegrees(w.toDouble(), h.toDouble())
            } else {
                CameraFov.verticalDegrees(optics, frame.streamAspect, displayRotation, w.toDouble(), h.toDouble())
            }
        },
        pulse = { pulse.value },
        modifier = Modifier.fillMaxSize(),
    )
    // Keeps the white status bar icons and HUD readable over bright camera images.
    Box(
        Modifier.fillMaxWidth().height(160.dp)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))),
    )

    if (aligning) AlignCrosshair()

    Column(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // In landscape the readouts share one wrapping row to leave the camera its height.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (landscape) Int.MAX_VALUE else 1,
        ) {
            ArHud(state)
            SunDirectionLine(poses, model.sun, announce = guiding)
        }
        val showingCompassHint = poses.compassUnreliable && !compassHintDismissed && !aligned && !aligning && poses.available
        ArHints(
            // Once aligned with the sun the compass reading no longer matters.
            compassUnreliable = showingCompassHint,
            sensorsMissing = !poses.available,
            onAlign = { aligning = true },
            onDismissCompass = { compassHintDismissed = true },
        )
        DrawnSkyNotice(
            access,
            onAllowCamera = onAllowCamera,
            onOpenSettings = onOpenSettings,
            suppressNonActionable = showingCompassHint,
        )
    }

    if (aligning) {
        // Always the real sun right now, whatever time the ribbon shows.
        val realSun = SolarCalculator.position(clock(), state.latitude, state.longitude)
        val onSet = {
            poses.pose?.let { pose ->
                poses.applyHeadingOffset(HeadingAlignment.offsetFor(PoseMath.heading(pose), realSun.azimuth, poses.headingOffset))
            }
            aligning = false
        }
        val onReset = {
            poses.applyHeadingOffset(0.0)
            aligning = false
        }
        val onCancel = { aligning = false }
        val sunUp = realSun.altitude >= HeadingAlignment.MIN_SUN_ALTITUDE && poses.available
        if (landscape) {
            AlignPanel(
                sunUp = sunUp,
                currentOffset = poses.headingOffset,
                onSet = onSet,
                onReset = onReset,
                onCancel = onCancel,
                // Beside the crosshair in landscape, below it in portrait, never over the controls.
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, bottom = 96.dp).widthIn(max = 300.dp),
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 44.dp, start = 16.dp, end = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AlignPanel(
                        sunUp = sunUp,
                        currentOffset = poses.headingOffset,
                        onSet = onSet,
                        onReset = onReset,
                        onCancel = onCancel,
                    )
                }
            }
        }
    }

    ArControls(
        ui = ui,
        actions = actions,
        aligned = aligned,
        compact = landscape,
        onFindSun = {
            guidanceJob?.cancel()
            guidanceJob = scope.launch {
                guiding = true
                if (!reducedMotion) {
                    launch {
                        repeat(3) {
                            pulse.snapTo(0f)
                            pulse.animateTo(1f, tween(700))
                        }
                        pulse.snapTo(0f)
                    }
                }
                delay(GUIDANCE_MILLIS)
                guiding = false
            }
        },
        onAlign = { aligning = !aligning },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}
