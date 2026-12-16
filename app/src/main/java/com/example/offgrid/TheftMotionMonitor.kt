package com.example.offgrid

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper

/** A separate accelerometer listener so changing the automatic theme cannot stop protection. */
internal class TheftMotionMonitor(context: Context, private val onJerk: () -> Unit) :
    SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val detector = JerkDetector()
    private val mainHandler = Handler(Looper.getMainLooper())

    val isAvailable: Boolean get() = accelerometer != null
    var isListening = false
        private set

    fun start(): Boolean {
        if (isListening) return true
        detector.reset()
        val sensor = accelerometer ?: return false
        isListening = sensorManager?.registerListener(
            this, sensor, SensorManager.SENSOR_DELAY_GAME, mainHandler
        ) == true
        return isListening
    }

    fun stop() {
        if (isListening) sensorManager?.unregisterListener(this)
        isListening = false
        detector.reset()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!isListening || event.sensor.type != Sensor.TYPE_ACCELEROMETER ||
            event.values.size < 3) return

        if (detector.addSample(event.values[0], event.values[1], event.values[2], event.timestamp)) {
            onJerk()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}
