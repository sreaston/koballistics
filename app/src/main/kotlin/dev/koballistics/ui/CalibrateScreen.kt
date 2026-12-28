package dev.koballistics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.koballistics.core.Aim
import dev.koballistics.core.MIN_RANGED_SHOTS
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.data.TestShot
import kotlin.math.abs

/**
 * Tapping the screen nudges the replica, so a mark takes the tilt from a moment before.
 *
 * Readings only come when the tilt changes, so each is taken to hold until the next.
 */
class TiltMemory {
    private val readings = ArrayDeque<Pair<Long, Double>>()

    fun add(timeMs: Long, pitchDeg: Double) {
        readings += timeMs to pitchDeg
        // The last reading from before then still held at the start of it.
        while (readings.size > 1 && readings[1].first <= timeMs - KEEP_MS) readings.removeFirst()
    }

    /** The tilt in the middle of those held shortly before [timeMs], or the latest if there were none then. */
    fun before(timeMs: Long): Double? {
        val start = timeMs - KEEP_MS
        val end = timeMs - TAP_MS
        val held = readings.mapIndexed { i, (from, pitch) ->
            val until = readings.getOrNull(i + 1)?.first ?: end
            pitch to (minOf(until, end) - maxOf(from, start))
        }.filter { it.second > 0 }.sortedBy { it.first }
        var left = held.sumOf { it.second } / 2
        for ((pitch, time) in held) {
            left -= time
            if (left <= 0) return pitch
        }
        return readings.lastOrNull()?.second
    }

    private companion object {
        const val KEEP_MS = 1_200L
        const val TAP_MS = 250L
    }
}

/** Shows the tilt, and turns shots fired and measured on the range into a better flight for [preset]. */
@Composable
fun CalibrateScreen(
    preset: Preset, settings: Settings, aim: Aim?, save: (Preset) -> Unit, back: () -> Unit,
    clock: () -> Long = System::currentTimeMillis,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val memory = remember { TiltMemory() }
    SideEffect { aim?.let { memory.add(clock(), it.pitchDeg) } }
    // Changes when a shot is removed, so that the fields below start afresh with the right numbers.
    var removals by rememberSaveable { mutableIntStateOf(0) }

    TermButton("Back", back)
    Text("Calibrating ${preset.name}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    Note(preset.summary(settings))

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Already huge, so it ignores the system text size rather than running off the screen.
        val size = with(LocalDensity.current) { 120.dp.toSp() }
        Text(
            aim?.let { "${abs(it.pitchDeg).fixed(1)}°" } ?: "–",
            style = MaterialTheme.typography.displayLarge.copy(fontSize = size, lineHeight = size),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            when {
                aim == null -> "Finding your aim…"
                aim.pitchDeg < 0 -> "down"
                else -> "up"
            },
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TermButton(
            "Mark a shot at this angle",
            {
                memory.before(clock())?.let {
                    save(preset.copy(tests = preset.tests + TestShot(it, null, settings.muzzleHeightM, settings.air)))
                }
            },
            enabled = aim != null, loud = true,
        )
    }
    Text(advice(preset.tests), color = MaterialTheme.colorScheme.tertiary)

    if (preset.tests.isNotEmpty()) Panel("shots") {
        key(removals, settings.imperial) {
            preset.tests.forEachIndexed { i, shot ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${i + 1}. ${shot.pitchDeg.fixed(1)}°", Modifier.weight(0.6f))
                    var text by rememberSaveable(i) {
                        mutableStateOf(shot.distanceM?.let { settings.distance(it).fixed(1) }.orEmpty())
                    }
                    val metres = text.number()?.let(settings::metres)?.takeIf { it in 1.0..200.0 }
                    OutlinedTextField(
                        text,
                        {
                            text = it
                            val new = it.number()?.let(settings::metres)?.takeIf { m -> m in 1.0..200.0 }
                            save(preset.copy(tests = preset.tests.mapIndexed { j, t -> if (j == i) t.copy(distanceM = new) else t }))
                        },
                        Modifier.weight(1f),
                        label = { Text("Landed (${settings.distanceUnit})") },
                        isError = text.isNotEmpty() && metres == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    TermButton(
                        "x",
                        {
                            save(preset.copy(tests = preset.tests.filterIndexed { j, _ -> j != i }))
                            removals++
                        },
                        description = "Remove shot ${i + 1}",
                    )
                }
            }
        }
        Note("Measure along the ground to where the BB first landed, not where it rolled to. You can fill these in after shooting.")
    }

    preset.calibration?.let { found ->
        Panel("result") {
            Text("Lift ${(found.hop * 100).fixed(0)}%, drag factor ${found.dragFactor.fixed(2)}")
            Text("Your shots land within about ${settings.distance(found.missM).fixed(1)} ${settings.distanceUnit} of this")
            Note("In use now whenever ${preset.name} is chosen, in place of its hop-up and the drag factor in Settings.")
        }
    }

    Panel("how to") {
        Note("1. Fix the phone to the replica just as you will in play, and level it in Settings.")
        Note("2. Choose a calm day and flat ground. Check the muzzle height, temperature and altitude in Settings.")
        Note("3. Hold an angle, fire, and mark the shot while still holding it.")
        Note("4. Do about three shots each near 0°, 5° and 10°. Different angles help more than many shots at one.")
    }
}

/** What to do next. The kobold is silly but the advice is true. */
internal fun advice(tests: List<TestShot>): String {
    val ranged = tests.filter { it.distanceM != null }
    val angles = tests.map { it.pitchDeg }
    return when {
        tests.isEmpty() -> "Nib: \"Hold still, shoot, then tap. Nib will write the angle down.\""
        tests.size < MIN_RANGED_SHOTS -> "Nib: \"${count(MIN_RANGED_SHOTS - tests.size, "more shot")} before Nib can do sums.\""
        angles.max() - angles.min() < WIDE_ENOUGH_DEG -> "Nib: \"These angles are too alike! Try one ${if (angles.max() < 6) "steeper" else "flatter"}.\""
        ranged.size < tests.size -> "Nib: \"${count(tests.size - ranged.size, "shot")} still to measure.\""
        tests.size < PLENTY -> "Nib: \"Good! Up to ${count(PLENTY - tests.size, "more shot")} would help.\""
        else -> "Nib: \"Plenty of shots. Nib is very proud.\""
    }
}

private fun count(n: Int, thing: String) = "$n $thing${if (n == 1) "" else "s"}"

private const val WIDE_ENOUGH_DEG = 4.0
private const val PLENTY = 9
