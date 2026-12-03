package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.ar.PoseMath
import app.plainoss.suntracker.ui.ar.PoseSmoother
import app.plainoss.suntracker.ui.ar.PoseSource
import app.plainoss.suntracker.ui.ar.wrap180
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMAttitudeReferenceFrameXMagneticNorthZVertical
import platform.CoreMotion.CMAttitudeReferenceFrameXTrueNorthZVertical
import platform.CoreMotion.CMDeviceMotion
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyLow
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue

/**
 * Device orientation from Core Motion's fused device motion. Uses the true-north reference
 * frame where the device offers it (it needs the compass and location services), so no separate
 * declination correction is needed; otherwise magnetic north. Publishes a smoothed [pose] on the
 * main queue while started.
 */
@Stable
@OptIn(ExperimentalForeignApi::class)
class MotionPoseSource : PoseSource {
    private val manager = CMMotionManager()

    override val available: Boolean = manager.deviceMotionAvailable

    override var pose by mutableStateOf<CameraPose?>(null)
        private set
    override var compassUnreliable by mutableStateOf(false)
        private set
    override var headingOffset by mutableDoubleStateOf(0.0)
        private set

    /** Quarter turns of the interface from portrait, as Android's `Display.getRotation()`. */
    var displayQuarterTurns = 0

    override fun applyHeadingOffset(degrees: Double) {
        headingOffset = wrap180(degrees)
    }

    private val smoother = PoseSmoother()

    fun start() {
        if (!available || manager.deviceMotionActive) return
        val frames = CMMotionManager.availableAttitudeReferenceFrames()
        val frame = if (frames and CMAttitudeReferenceFrameXTrueNorthZVertical != 0uL) {
            CMAttitudeReferenceFrameXTrueNorthZVertical
        } else {
            CMAttitudeReferenceFrameXMagneticNorthZVertical
        }
        manager.deviceMotionUpdateInterval = 1.0 / 60.0
        // Lets iOS show its own figure-8 calibration prompt when the compass needs it.
        manager.showsDeviceMovementDisplay = true
        manager.startDeviceMotionUpdatesUsingReferenceFrame(frame, NSOperationQueue.mainQueue) { motion, _ ->
            motion?.let(::publish)
        }
    }

    fun stop() {
        manager.stopDeviceMotionUpdates()
        smoother.reset()
    }

    private fun publish(motion: CMDeviceMotion) {
        val r = motion.attitude.rotationMatrix.useContents { enuRotation(m11, m12, m13, m21, m22, m23, m31, m32, m33) }
        val accuracy = motion.magneticField.useContents { accuracy }
        val unreliable = accuracy <= CMMagneticFieldCalibrationAccuracyLow
        if (unreliable != compassUnreliable) compassUnreliable = unreliable
        pose = PoseMath.cameraPose(smoother.update(r), displayQuarterTurns, headingOffset)
    }

    companion object {
        /**
         * Converts Core Motion's attitude matrix into the Android-style rotation matrix that
         * [PoseMath] expects (row-major, device axes as columns in East-North-Up).
         *
         * Core Motion's matrix maps reference-frame vectors into device coordinates, so its rows
         * are the device axes in the reference frame (X = north, Y = west, Z = up): the device's
         * x axis is (m11, m12, m13). In ENU that axis is (−m12, m11, m13).
         */
        fun enuRotation(
            m11: Double, m12: Double, m13: Double,
            m21: Double, m22: Double, m23: Double,
            m31: Double, m32: Double, m33: Double,
        ): DoubleArray = doubleArrayOf(
            -m12, -m22, -m32,
            m11, m21, m31,
            m13, m23, m33,
        )
    }
}

/** A [MotionPoseSource] that runs while the screen is resumed and stops when paused or left. */
@Composable
internal fun rememberMotionPoseSource(displayRotationDegrees: Int): MotionPoseSource {
    val source = remember { MotionPoseSource() }
    source.displayQuarterTurns = displayRotationDegrees / 90
    LifecycleResumeEffect(source) {
        source.start()
        onPauseOrDispose { source.stop() }
    }
    return source
}
