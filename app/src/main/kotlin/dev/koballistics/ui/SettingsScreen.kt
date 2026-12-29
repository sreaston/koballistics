package dev.koballistics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.koballistics.FieldState
import dev.koballistics.FieldsState
import dev.koballistics.UiState
import dev.koballistics.data.Field
import dev.koballistics.data.Mount
import dev.koballistics.data.Overlay
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings

@Composable
fun SettingsScreen(
    state: UiState, actions: Actions, edit: (Preset?) -> Unit, addField: () -> Unit, showField: (Field) -> Unit,
    placeOverlay: (Overlay) -> Unit, showOverlay: (Overlay) -> Unit, back: () -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val settings = state.settings
    val aim = state.aim
    val save = actions.setSettings
    TermButton("Back", back)
    Prompt("nano tinkers.cfg")
    KoboldArt(Kobold.Tinker, Modifier.align(Alignment.CenterHorizontally))

    Panel("presets") {
        state.presets.forEach { preset ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Edit", role = Role.Button) { edit(preset) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Note(preset.summary(settings))
                }
                Text("[ Edit ]", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        TermButton("Add preset", { edit(null) }, loud = true)
    }

    Panel("fields") {
        state.fields.list.forEach { FieldRow(it, state.fields, actions, showField) }
        TermButton("Add field", addField, enabled = state.fields.downloading == null, loud = true)
        Note("Keeps the aerial map of a field on this phone, for use without a signal. Do it over Wi-Fi beforehand. US only.")
    }

    Panel("overlays") {
        state.overlays.list.forEach { OverlayRow(it, actions, placeOverlay, showOverlay) }
        if (state.overlays.failed) Note("That picture could not be read. Try saving it as a JPEG or PNG.", MaterialTheme.colorScheme.error)
        TermButton("Add picture", actions.pickOverlay, loud = true)
        Note("Lays your own map of a field over this one, such as a game map with names on it. It should be drawn to scale, looking straight down.")
    }

    Panel("wind") {
        val chosen = if (!settings.useWind) WindFrom.Nowhere else if (settings.windByHand) WindFrom.Hand else WindFrom.Nws
        Choices(WindFrom.entries.map { it to it.label }, chosen) {
            save(settings.copy(useWind = it != WindFrom.Nowhere, windByHand = it == WindFrom.Hand || it == WindFrom.Nowhere && settings.windByHand))
        }
        if (chosen == WindFrom.Hand) key(settings.imperial) {
            NumberField(
                "Wind speed (${settings.windUnit})", settings.windSpeed(settings.handWindMps), 0, 0.0..settings.windSpeed(30.0),
            ) { save(settings.copy(handWindMps = settings.windMps(it))) }
            NumberField("Coming from (°, where 90 is east)", settings.handWindFromDeg, 0, 0.0..360.0) {
                save(settings.copy(handWindFromDeg = it))
            }
            Note("As you feel it where you stand. This needs no signal.")
        } else Note(
            "Fetched from the US National Weather Service, for places in the US only. It is measured at the nearest " +
                "weather station, or forecast when no station has it, so wind at your field may differ.",
        )
    }

    Panel("mounting") {
        Choices(listOf(Mount.TopEdge to "Top edge", Mount.Back to "Back"), settings.mount) { save(settings.copy(mount = it)) }
        Note(
            when (settings.mount) {
                Mount.TopEdge -> "The phone's top edge points at the target, as when it lies along the barrel."
                Mount.Back -> "The phone's back points at the target, as when you look at the screen behind the replica."
            },
        )
        // Fields hold their own text while being typed in, so start them afresh when it changes elsewhere.
        var levelled by rememberSaveable { mutableIntStateOf(0) }
        Text("Tilt now reads ${aim?.pitchDeg?.fixed(1) ?: "–"}°")
        TermButton(
            "It is level now",
            {
                aim?.let { save(settings.copy(pitchTrimDeg = settings.pitchTrimDeg - it.pitchDeg)) }
                levelled++
            },
            enabled = aim != null,
        )
        key(levelled) {
            NumberField("Tilt trim (°)", settings.pitchTrimDeg, 1, -90.0..90.0) { save(settings.copy(pitchTrimDeg = it)) }
        }
        NumberField("Heading trim (°)", settings.headingTrimDeg, 1, -180.0..180.0) {
            save(settings.copy(headingTrimDeg = it))
        }
        Note("Hold the replica level and press the button to cancel out a crooked mount. If the line on the map points too far left, raise the heading trim.")
    }

    Panel("screen") {
        Choices(listOf(false to "Cave", true to "Daylight"), settings.daylight) { save(settings.copy(daylight = it)) }
        Note("Daylight is easier to read in the sun.")
    }
    Panel("units") {
        Choices(listOf(true to "fps, feet", false to "m/s, metres"), settings.imperial) { save(settings.copy(imperial = it)) }
    }

    key(settings.imperial) {
        Panel("flight") {
            NumberField(
                "Muzzle height above the ground (${settings.distanceUnit})", settings.distance(settings.muzzleHeightM), 1,
                settings.distance(0.0)..settings.distance(30.0),
            ) { save(settings.copy(muzzleHeightM = settings.metres(it))) }
            NumberField(
                "Air temperature (${settings.temperatureUnit})", settings.temperature(settings.temperatureC), 0,
                settings.temperature(-40.0)..settings.temperature(55.0),
            ) { save(settings.copy(temperatureC = settings.celsius(it))) }
            NumberField(
                "Altitude (${settings.distanceUnit})", settings.distance(settings.altitudeM), 0,
                settings.distance(-430.0)..settings.distance(5000.0),
            ) { save(settings.copy(altitudeM = settings.metres(it))) }
            NumberField("Drag factor", settings.dragFactor, 2, 0.5..2.0) { save(settings.copy(dragFactor = it)) }
            Note("1.00 is textbook drag on a smooth ball. If BBs land short of the circle, raise it; if they fly past, lower it. Calibrated presets use their own.")
        }
    }
}

@Composable
private fun OverlayRow(overlay: Overlay, actions: Actions, place: (Overlay) -> Unit, goTo: (Overlay) -> Unit) = Column {
    val placed = overlay.placement != null
    Text(overlay.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (!placed) Note("Not on the map yet", MaterialTheme.colorScheme.error)
    if (placed) Choices(Look.entries.map { it to it.name }, Look.of(overlay)) {
        if (it != Look.Hidden) actions.loadPicture(overlay.id)
        actions.saveOverlay(overlay.copy(shown = it != Look.Hidden, faint = it == Look.Faint))
    }
    Row {
        TermButton(if (placed) "Adjust" else "Place", { place(overlay) }, loud = !placed, description = "Place ${overlay.name}")
        if (placed) TermButton("Go there", { goTo(overlay) }, description = "Go to ${overlay.name}")
        TermButton("Delete", { actions.deleteOverlay(overlay) }, description = "Delete ${overlay.name}")
    }
}

private enum class Look {
    Hidden, Faint, Solid;

    companion object {
        fun of(overlay: Overlay) = if (!overlay.shown) Hidden else if (overlay.faint) Faint else Solid
    }
}

private enum class WindFrom(val label: String) { Nowhere("Leave out"), Nws("NWS"), Hand("By hand") }

@Composable
private fun FieldRow(state: FieldState, fields: FieldsState, actions: Actions, show: (Field) -> Unit) = Column {
    val downloading = fields.downloading == state.field.id
    Text(state.field.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Note(
        when {
            state.complete -> "Ready to use without a signal"
            downloading -> "Downloading: ${state.saved} of ${state.total}"
            else -> "${state.saved} of ${state.total} pictures" + if (fields.failed) ". The server did not send the rest." else ""
        },
        if (state.complete || downloading) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
    )
    Row {
        TermButton("Show", { show(state.field) }, description = "Show ${state.field.name}")
        if (downloading) TermButton("Stop", actions.stopDownload)
        else if (!state.complete) TermButton("Get the rest", { actions.saveField(state.field) }, enabled = fields.downloading == null)
        TermButton("Delete", { actions.deleteField(state.field) }, description = "Delete ${state.field.name}")
    }
}

@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> TermChoice(label, value == chosen, { choose(value) }) }
    }

/** Saves as you type whenever the number is in [range], and says what is wanted when it is not. */
@Composable
private fun NumberField(
    label: String, value: Double, decimals: Int, range: ClosedFloatingPointRange<Double>, save: (Double) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(value.fixed(decimals)) }
    val valid = text.number()?.let { it in range } == true
    OutlinedTextField(
        text,
        {
            text = it
            it.number()?.takeIf { n -> n in range }?.let(save)
        },
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        isError = !valid,
        supportingText = if (valid) null else ({
            Text("Enter a number from ${range.start.fixed(decimals)} to ${range.endInclusive.fixed(decimals)}")
        }),
        singleLine = true,
    )
}
