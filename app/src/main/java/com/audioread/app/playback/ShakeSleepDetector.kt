package com.audioread.app.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.sqrt

class ShakeSleepDetector(
    private val context: Context,
    private val onShakeDetected: () -> Unit
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isRegistered: Boolean = false
    private var lastTriggerMs: Long = 0L

    fun setMonitoring(active: Boolean) {
        val sm = sensorManager ?: return
        val accel = accelerometer ?: return
        if (active && !isRegistered) {
            isRegistered = sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
        } else if (!active && isRegistered) {
            sm.unregisterListener(this)
            isRegistered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gx = event.values[0] / SensorManager.GRAVITY_EARTH
        val gy = event.values[1] / SensorManager.GRAVITY_EARTH
        val gz = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gx * gx + gy * gy + gz * gz)
        if (gForce < SHAKE_G_THRESHOLD) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastTriggerMs < COOLDOWN_MS) return
        lastTriggerMs = now
        vibrateConfirm()
        onShakeDetected()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun vibrateConfirm() {
        runCatching {
            val effect = VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(effect)
            } else {
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(effect)
            }
        }
    }

    fun release() {
        setMonitoring(false)
    }

    private companion object {
        const val SHAKE_G_THRESHOLD = 2.15f
        const val COOLDOWN_MS = 1_500L
    }
}
