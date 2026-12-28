package dev.koballistics.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.koballistics.UiState
import dev.koballistics.core.Pin
import dev.koballistics.core.toMap
import dev.koballistics.data.MapStyle
import dev.koballistics.data.Overlay
import dev.koballistics.net.Maps
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the picture pane is looking at: the pixel in its middle, and how many times larger than a snug fit. */
class PictureCamera(x: Double, y: Double, zoom: Double = 1.0) {
    var x by mutableDoubleStateOf(x)
    var y by mutableDoubleStateOf(y)
    var zoom by mutableDoubleStateOf(zoom)

    companion object {
        val Saver = listSaver<PictureCamera, Double>({ listOf(it.x, it.y, it.zoom) }, { PictureCamera(it[0], it[1], it[2]) })
    }
}

/** Lays [overlay] on the map, by matching spots in the picture above with the same spots on the map below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceScreen(
    state: UiState, overlay: Overlay, image: ImageBitmap?, camera: MapCamera, maps: Maps, actions: Actions, back: () -> Unit,
) = Column(Modifier.fillMaxSize().imePadding()) {
    val picture = rememberSaveable(overlay.id, saver = PictureCamera.Saver) { PictureCamera(overlay.width / 2.0, overlay.height / 2.0) }
    val style = state.settings.mapStyle

    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        if (image == null) Note("Opening the picture…") else PicturePane(overlay, image, picture)
    }
    Dashes()
    Box(Modifier.weight(1f).fillMaxWidth()) {
        MapView(
            state.fix?.place, null, null, camera, maps, style, "Map to match", Modifier.fillMaxSize(),
            overlays = listOf(overlay.copy(shown = true, faint = true)), pictures = state.overlays.pictures, matching = true,
        )
        MapStyleButton(state.settings, actions, Modifier.align(Alignment.TopEnd))
        ZoomButtons(camera, Modifier.align(Alignment.CenterEnd)) {
            if (state.fix != null && camera.centre != null) TermButton("Me", camera::follow, it, description = "Go to me")
        }
        Credit(style, Modifier.align(Alignment.BottomEnd))
    }
    Dashes()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
        if (overlay.pins.isEmpty()) GoTo { camera.lookAt(it.toMap(), 17.0) }
        PlacingAdvice(overlay, state)
        FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TermButton(
                "Undo", { actions.saveOverlay(overlay.copy(pins = overlay.pins.dropLast(1))) },
                enabled = overlay.pins.isNotEmpty(), description = "Undo the last match",
            )
            TermButton(
                "Match",
                {
                    val place = camera.centre ?: state.fix?.place?.toMap()
                    if (place != null) actions.saveOverlay(overlay.copy(pins = overlay.pins + Pin(picture.x, picture.y, place)))
                },
                enabled = image != null, loud = overlay.placement == null,
            )
            TermButton("Done", back, loud = overlay.placement != null)
        }
    }
}

@Composable
private fun PlacingAdvice(overlay: Overlay, state: UiState) {
    val settings = state.settings
    val count = overlay.pins.size
    val placement = overlay.placement
    val miss = placement?.missM(overlay.pins) ?: 0.0
    val (text, wrong) = when {
        count == 0 -> "Put the same spot under both crosses, such as the corner of a building. Then press Match." to false
        count == 1 -> "Now do the same with a spot far from the first." to false
        placement == null -> "Those are the same spot. Undo, and choose one farther away." to true
        count == 2 -> "Placed. Check that the two maps line up. Another match or two makes it surer." to false
        miss > POOR_MATCH_M -> ("The matches disagree by about ${settings.distance(miss).fixed(0)} ${settings.distanceUnit}. " +
            "Undo any that was off, or the picture may not be to scale.") to true
        else -> "$count matches, agreeing to about ${settings.distance(miss).fixed(0)} ${settings.distanceUnit}." to false
    }
    Text(
        text, style = MaterialTheme.typography.bodyMedium,
        color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
    )
}

/** Matches that disagree by more than this suggest a slip, or a map that was not drawn to scale. */
private const val POOR_MATCH_M = 8

@Composable
private fun PicturePane(overlay: Overlay, image: ImageBitmap, camera: PictureCamera) {
    val colours = MaterialTheme.colorScheme
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun scale() = min(size.width / overlay.width.toDouble(), size.height / overlay.height.toDouble()) * camera.zoom
    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            .semantics { contentDescription = "Picture to match" }
            .pointerInput(overlay.id) {
                detectTransformGestures { grip, pan, zoom, _ ->
                    val before = scale()
                    camera.zoom = (camera.zoom * zoom).coerceIn(1.0, 20.0)
                    val after = scale()
                    // Keep whatever is under the fingers under them.
                    val armX = grip.x - size.width / 2.0
                    val armY = grip.y - size.height / 2.0
                    camera.x = (camera.x + armX / before - (armX + pan.x) / after).coerceIn(0.0, overlay.width.toDouble())
                    camera.y = (camera.y + armY / before - (armY + pan.y) / after).coerceIn(0.0, overlay.height.toDouble())
                }
            },
    ) {
        val scale = scale()
        fun onScreen(x: Double, y: Double) =
            Offset((center.x + (x - camera.x) * scale).toFloat(), (center.y + (y - camera.y) * scale).toFloat())
        val corner = onScreen(0.0, 0.0)
        drawImage(
            image, IntOffset.Zero, IntSize(image.width, image.height),
            IntOffset(corner.x.roundToInt(), corner.y.roundToInt()),
            IntSize(max(1, (overlay.width * scale).roundToInt()), max(1, (overlay.height * scale).roundToInt())),
            filterQuality = FilterQuality.Medium,
        )
        overlay.pins.forEach { drawPin(onScreen(it.x, it.y), colours) }
        drawCross(colours)
    }
}

/** A spot already matched. */
internal fun DrawScope.drawPin(at: Offset, colours: ColorScheme) {
    drawCircle(colours.background, 7.dp.toPx(), at)
    drawCircle(colours.tertiary, 5.dp.toPx(), at)
}

/** Open in the middle, so as not to hide what it points at. */
internal fun DrawScope.drawCross(colours: ColorScheme) {
    for ((colour, width) in listOf(colours.background to 5.dp, colours.primary to 2.dp)) {
        for ((x, y) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
            val arm = Offset(x, y)
            drawLine(colour, center + arm * 5.dp.toPx(), center + arm * 24.dp.toPx(), width.toPx())
        }
    }
}
