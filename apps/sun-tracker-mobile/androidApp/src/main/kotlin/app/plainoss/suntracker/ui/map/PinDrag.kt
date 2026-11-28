package app.plainoss.suntracker.ui.map

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.geo.GeoPoint

/** How far below the pin its drag grip sits, and how far above the finger a dragged pin rides. */
internal val PinHandleOffset: Dp = 56.dp

/** Touches within this distance of the pin or its grip pick it up; everything else pans the map. */
private val PinGrabRadius: Dp = 32.dp

/** True when [touch] is close enough to [target] to grab it. */
internal fun isOnPin(touch: Offset, target: Offset?, radiusPx: Float): Boolean =
    target != null && (touch - target).getDistance() <= radiusPx

/**
 * Where the pin goes relative to the finger for a drag that starts at [touch]: the grip keeps its
 * offset, and a grab on the pin itself lifts the pin [liftPx] above the finger so it stays visible.
 */
internal fun grabOffset(touch: Offset, pin: Offset, liftPx: Float): Offset {
    val offset = pin - touch
    return if (offset.y > -liftPx / 2) Offset(0f, -liftPx) else offset
}

/**
 * Lets the user drag the pin, and with it the whole sun overlay, directly. A gesture that starts
 * on the pin or its grip is taken before the map sees it (the initial pass); [onDrag] reports where
 * the pin is, above the finger, and [onDrop] where it was let go. Other gestures pan the map.
 */
internal fun Modifier.pinDrag(
    controller: MapController,
    pin: () -> GeoPoint,
    enabled: Boolean,
    onDrag: (GeoPoint) -> Unit,
    onDrop: (GeoPoint) -> Unit,
): Modifier = composed {
    val density = LocalDensity.current
    val radiusPx = with(density) { PinGrabRadius.toPx() }
    val liftPx = with(density) { PinHandleOffset.toPx() }
    val currentPin by rememberUpdatedState(pin)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDrop by rememberUpdatedState(onDrop)
    pointerInput(controller) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pinScreen = controller.toScreen(currentPin())
            val handle = pinScreen?.let { it + Offset(0f, liftPx) }
            val grabbed = currentEnabled && pinScreen != null &&
                (isOnPin(down.position, pinScreen, radiusPx) || isOnPin(down.position, handle, radiusPx))
            if (!grabbed) return@awaitEachGesture
            down.consume()
            val offset = grabOffset(down.position, pinScreen!!, liftPx)
            var last: GeoPoint? = null
            fun follow(position: Offset) {
                controller.fromScreen(position + offset)?.let {
                    last = it
                    currentOnDrag(it)
                }
            }
            follow(down.position)
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) break
                follow(change.position)
            }
            last?.let(currentOnDrop)
        }
    }
}
