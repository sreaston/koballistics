package dev.koballistics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings

private val COMMON_WEIGHTS = listOf(0.20, 0.23, 0.25, 0.28, 0.30, 0.32, 0.36, 0.40, 0.43, 0.45)

/** @param original the preset to edit, or null to add one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetScreen(
    original: Preset?, settings: Settings, canDelete: Boolean,
    save: (Preset) -> Unit, delete: () -> Unit, calibrate: () -> Unit, back: () -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var speedText by rememberSaveable { mutableStateOf(original?.let { settings.velocity(it.speedMps).fixed(0) }.orEmpty()) }
    var gramsText by rememberSaveable { mutableStateOf((original?.bbMassGrams ?: 0.25).fixed(2)) }
    var chronoBb by rememberSaveable { mutableStateOf(original?.measuredWithChronoBb ?: true) }
    var hopText by rememberSaveable { mutableStateOf(((original?.hop ?: 1.0) * 100).fixed(0)) }

    val speeds = settings.velocity(15.0)..settings.velocity(300.0)
    val speed = speedText.number()?.takeIf { it in speeds }
    val grams = gramsText.number()?.takeIf { it in 0.05..2.0 }
    val hop = hopText.number()?.takeIf { it in 0.0..200.0 }
    val ready = name.isNotBlank() && speed != null && grams != null && hop != null

    // Showing a speed rounds it, so keep the exact one unless it was changed.
    val exactSpeed = original?.speedMps?.takeIf { speedText == settings.velocity(it).fixed(0) } ?: speed?.let(settings::mps)
    fun edited(): Preset {
        val base = original ?: Preset(System.currentTimeMillis(), "", 0.0, 0.0)
        val new = base.copy(
            name = name.trim(), speedMps = exactSpeed!!, bbMassGrams = grams!!, measuredWithChronoBb = chronoBb, hop = hop!! / 100,
        )
        return if (original == null || new.firesLike(original)) new else new.copy(tests = emptyList(), calibration = null)
    }
    val dropsTests = ready && !original?.tests.isNullOrEmpty() && edited().tests.isEmpty()

    TermButton("Back", back)
    Prompt(if (original == null) "touch new.preset" else "nano ${original.name.lowercase().replace(' ', '-')}.preset")
    KoboldArt(Kobold.Ready, Modifier.align(Alignment.CenterHorizontally))
    Panel(if (original == null) "new preset" else "edit preset") {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        DecimalField(
            "Muzzle speed (${settings.velocityUnit})", speedText, { speedText = it }, wrong = speedText.isNotEmpty() && speed == null,
            help = "Enter a speed from ${speeds.start.fixed(0)} to ${speeds.endInclusive.fixed(0)}",
        )
        Text("That speed was measured with")
        Choices(listOf(true to "a 0.20 g BB", false to "the BB below"), chronoBb) { chronoBb = it }
        Note("Speeds on a box are nearly always for 0.20 g. A heavier BB leaves more slowly, with the same energy.")
    }
    Panel("bb weight") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            COMMON_WEIGHTS.forEach { TermChoice(it.fixed(2), grams == it, { gramsText = it.fixed(2) }) }
        }
        DecimalField("Grams", gramsText, { gramsText = it }, wrong = grams == null, help = "Enter a weight from 0.05 to 2.00")
    }
    if (original != null) Panel("calibration") {
        original.calibration?.let { Text("Lift ${(it.hop * 100).fixed(0)}%, drag factor ${it.dragFactor.fixed(2)}, from ${original.tests.count { t -> t.distanceM != null }} shots") }
        Note(
            if (original.calibration == null) "Fire a few shots at different angles to learn how this replica really flies."
            else "Used in place of the hop-up below. Remove its shots to go back.",
        )
        TermButton("Calibrate", calibrate)
        if (dropsTests) Note("Its shots were fired at another speed or weight, so saving will remove them.", MaterialTheme.colorScheme.error)
    }
    Panel("hop-up") {
        DecimalField("Lift (%)", hopText, { hopText = it }, wrong = hop == null, help = "Enter a number from 0 to 200")
        Note("At 100 the backspin just holds the BB up as it leaves the barrel, for a flat start. 0 is no hop-up. More than 100 makes it climb.")
    }
    FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (original != null) TermButton("Delete", delete, enabled = canDelete)
        TermButton(
            "Save",
            { save(edited()) },
            enabled = ready, loud = true,
        )
    }
}

@Composable
private fun DecimalField(label: String, text: String, change: (String) -> Unit, wrong: Boolean, help: String) =
    OutlinedTextField(
        text, change, Modifier.fillMaxWidth(),
        label = { Text(label) },
        isError = wrong,
        supportingText = if (wrong) ({ Text(help) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
