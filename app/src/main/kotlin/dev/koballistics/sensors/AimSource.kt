package dev.koballistics.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** The phone's own axes in the world, before allowing for how it is mounted or for true north. */
sealed interface Attitude {
    /** This phone lacks the sensors. */
    data object Missing : Attitude

    /**
     * @param rotation row by row, turns phone axes into magnetic east, north and up.
     * @param compassPoor the phone doubts its own compass.
     */
    class Known(val rotation: FloatArray, val compassPoor: Boolean) : Attitude
}

/** Follows the phone's attitude for as long as the flow is collected. */
fun attitudes(context: Context): Flow<Attitude> = callbackFlow {
    val manager = context.getSystemService(SensorManager::class.java)
    val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    val listener = object : SensorEventListener {
        private var poor = false

        override fun onSensorChanged(event: SensorEvent) {
            val rotation = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            trySend(Attitude.Known(rotation, poor))
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
            poor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
        }
    }
    val listening = sensor != null && manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
    if (!listening) trySend(Attitude.Missing)
    awaitClose { manager.unregisterListener(listener) }
}.conflate()
