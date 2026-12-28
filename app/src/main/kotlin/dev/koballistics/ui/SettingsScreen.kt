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
import dev.koballistics.core.Aim
import dev.koballistics.data.Mount
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings

@Composable
fun SettingsScreen(
    settings: Settings, presets: List<Preset>, aim: Aim?, actions: Actions, edit: (Preset?) -> Unit, back: () -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val save = actions.setSettings
    TermButton("Back", back)
    Prompt("nano tinkers.cfg")
    KoboldArt(Kobold.Tinker, Modifier.align(Alignment.CenterHorizontally))

    Panel("presets") {
        presets.forEach { preset ->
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

    Panel("wind") {
        Choices(listOf(false to "Leave out", true to "Include"), settings.useWind) { save(settings.copy(useWind = it)) }
        Note(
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
            Note("1.00 is textbook drag on a smooth ball. If BBs land short of the circle, raise it; if they fly past, lower it.")
        }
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
