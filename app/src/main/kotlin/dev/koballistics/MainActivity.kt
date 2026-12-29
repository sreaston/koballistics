package dev.koballistics

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.koballistics.ui.Actions
import dev.koballistics.ui.KoballisticsApp
import dev.koballistics.ui.KoballisticsTheme

class MainActivity : ComponentActivity() {
    private val model: KoballisticsViewModel by viewModels()

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        model.checkAccess()
        // Once Android stops asking, its settings page is the only way left.
        val refused = result[Manifest.permission.ACCESS_FINE_LOCATION] == false
        if (refused && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private val pickPicture = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importOverlay(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nobody can keep tapping a phone that is strapped to a replica.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val actions = Actions(
            allowLocation = {
                askLocation.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
            },
            setSettings = model::setSettings,
            savePreset = model::savePreset,
            deletePreset = model::deletePreset,
            saveField = model::saveField,
            stopDownload = model::stopDownload,
            deleteField = model::deleteField,
            pickOverlay = { pickPicture.launch(arrayOf("image/*")) },
            saveOverlay = model::saveOverlay,
            loadPicture = model::loadPicture,
            deleteOverlay = model::deleteOverlay,
        )
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val daylight = state.settings.daylight
            // Match the status bar's icons to the app's own colours, not the system's.
            LaunchedEffect(daylight) {
                val clear = Color.TRANSPARENT
                val bars = if (daylight) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
                enableEdgeToEdge(bars, bars)
            }
            KoballisticsTheme(daylight) { KoballisticsApp(state, model.maps, actions) }
        }
    }

    override fun onResume() {
        super.onResume()
        model.checkAccess()
    }
}
