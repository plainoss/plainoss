package app.plainoss.suntracker.ui.ar

import android.Manifest
import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.R
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SolarCalculator
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val GUIDANCE_MILLIS = 6_000L

/**
 * The AR tab: the camera view (or a drawn sky without camera access) with the day's sun path,
 * the sun at the selected time and guidance towards it, following where the phone points.
 */
@Composable
fun ArScreen(ui: AppUiState, actions: SunUiActions, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sensor = rememberOrientationSensor(ui.sun.latitude, ui.sun.longitude)
    val initialAccess = remember(context) { CameraAccess.initial(context) }
    ArContent(ui, actions, sensor, initialAccess, modifier)
}

/** [ArScreen] with its orientation source and starting camera state injected, for tests. */
@Composable
internal fun ArContent(
    ui: AppUiState,
    actions: SunUiActions,
    poses: PoseSource,
    initialAccess: CameraAccess,
    modifier: Modifier = Modifier,
    clock: () -> Long = System::currentTimeMillis,
    hasCameraPermission: (Context) -> Boolean = CameraAccess::hasPermission,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var access by rememberSaveable { mutableStateOf(initialAccess) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        access = when {
            granted -> CameraAccess.Granted
            canAskAgain -> CameraAccess.Declined
            else -> CameraAccess.Blocked
        }
    }
    // Coming back from system settings may have granted or revoked the permission; a revoke
    // also kills the process, after which the saved state would still say Granted.
    LifecycleResumeEffect(access) {
        val hasPermission = hasCameraPermission(context)
        if ((access == CameraAccess.Declined || access == CameraAccess.Blocked) && hasPermission) {
            access = CameraAccess.Granted
        } else if (access == CameraAccess.Granted && !hasPermission) {
            access = CameraAccess.NeedsExplanation
        }
        onPauseOrDispose { }
    }
    KeepScreenOn()

    Box(modifier.fillMaxSize().background(Color.Black).testTag("ar_screen")) {
        if (access == CameraAccess.NeedsExplanation) {
            CameraExplanation(
                onContinue = { permission.launch(Manifest.permission.CAMERA) },
                onUseDrawnSky = { access = CameraAccess.Declined },
            )
        } else {
            ArView(
                ui = ui,
                actions = actions,
                poses = poses,
                access = access,
                onCameraFailed = { access = CameraAccess.Failed },
                onAllowCamera = { permission.launch(Manifest.permission.CAMERA) },
                onOpenSettings = { context.startActivity(CameraAccess.appSettingsIntent(context)) },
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
    var poleAnchor by rememberSaveable { mutableStateOf<Double?>(null) }
    var cameraFrame by remember { mutableStateOf<CameraFrame?>(null) }
    var aligning by rememberSaveable { mutableStateOf(false) }
    var compassHintDismissed by rememberSaveable { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val aligned = abs(poses.headingOffset) >= 0.5

    val model = rememberOverlayModel(state, paintSky = !access.showsCamera, poleAnchor = poleAnchor, clock = clock)
    val displayRotation = rememberDisplayRotationDegrees()

    if (access.showsCamera) {
        CameraPreview(onFrame = { cameraFrame = it }, onUnavailable = onCameraFailed, modifier = Modifier.fillMaxSize())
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
        ArHints(
            // Once aligned with the sun the compass reading no longer matters.
            compassUnreliable = poses.compassUnreliable && !compassHintDismissed && !aligned && !aligning,
            sensorsMissing = !poses.available,
            poleText = poleAnchor?.let { poleReadout(ui) },
            onAlign = { aligning = true },
            onDismissCompass = { compassHintDismissed = true },
        )
        DrawnSkyNotice(access, onAllowCamera = onAllowCamera, onOpenSettings = onOpenSettings)
    }

    if (aligning) {
        // Always the real sun right now, whatever time the ribbon shows.
        val realSun = SolarCalculator.position(clock(), state.latitude, state.longitude)
        AlignPanel(
            sunUp = realSun.altitude >= HeadingAlignment.MIN_SUN_ALTITUDE && poses.available,
            currentOffset = poses.headingOffset,
            onSet = {
                poses.pose?.let { pose ->
                    poses.applyHeadingOffset(HeadingAlignment.offsetFor(PoseMath.heading(pose), realSun.azimuth, poses.headingOffset))
                }
                aligning = false
            },
            onReset = {
                poses.applyHeadingOffset(0.0)
                aligning = false
            },
            onCancel = { aligning = false },
            // Beside the crosshair in landscape, below it in portrait, never over the controls.
            modifier = if (landscape) {
                Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, bottom = 96.dp).widthIn(max = 300.dp)
            } else {
                Modifier.align(Alignment.Center).padding(top = 160.dp, start = 16.dp, end = 16.dp)
            },
        )
    }

    ArControls(
        ui = ui,
        actions = actions,
        poleOn = poleAnchor != null,
        aligned = aligned,
        compact = landscape,
        onTogglePole = {
            poleAnchor = if (poleAnchor != null) null else poses.pose?.let(PoseMath::heading) ?: wrap360(state.sun.azimuth + 180)
        },
        onFindSun = {
            guidanceJob?.cancel()
            guidanceJob = scope.launch {
                guiding = true
                launch {
                    repeat(3) {
                        pulse.snapTo(0f)
                        pulse.animateTo(1f, tween(700))
                    }
                    pulse.snapTo(0f)
                }
                delay(GUIDANCE_MILLIS)
                guiding = false
            }
        },
        onAlign = { aligning = !aligning },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}

/** "2.00 m pole 5.00 m ahead · shadow 3.41 m", honest about a sun too low for a shadow. */
@Composable
private fun poleReadout(ui: AppUiState): String {
    val sun = ui.sun
    val pole = Format.length(sun.poleHeightMeters, sun.unit)
    val distance = Format.length(GroundPlane.POLE_DISTANCE_M, sun.unit)
    return sun.shadow?.let { stringResource(R.string.ar_pole_readout, pole, distance, Format.length(it.length, sun.unit)) }
        ?: stringResource(R.string.ar_pole_readout_no_shadow, pole, distance)
}

/** Keeps the display awake while the AR view is shown. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** Display rotation in degrees, refreshed when the configuration changes orientation. */
@Composable
private fun rememberDisplayRotationDegrees(): Int {
    val view = LocalView.current
    val orientation = LocalConfiguration.current.orientation
    return remember(view, orientation) { (view.display?.rotation ?: 0) * 90 }
}
