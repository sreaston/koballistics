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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.koballistics.UiState
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.net.Tiles

class Actions(
    val allowLocation: () -> Unit = {},
    val setSettings: (Settings) -> Unit = {},
    val savePreset: (Preset) -> Unit = {},
    val deletePreset: (Preset) -> Unit = {},
)

private enum class Screen { Map, Settings, Preset }

@Composable
fun KoballisticsApp(state: UiState, tiles: Tiles, actions: Actions) {
    var screen by rememberSaveable { mutableStateOf(Screen.Map) }
    // Where the preset editor was opened from, and which preset is in it: null for a new one.
    var editorBack by rememberSaveable { mutableStateOf(Screen.Map) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val camera = rememberSaveable(saver = MapCamera.Saver) { MapCamera() }

    fun edit(preset: Preset?) {
        editorBack = screen
        editing = preset?.id
        screen = Screen.Preset
    }

    BackHandler(screen != Screen.Map) { screen = if (screen == Screen.Preset) editorBack else Screen.Map }

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        LocalTextStyle provides MaterialTheme.typography.bodyLarge,
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).scanLines().safeDrawingPadding()) {
            when (screen) {
                Screen.Map -> MapScreen(state, camera, tiles, actions, { edit(null) }, { screen = Screen.Settings })
                Screen.Settings -> SettingsScreen(
                    state.settings, state.presets, state.aim, actions, ::edit, back = { screen = Screen.Map },
                )
                Screen.Preset -> {
                    val original = remember(editing) { state.presets.firstOrNull { it.id == editing } }
                    PresetScreen(
                        original, state.settings, canDelete = state.presets.size > 1,
                        save = {
                            actions.savePreset(it)
                            // Added from the map, it is wanted right away.
                            if (editorBack == Screen.Map) actions.setSettings(state.settings.copy(selectedPreset = it.id))
                            screen = editorBack
                        },
                        delete = {
                            original?.let(actions.deletePreset)
                            screen = editorBack
                        },
                        back = { screen = editorBack },
                    )
                }
            }
        }
    }
}
