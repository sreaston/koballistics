package dev.koballistics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.koballistics.core.LatLon
import dev.koballistics.data.Area
import dev.koballistics.data.Field
import dev.koballistics.net.AerialLayer
import dev.koballistics.net.pictures
import kotlin.math.ceil

/** Shown beneath the map while choosing which square of it to keep. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FieldBar(area: Area?, goTo: (LatLon) -> Unit, download: (Field) -> Unit, cancel: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp),
) {
    var name by rememberSaveable { mutableStateOf("") }

    Text("Fit your field into the box", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    GoTo(goTo)
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Field name") }, singleLine = true)

    val detailed = area?.tileCount(AerialLayer.ZOOM) ?: 0
    val small = detailed in 1..MOST_PICTURES
    if (small) {
        val total = area!!.pictures().size
        Note("$total pictures, about ${ceil(detailed * 0.25).toInt()} MB. Takes ${minutes(detailed)} on a good connection.")
    } else {
        Note("That is too much to download. Zoom in.", MaterialTheme.colorScheme.error)
    }
    FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TermButton("Cancel", cancel)
        TermButton(
            "Download", { download(Field(System.currentTimeMillis(), name.trim(), area!!)) },
            enabled = small && name.isNotBlank(), loud = true,
        )
    }
}

/** For finding a field from afar. */
@Composable
internal fun GoTo(goTo: (LatLon) -> Unit) {
    var place by rememberSaveable { mutableStateOf("") }
    val found = parsePlace(place)
    val go = { found?.let(goTo) ?: Unit }
    OutlinedTextField(
        place, { place = it }, Modifier.fillMaxWidth(),
        label = { Text("Go to latitude, longitude") },
        isError = place.isNotBlank() && found == null,
        trailingIcon = { TermButton("Go", go, enabled = found != null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { go() }),
    )
}

/** At two at a time and some ten seconds each. */
private fun minutes(pictures: Long) = ceil(pictures * 5 / 60.0).toInt().let { if (it <= 1) "about a minute" else "about $it minutes" }

/** Reads "47.6205, -122.3493", as map websites copy it. */
internal fun parsePlace(text: String): LatLon? {
    val (lat, lon) = Regex("""^\s*(-?\d+(?:\.\d+)?)°?\s*[, ]\s*(-?\d+(?:\.\d+)?)°?\s*$""").find(text)?.destructured ?: return null
    return LatLon(lat.toDouble(), lon.toDouble()).takeIf { it.lat in -85.0..85.0 && it.lon in -180.0..180.0 }
}

private const val MOST_PICTURES = 49
