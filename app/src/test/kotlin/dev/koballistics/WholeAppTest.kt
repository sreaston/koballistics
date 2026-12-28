package dev.koballistics

import android.Manifest
import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.math.cos
import kotlin.math.sin

/** The real activity, from simulated sensors through to the words on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "w411dp-h891dp-xhdpi")
class WholeAppTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
    private val sensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)

    /** Tips the phone's top edge up from lying flat, facing magnetic north. */
    private fun tilt(degrees: Double) {
        val half = Math.toRadians(degrees) / 2
        val event: SensorEvent = SensorEventBuilder.newBuilder()
            .setSensor(sensor).setValues(floatArrayOf(sin(half).toFloat(), 0f, 0f, cos(half).toFloat())).build()
        repeat(60) { sensors.sendSensorEventToListeners(event) }
    }

    private fun waitForText(text: String, send: () -> Unit) = compose.waitUntil(20_000) {
        send()
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun `tilting the phone moves the aim`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        sensors.addSensor(sensor)
        val manager = app.getSystemService(LocationManager::class.java)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        // Out at sea in the Gulf of Guinea, where the declination is a few degrees west.
        val place = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 0.1
            longitude = 0.1
            accuracy = 4f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(manager).simulateLocation(place)

        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("up 10.0°") { tilt(10.0) }
            waitForText("down 5.0°") { tilt(-5.0) }
            waitForText("N 35") { tilt(0.0) } // True north, so a little under 360.
            compose.waitUntil(5_000) {
                compose.onAllNodesWithContentDescription("The BB should land", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }
}
