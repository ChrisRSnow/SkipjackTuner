package com.crsnow.skipjack

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.crsnow.skipjack.ui.MotionInput

/**
 * The phone's accelerometer, as fast as it goes (over 200 readings a second needs the HIGH_SAMPLING_RATE_SENSORS
 * permission), read on its own thread.
 */
class AndroidMotionInput private constructor(private val sensors: SensorManager, private val sensor: Sensor) : MotionInput {
    private var thread: HandlerThread? = null
    private var listener: SensorEventListener? = null

    override val description = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, ${sensor.name}"

    override fun start(onReading: (nanos: Long, x: Float, y: Float, z: Float) -> Unit) {
        stop()
        val thread = HandlerThread("tuner-motion").apply { start() }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) = onReading(e.timestamp, e.values[0], e.values[1], e.values[2])
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_FASTEST, Handler(thread.looper))
        this.thread = thread
        this.listener = listener
    }

    override fun stop() {
        listener?.let(sensors::unregisterListener)
        listener = null
        thread?.quitSafely()
        thread = null
    }

    override fun now() = SystemClock.elapsedRealtimeNanos()

    companion object {
        /** The most between readings, in microseconds, for a string to be felt: a phone's sensor gives one every 2500 or so. */
        private const val SLOWEST_DELAY = 3000

        /** The phone's accelerometer, or null if it has none fast enough. */
        fun of(context: Context): AndroidMotionInput? {
            val sensors = context.applicationContext.getSystemService(SensorManager::class.java) ?: return null
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return null
            return if (sensor.minDelay in 1..SLOWEST_DELAY) AndroidMotionInput(sensors, sensor) else null
        }
    }
}
