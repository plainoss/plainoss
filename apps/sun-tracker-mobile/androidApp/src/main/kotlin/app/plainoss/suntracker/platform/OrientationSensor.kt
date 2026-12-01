package app.plainoss.suntracker.platform

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.ar.CompassAccuracy
import app.plainoss.suntracker.ui.ar.PoseMath
import app.plainoss.suntracker.ui.ar.PoseSmoother
import app.plainoss.suntracker.ui.ar.PoseSource
import app.plainoss.suntracker.ui.ar.wrap180

/**
 * Device orientation from the fused rotation-vector sensor, or accelerometer plus magnetometer
 * where that is missing. Listens on the main thread and publishes a smoothed [pose] corrected
 * to true north with [declinationDegrees].
 */
class OrientationSensor(context: Context) : PoseSource, SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val display = ContextCompat.getDisplayOrDefault(context)
    private val rotationVector = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensors?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    /** False on devices that cannot tell where they point. */
    override val available: Boolean = rotationVector != null || (accelerometer != null && magnetometer != null)

    override var pose by mutableStateOf<CameraPose?>(null)
        private set
    override var compassUnreliable by mutableStateOf(false)
        private set

    /** Magnetic declination at the user's place, east positive. */
    var declinationDegrees = 0.0

    override var headingOffset by mutableDoubleStateOf(0.0)
        private set

    override fun applyHeadingOffset(degrees: Double) {
        headingOffset = wrap180(degrees)
    }

    private val smoother = PoseSmoother()
    private val matrix = FloatArray(9)
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false
    private var status = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
    private var headingError = -1f

    fun start() {
        val manager = sensors ?: return
        if (rotationVector != null) {
            manager.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME)
        } else if (accelerometer != null && magnetometer != null) {
            manager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
            manager.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensors?.unregisterListener(this)
        smoother.reset()
        hasGravity = false
        hasGeomagnetic = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                headingError = if (event.values.size > 4) event.values[4] else -1f
                updateAccuracy(event.accuracy)
                publish()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                event.values.copyInto(gravity, endIndex = 3)
                hasGravity = true
                if (hasGeomagnetic && SensorManager.getRotationMatrix(matrix, null, gravity, geomagnetic)) publish()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                event.values.copyInto(geomagnetic, endIndex = 3)
                hasGeomagnetic = true
                updateAccuracy(event.accuracy)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        if (sensor.type == Sensor.TYPE_ROTATION_VECTOR || sensor.type == Sensor.TYPE_MAGNETIC_FIELD) updateAccuracy(accuracy)
    }

    private fun updateAccuracy(accuracy: Int) {
        status = accuracy
        val unreliable = CompassAccuracy.isUnreliable(status, headingError)
        if (unreliable != compassUnreliable) compassUnreliable = unreliable
    }

    private fun publish() {
        val smoothed = smoother.update(DoubleArray(9) { matrix[it].toDouble() })
        pose = PoseMath.cameraPose(smoothed, display.rotation, declinationDegrees + headingOffset)
    }
}

/** An [OrientationSensor] that runs while the screen is resumed and stops when paused or left. */
@Composable
fun rememberOrientationSensor(latitude: Double, longitude: Double): OrientationSensor {
    val context = LocalContext.current
    val sensor = remember(context) { OrientationSensor(context) }
    sensor.declinationDegrees = remember(latitude, longitude) {
        GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble()
    }
    LifecycleResumeEffect(sensor) {
        sensor.start()
        onPauseOrDispose { sensor.stop() }
    }
    return sensor
}
