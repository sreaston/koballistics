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
import androidx.compose.foundation.layout.imePadding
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
import dev.koballistics.FieldsState
import dev.koballistics.UiState
import dev.koballistics.WindState
import dev.koballistics.core.compassPoint
import dev.koballistics.core.toMap
import dev.koballistics.data.Field
import dev.koballistics.data.MapStyle
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.net.Maps
import dev.koballistics.sensors.LocationAccess
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MapScreen(
    state: UiState, camera: MapCamera, maps: Maps, actions: Actions, addPreset: () -> Unit, calibrate: () -> Unit,
    openSettings: () -> Unit,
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
        DownloadLine(state.fields)
        warning(state)?.let { Note(it, MaterialTheme.colorScheme.error) }
    }
    Dashes()
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        val fix = state.fix
        if (fix == null && camera.centre == null) {
            Lost(state.access, actions.allowLocation)
        } else {
            MapView(
                fix?.place, state.aim, state.solution, camera, maps, settings.mapStyle, "Map. ${landingText(state)}",
                Modifier.fillMaxSize(), overlays = state.overlays.list, pictures = state.overlays.pictures,
            )
            MapStyleButton(settings, actions, Modifier.align(Alignment.TopEnd))
            ZoomButtons(camera, Modifier.align(Alignment.CenterEnd)) {
                if (camera.centre != null) TermButton("Me", camera::follow, it, description = "Follow me")
            }
            Credit(settings.mapStyle, Modifier.align(Alignment.BottomEnd))
        }
    }
    Dashes()
    PresetPicker(state, { actions.setSettings(settings.copy(selectedPreset = it.id)) }, addPreset, calibrate)
}

/** The map with a box on it, for choosing a field to keep for use without a signal. */
@Composable
fun FrameScreen(state: UiState, camera: MapCamera, maps: Maps, download: (Field) -> Unit, cancel: () -> Unit) =
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MapView(
                state.fix?.place, null, null, camera, maps, MapStyle.Aerial, "Map with a box in the middle",
                Modifier.fillMaxSize(), framing = true,
            )
            ZoomButtons(camera, Modifier.align(Alignment.CenterEnd))
            Credit(MapStyle.Aerial, Modifier.align(Alignment.BottomEnd))
        }
        Dashes()
        FieldBar(camera.framed, { camera.lookAt(it.toMap(), 16.0) }, download, cancel)
    }

@Composable
internal fun MapStyleButton(settings: Settings, actions: Actions, modifier: Modifier) {
    val aerial = settings.mapStyle == MapStyle.Aerial
    TermButton(
        if (aerial) "Street" else "Aerial",
        { actions.setSettings(settings.copy(mapStyle = if (aerial) MapStyle.Street else MapStyle.Aerial)) },
        modifier.padding(8.dp).background(MaterialTheme.colorScheme.background),
        description = if (aerial) "Show the street map" else "Show the aerial map",
    )
}

@Composable
internal fun ZoomButtons(camera: MapCamera, modifier: Modifier, more: @Composable (Modifier) -> Unit = {}) =
    Column(modifier.padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
        val button = Modifier.background(MaterialTheme.colorScheme.background)
        TermButton("+", { camera.zoomBy(0.5) }, button, description = "Zoom in")
        TermButton("-", { camera.zoomBy(-0.5) }, button, description = "Zoom out")
        more(button)
    }

@Composable
internal fun Credit(style: MapStyle, modifier: Modifier) = Text(
    if (style == MapStyle.Aerial) "USGS, USDA, The National Map" else "© OpenStreetMap contributors",
    modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 4.dp),
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun DownloadLine(fields: FieldsState) {
    val field = fields.list.firstOrNull { it.field.id == fields.downloading } ?: return
    Note("Downloading ${field.field.name}: ${field.saved} of ${field.total}", MaterialTheme.colorScheme.tertiary)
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
    if (settings.windByHand) {
        val hand = settings.handWind
        val text = "${settings.windSpeed(hand.speedMps).fixed(0)} ${settings.windUnit} from ${compassPoint(hand.fromDeg)}  ·  set by hand"
        return Note(text, MaterialTheme.colorScheme.tertiary)
    }
    val report = wind.report
    if (report == null) {
        val text = wind.problem?.let { "Wind left out: $it. You can set it by hand in Settings." } ?: "Asking the NWS about the wind…"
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
private fun PresetPicker(state: UiState, select: (Preset) -> Unit, add: () -> Unit, calibrate: () -> Unit) = BoxWithConstraints(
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
        if (current != null) DropdownMenuItem(
            { Text("Calibrate ${current.name}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            {
                open = false
                calibrate()
            },
            colors = MenuDefaults.itemColors(textColor = colours.primary),
        )
    }
}

fun Preset.summary(settings: Settings) =
    "${settings.velocity(speedMps).fixed(0)} ${settings.velocityUnit}" +
        (if (measuredWithChronoBb) " on 0.20 g" else "") + "  ·  firing ${bbMassGrams.fixed(2)} g" + if (calibration != null) "  ·  calibrated" else ""
