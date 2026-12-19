package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.ask
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Full-screen live view from the nursery phone's own camera, to place it so the whole cot is in the picture.
 * Works before and during a session; the camera runs only while this is open, and it closes itself after two
 * minutes so a forgotten preview doesn't keep the camera and screen on all night.
 */
@Composable
fun CameraCheck(
    controller: AppController,
    views: PlatformViews,
    front: Boolean,
    onFlip: () -> Unit,
    torch: Boolean,
    onTorch: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val media = controller.platform.media
    val perms = controller.platform.permissions
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(perms.has(Permission.CAMERA)) }
    var asked by remember { mutableStateOf(false) }
    var canRetry by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (!allowed) {
            val ok = perms.ask(Permission.CAMERA)
            allowed = ok
            asked = true
            if (!ok) canRetry = perms.canAskAgain(Permission.CAMERA)
        }
    }
    // Returning from OS Settings grants the camera without a callback: pick it up while this screen is open.
    LaunchedEffect(allowed, asked) {
        while (!allowed && asked) {
            delay(1_500)
            if (perms.has(Permission.CAMERA)) allowed = true
        }
    }
    LaunchedEffect(Unit) {
        delay(CHECK_MS)
        onClose()
    }
    DisposableEffect(Unit) {
        controller.platform.device.keepScreenOn(true)
        controller.platform.device.setScreenBrightness(null)
        onDispose { controller.platform.device.keepScreenOn(false) }
    }
    val handle = remember(allowed) { if (allowed) media.localPreviewHandle() else null }
    BackHandlerCompat(true, onClose)
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) {}) {
        if (handle != null) views.VideoView(handle, Modifier.fillMaxSize())
        else Column(
            Modifier.align(Alignment.Center).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(BmIcon.CAMERA, Color(0xFFB9BCD0), 36.dp)
            Small(stringResource(Res.string.camera_check_no_permission), color = Color.White, align = TextAlign.Center)
            if (asked) {
                TextLink(
                    stringResource(if (canRetry) Res.string.pair_retry else Res.string.perm_open_settings),
                    {
                        if (canRetry) {
                            scope.launch {
                                val ok = perms.ask(Permission.CAMERA)
                                allowed = ok
                                if (!ok) canRetry = perms.canAskAgain(Permission.CAMERA)
                            }
                        } else {
                            perms.openAppSettings()
                        }
                    },
                )
            }
        }
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(Res.string.camera_check_hint),
                Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x99000000)).padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (media.cameras.canFlip) {
                    RoundIcon(BmIcon.FLIP, stringResource(Res.string.video_flip), onFlip, Color.White, Color(0x99000000))
                }
                if (onTorch != null && media.cameras.hasTorch) {
                    RoundIcon(BmIcon.TORCH, stringResource(Res.string.light_torch), onTorch, if (torch) Color(0xFFFFC46B) else Color.White, Color(0x99000000))
                }
                PrimaryButton(stringResource(Res.string.done), onClose, Modifier.weight(1f))
            }
            if (front) Small(stringResource(Res.string.camera_check_front), Modifier.padding(top = 8.dp), Color.White)
        }
    }
}

private const val CHECK_MS = 2 * 60_000L
