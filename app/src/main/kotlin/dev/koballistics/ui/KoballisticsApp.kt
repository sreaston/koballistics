package dev.koballistics.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.koballistics.UiState
import dev.koballistics.data.Field
import dev.koballistics.data.MapStyle
import dev.koballistics.data.Overlay
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.net.Maps

class Actions(
    val allowLocation: () -> Unit = {},
    val setSettings: (Settings) -> Unit = {},
    val savePreset: (Preset) -> Unit = {},
    val deletePreset: (Preset) -> Unit = {},
    val saveField: (Field) -> Unit = {},
    val stopDownload: () -> Unit = {},
    val deleteField: (Field) -> Unit = {},
    val pickOverlay: () -> Unit = {},
    val saveOverlay: (Overlay) -> Unit = {},
    val loadPicture: (overlay: Long) -> Unit = {},
    val deleteOverlay: (Overlay) -> Unit = {},
)

/** [Frame] is the map again, for choosing a field to download. [Place] is for laying an overlay on the map. */
private enum class Screen { Map, Settings, Preset, Calibrate, Frame, Place }

@Composable
fun KoballisticsApp(state: UiState, maps: Maps, actions: Actions) {
    // The screens passed through to get here, so that Back retraces them.
    var trail by rememberSaveable { mutableStateOf(listOf(Screen.Map)) }
    // Which preset is being edited or calibrated: null for a new one.
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var placing by rememberSaveable { mutableStateOf<Long?>(null) }
    val camera = rememberSaveable(saver = MapCamera.Saver) { MapCamera() }
    val chosen = state.presets.firstOrNull { it.id == editing }

    fun open(screen: Screen, preset: Preset? = null) {
        editing = preset?.id
        trail = trail + screen
    }

    fun back() {
        if (trail.last() == Screen.Frame || trail.last() == Screen.Place) camera.follow()
        trail = trail.dropLast(1)
    }

    fun useAerial() = actions.setSettings(state.settings.copy(mapStyle = MapStyle.Aerial))

    BackHandler(trail.size > 1) { back() }

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        LocalTextStyle provides MaterialTheme.typography.bodyLarge,
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).scanLines().safeDrawingPadding()) {
            when (trail.last()) {
                Screen.Map -> MapScreen(
                    state, camera, maps, actions,
                    addPreset = { open(Screen.Preset) },
                    calibrate = { state.preset?.let { open(Screen.Calibrate, it) } },
                    openSettings = { open(Screen.Settings) },
                )
                Screen.Settings -> SettingsScreen(
                    state, actions,
                    edit = { open(Screen.Preset, it) },
                    addField = {
                        useAerial()
                        camera.startFraming(state.fix?.place)
                        open(Screen.Frame)
                    },
                    placeOverlay = {
                        actions.loadPicture(it.id)
                        placing = it.id
                        // Wherever it is likeliest to belong.
                        val area = it.area ?: state.fields.list.lastOrNull()?.field?.area
                        val pin = it.pins.lastOrNull()
                        if (area != null) camera.show(area)
                        else if (pin != null) camera.lookAt(pin.place, 18.0)
                        else camera.startFraming(state.fix?.place)
                        open(Screen.Place)
                    },
                    showOverlay = {
                        it.area?.let(camera::show)
                        trail = listOf(Screen.Map)
                    },
                    showField = {
                        useAerial()
                        camera.show(it.area)
                        trail = listOf(Screen.Map)
                    },
                    back = ::back,
                )
                Screen.Frame -> FrameScreen(
                    state, camera, maps,
                    download = {
                        actions.saveField(it)
                        back()
                    },
                    cancel = ::back,
                )
                Screen.Place -> {
                    val overlay = state.overlays.list.firstOrNull { it.id == placing }
                    if (overlay == null) LaunchedEffect(Unit) { back() }
                    else PlaceScreen(state, overlay, state.overlays.pictures[overlay.id], camera, maps, actions, ::back)
                }
                Screen.Preset -> {
                    val original = remember(editing) { chosen }
                    PresetScreen(
                        // Calibrating may have changed it since.
                        chosen ?: original, state.settings, canDelete = state.presets.size > 1,
                        save = {
                            actions.savePreset(it)
                            // Added from the map, it is wanted right away.
                            if (trail.dropLast(1).last() == Screen.Map) {
                                actions.setSettings(state.settings.copy(selectedPreset = it.id))
                            }
                            back()
                        },
                        delete = {
                            original?.let(actions.deletePreset)
                            back()
                        },
                        calibrate = { open(Screen.Calibrate, chosen) },
                        back = ::back,
                    )
                }
                Screen.Calibrate ->
                    if (chosen == null) LaunchedEffect(Unit) { back() }
                    else CalibrateScreen(chosen, state.settings, state.aim, actions.savePreset, ::back)
            }
        }
    }
}
