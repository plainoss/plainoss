package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.sky.CameraPose
import kotlin.math.hypot
import kotlin.math.tan

/**
 * The horizon as a straight screen line, in pixel offsets (u right, v down) from the screen centre.
 *
 * The camera ray through (u, v) is u·right − v·up + f·forward. It is level when its up component
 * is zero: u·right.z − v·up.z + f·forward.z = 0. That is a line with normal n = (right.z, −up.z);
 * points with n·p > −f·forward.z see the sky.
 *
 * @property pointU/pointV the line's point closest to the centre.
 * @property skyU/skyV unit normal pointing to the sky side; the line runs along (−skyV, skyU).
 */
data class HorizonLine(val pointU: Double, val pointV: Double, val skyU: Double, val skyV: Double)

object Horizon {
    /** Focal length in pixels for a screen [height] tall with [verticalFovDegrees]; same as SkyProjection. */
    fun focalPx(height: Double, verticalFovDegrees: Double): Double = (height / 2) / tan(verticalFovDegrees / 2 * RAD)

    /** Null when the camera points straight up or down and the horizon is at infinity. */
    fun line(pose: CameraPose, focalPx: Double): HorizonLine? {
        val nu = pose.right.z
        val nv = -pose.up.z
        val length = hypot(nu, nv)
        if (length < 1e-6) return null
        val offset = -focalPx * pose.forward.z / length
        return HorizonLine(nu / length * offset, nv / length * offset, nu / length, nv / length)
    }
}
