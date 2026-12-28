package dev.koballistics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import dev.koballistics.UiState
import dev.koballistics.WindState
import dev.koballistics.core.compassPoint
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.net.Tiles
import dev.koballistics.sensors.LocationAccess
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MapScreen(
    state: UiState, camera: MapCamera, tiles: Tiles, actions: Actions, addPreset: () -> Unit, openSettings: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val settings = state.settings
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Range(state)
            TermChoice(
                if (settings.useWind) "Wind on" else "Wind off", settings.useWind,
                { actions.setSettings(settings.copy(useWind = !settings.useWind)) }, role = Role.Switch,
            )
            TermButton("Settings", openSettings)
        }
        Note(aimText(state))
        if (settings.useWind) WindLine(state.wind, settings)
        warning(state)?.let { Note(it, MaterialTheme.colorScheme.error) }
    }
    Dashes()
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        val fix = state.fix
        if (fix == null) {
            Lost(state.access, actions.allowLocation)
        } else {
            MapView(fix.place, state.aim, state.solution, camera, tiles, "Map. ${landingText(state)}", Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.CenterEnd).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
                val button = Modifier.background(MaterialTheme.colorScheme.background)
                TermButton("+", { camera.zoomBy(0.5) }, button, description = "Zoom in")
                TermButton("-", { camera.zoomBy(-0.5) }, button, description = "Zoom out")
                if (camera.centre != null) TermButton("Me", camera::follow, button, description = "Follow me")
            }
            Text(
                "© OpenStreetMap contributors",
                Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colorScheme.background).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Dashes()
    PresetPicker(state, { actions.setSettings(settings.copy(selectedPreset = it.id)) }, addPreset)
}

@Composable
private fun RowScope.Range(state: UiState) = Row(Modifier.weight(1f)) {
    val settings = state.settings
    Text(
        state.solution?.let { settings.distance(it.flight.landing.distanceM).fixed(0) } ?: "–",
        Modifier.alignByBaseline(),
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
    )
    Text(
        " ${settings.distanceUnit}" + state.solution?.let { " ± ${settings.distance(it.radiusM).fixed(0)}" }.orEmpty(),
        Modifier.alignByBaseline(),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

private fun aimText(state: UiState): String {
    val aim = state.aim ?: return if (state.sensorsMissing) "No aim" else "Finding your aim…"
    val tilt = if (aim.pitchDeg < 0) "down" else "up"
    val heading = aim.headingDeg.roundToInt() % 360
    return "${compassPoint(aim.headingDeg)} ${"%03d".format(heading)}°  ·  $tilt ${abs(aim.pitchDeg).fixed(1)}°" +
        state.solution?.let { "  ·  lands in ${it.flight.timeS.fixed(1)} s" }.orEmpty()
}

private fun landingText(state: UiState): String {
    val landing = state.solution?.flight?.landing ?: return "Landing point unknown."
    return "The BB should land ${state.settings.distance(landing.distanceM).fixed(0)} ${state.settings.distanceUnit} away."
}

@Composable
private fun WindLine(wind: WindState, settings: Settings) {
    val report = wind.report
    if (report == null) {
        val text = wind.problem?.let { "Wind left out: $it." } ?: "Asking the NWS about the wind…"
        Note(text, if (wind.problem == null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
        return
    }
    fun speed(mps: Double) = settings.windSpeed(mps).fixed(0)
    val blowing =
        if (report.wind.speedMps == 0.0) "Calm"
        else "${speed(report.wind.speedMps)} ${settings.windUnit} from ${compassPoint(report.wind.fromDeg)}" +
            report.gustMps?.let { ", gusts ${speed(it)}" }.orEmpty()
    val minutes = Duration.between(report.time, Instant.now()).toMinutes().coerceAtLeast(0)
    val source = report.source?.let { "$it, $minutes min ago" } ?: "NWS forecast"
    Note("$blowing  ·  $source", MaterialTheme.colorScheme.tertiary)
}

/** The one thing most worth knowing about why the circle may be wrong. */
private fun warning(state: UiState): String? = when {
    state.sensorsMissing -> "This phone has no compass, so it cannot tell where you aim."
    state.compassPoor -> "The compass is unsure. Turn the phone through a figure of eight."
    state.fix == null -> null
    state.access == LocationAccess.Approximate -> "Only a rough location is allowed, so the map may be far off."
    state.fix.accuracyM > POOR_FIX_M ->
        "Your place is only known to ${state.settings.distance(state.fix.accuracyM).fixed(0)} ${state.settings.distanceUnit}."
    else -> null
}

private const val POOR_FIX_M = 20

/** Shown in place of the map until there is somewhere to centre it. */
@Composable
private fun Lost(access: LocationAccess, allow: () -> Unit) = Column(
    Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
) {
    if (access == LocationAccess.None) {
        KoboldArt(Kobold.Worried)
        Text("Skrit: \"Where are we? Skrit cannot draw a map of nowhere.\"", color = MaterialTheme.colorScheme.tertiary, textAlign = TextAlign.Center)
        TermButton("Allow location", allow, loud = true)
    } else {
        KoboldArt(Kobold.Searching)
        Text("Looking for you…", style = MaterialTheme.typography.titleMedium)
        Note("Make sure location is switched on. It is quicker outdoors.")
    }
}

/** The preset in use, and a menu of the rest that opens upwards from the foot of the screen. */
@Composable
private fun PresetPicker(state: UiState, select: (Preset) -> Unit, add: () -> Unit) = BoxWithConstraints(
    Modifier.fillMaxWidth().padding(8.dp),
) {
    var open by remember { mutableStateOf(false) }
    val colours = MaterialTheme.colorScheme
    val current = state.preset
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, colours.outline)
            .clickable(role = Role.DropdownList) { open = true }
            .semantics(mergeDescendants = true) { contentDescription = "Choose a preset" }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                current?.name ?: "No preset", style = MaterialTheme.typography.titleMedium, color = colours.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            current?.let { Note(it.summary(state.settings)) }
        }
        Text("[ v ]", color = colours.primary)
    }
    DropdownMenu(
        open, { open = false },
        Modifier.width(maxWidth),
        containerColor = colours.background,
        border = BorderStroke(1.dp, colours.outline),
        tonalElevation = 0.dp,
    ) {
        state.presets.forEach { preset ->
            val chosen = preset.id == current?.id
            DropdownMenuItem(
                {
                    Column {
                        Text(preset.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(preset.summary(state.settings), style = MaterialTheme.typography.bodySmall)
                    }
                },
                {
                    open = false
                    select(preset)
                },
                Modifier.background(if (chosen) colours.primary else colours.background),
                colors = MenuDefaults.itemColors(textColor = if (chosen) colours.onPrimary else colours.onBackground),
            )
        }
        Dashes()
        DropdownMenuItem(
            { Text("+ Add preset", style = MaterialTheme.typography.titleMedium) },
            {
                open = false
                add()
            },
            colors = MenuDefaults.itemColors(textColor = colours.primary),
        )
    }
}

fun Preset.summary(settings: Settings) =
    "${settings.velocity(speedMps).fixed(0)} ${settings.velocityUnit}" +
        (if (measuredWithChronoBb) " on 0.20 g" else "") + "  ·  firing ${bbMassGrams.fixed(2)} g"
