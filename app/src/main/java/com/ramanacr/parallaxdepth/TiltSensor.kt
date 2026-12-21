package com.ramanacr.parallaxdepth

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Turns the phone's orientation into a tilt value in [-1, 1] on each axis.
 *
 * The "neutral" pose slowly follows the way the user actually holds the phone,
 * so the picture is centred whether they are standing, sitting or lying down,
 * and only quick tilts around that pose move the layers.
 */
class TiltSensor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    // Game rotation vector ignores the magnetometer, so it doesn't jump near metal.
    private val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    val isAvailable: Boolean get() = sensor != null

    /** Latest tilt, read from the GL thread. x = left/right, y = forward/back. */
    @Volatile var tiltX = 0f
        private set
    @Volatile var tiltY = 0f
        private set

    private val rotation = FloatArray(9)
    private val orientation = FloatArray(3)
    private var basePitch = 0f
    private var baseRoll = 0f
    private var hasBase = false
    private var running = false

    /** @param lowPower read the sensor less often (battery saver). */
    fun start(lowPower: Boolean = false) {
        if (running || sensor == null) return
        hasBase = false
        val rate = if (lowPower) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME
        sensorManager.registerListener(this, sensor, rate)
        running = true
    }

    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this)
        running = false
        tiltX = 0f
        tiltY = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        SensorManager.getOrientation(rotation, orientation)
        val pitch = orientation[1] // forward/back
        val roll = orientation[2]  // left/right

        if (!hasBase) {
            basePitch = pitch
            baseRoll = roll
            hasBase = true
        }

        // Let the neutral pose drift towards the current one.
        basePitch += angleDiff(pitch, basePitch) * BASE_FOLLOW
        baseRoll += angleDiff(roll, baseRoll) * BASE_FOLLOW

        tiltX = (angleDiff(roll, baseRoll) / MAX_ANGLE).coerceIn(-1f, 1f)
        tiltY = (angleDiff(pitch, basePitch) / MAX_ANGLE).coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** Shortest signed difference between two angles, so ±π doesn't flip. */
    private fun angleDiff(a: Float, b: Float): Float {
        val d = a - b
        return atan2(sin(d), cos(d))
    }

    private companion object {
        /** Tilt (radians) that moves the layers all the way. ~20°. */
        const val MAX_ANGLE = (PI / 9).toFloat()

        /** How fast the neutral pose follows the phone, per sensor event. */
        const val BASE_FOLLOW = 0.01f
    }
}
