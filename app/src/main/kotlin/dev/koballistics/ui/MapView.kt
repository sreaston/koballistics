package dev.koballistics.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.koballistics.core.Aim
import dev.koballistics.core.LatLon
import dev.koballistics.core.MapPoint
import dev.koballistics.core.Solution
import dev.koballistics.core.toMap
import dev.koballistics.core.worldWidthM
import dev.koballistics.data.Area
import dev.koballistics.data.MapStyle
import dev.koballistics.data.Overlay
import dev.koballistics.net.AerialLayer
import dev.koballistics.net.Maps
import dev.koballistics.net.Tile
import dev.koballistics.net.Tiles
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the map is looking at. */
class MapCamera(zoom: Double = 18.0, centre: MapPoint? = null) {
    var zoom by mutableDoubleStateOf(zoom)
        private set

    /** Null while following the shooter. */
    var centre by mutableStateOf(centre)
        private set

    fun follow() {
        centre = null
    }

    fun zoomBy(steps: Double) {
        zoom = (zoom + steps).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    /** Moves so that the map slides along with a finger. Distances are in world-widths. */
    fun moveTo(point: MapPoint) {
        centre = MapPoint(point.x.mod(1.0), point.y.coerceIn(0.0, 1.0))
    }

    /** The shorter side of the map on screen, in dp. */
    var viewDp by mutableDoubleStateOf(0.0)

    /** The square in the middle of the map, as drawn by [MapView] when framing; null when not yet on screen. */
    val framed: Area?
        get() = centre?.takeIf { viewDp > 0 }?.let { Area(it, viewDp * FRAME_SHARE / 2 / (TILE_DP * 2.0.pow(zoom))) }

    /** Lets go of the shooter, to look for a field near [place] or, failing that, across the whole country. */
    fun startFraming(place: LatLon?) = lookAt((place ?: LatLon(39.0, -96.0)).toMap(), if (place != null) 15.5 else 4.0)

    fun lookAt(point: MapPoint, zoom: Double) {
        moveTo(point)
        this.zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun show(area: Area) = lookAt(area.centre, log2(FRAME_SHARE * 400 / 2 / TILE_DP / area.half))

    companion object {
        /** How much of the map's shorter side the frame takes up. */
        const val FRAME_SHARE = 0.85

        /** Tiles are drawn this wide, so that names on the map stay a readable size. */
        const val TILE_DP = 256.0
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 21.0
        val Saver = listSaver<MapCamera, Double>(
            { listOfNotNull(it.zoom, it.centre?.x, it.centre?.y) },
            { MapCamera(it[0], if (it.size == 3) MapPoint(it[1], it[2]) else null) },
        )
    }
}

/**
 * The map, north up, with the shooter, the line of flight and the circle where the BB should land.
 *
 * @param me null while unknown, when [camera] must have a centre of its own.
 * @param overlays laid over the map if shown and placed, using [pictures] by their ids.
 * @param matching draws a cross in the middle, and the spots of [overlays] matched so far.
 * @param framing draws the box that [MapCamera.framed] tells of.
 */
@Composable
fun MapView(
    me: LatLon?, aim: Aim?, solution: Solution?, camera: MapCamera, maps: Maps, style: MapStyle, description: String,
    modifier: Modifier = Modifier, framing: Boolean = false, overlays: List<Overlay> = emptyList(),
    pictures: Map<Long, ImageBitmap> = emptyMap(), matching: Boolean = false,
) {
    val colours = MaterialTheme.colorScheme
    val filter = remember(colours) { mapFilter(colours) }
    val density = LocalDensity.current
    var size by remember { mutableStateOf(IntSize.Zero) }

    val here = me?.toMap()
    val centre = camera.centre ?: here ?: return
    val worldPx = with(density) { MapCamera.TILE_DP.dp.toPx() } * 2.0.pow(camera.zoom)
    fun layer(tiles: Tiles, zoom: Int, filter: ColorFilter?) = Layer(tiles, tilesIn(size, centre, worldPx, zoom), filter)
    val zoom = camera.zoom.roundToInt()
    val layers = when (style) {
        MapStyle.Street -> listOf(layer(maps.street, zoom.coerceAtMost(Tiles.STREET_ZOOM), filter))
        // Photographs keep their own colours: green and brown are what tell woods from fields.
        MapStyle.Aerial -> listOfNotNull(
            layer(maps.base, zoom.coerceAtMost(AerialLayer.ZOOM), null),
            // Only from close up: a wide view would need thousands.
            if (camera.zoom >= AerialLayer.ZOOM) layer(maps.detail, AerialLayer.ZOOM, null) else null,
        )
    }
    layers.forEach { key(it.tiles) { LaunchedEffect(it.visible) { it.tiles.load(it.visible) } } }

    val latestHere by rememberUpdatedState(here)
    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged {
                size = it
                camera.viewDp = with(density) { minOf(it.width, it.height).toDp().value.toDouble() }
            }
            .semantics { contentDescription = description }
            .pointerInput(camera) {
                awaitEachGesture {
                    awaitFirstDown()
                    var slid = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val pan = event.calculatePan()
                        val before = MapCamera.TILE_DP.dp.toPx() * 2.0.pow(camera.zoom)
                        val grip = event.calculateCentroid(useCurrent = false)
                        if (fingers > 1) camera.zoomBy(log2(event.calculateZoom().toDouble()))
                        slid += pan
                        val free = camera.centre != null
                        // A pinch keeps following the shooter; one finger pulls the map away.
                        if (free || (fingers == 1 && slid.getDistance() > viewConfiguration.touchSlop)) {
                            val from = camera.centre ?: latestHere ?: continue
                            val after = MapCamera.TILE_DP.dp.toPx() * 2.0.pow(camera.zoom)
                            // Keep whatever is under the fingers under them.
                            val arm = if (fingers > 1) grip - Offset(this.size.width / 2f, this.size.height / 2f) else Offset.Zero
                            camera.moveTo(
                                MapPoint(
                                    from.x + arm.x / before - (arm.x + pan.x) / after,
                                    from.y + arm.y / before - (arm.y + pan.y) / after,
                                ),
                            )
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        fun onScreen(p: MapPoint) = Offset(
            (center.x + (p.x - centre.x) * worldPx).toFloat(), (center.y + (p.y - centre.y) * worldPx).toFloat(),
        )
        for (layer in layers) {
            layer.tiles.arrivals // Draw again as each tile arrives.
            for (tile in layer.visible) {
                val span = 2.0.pow(tile.zoom)
                val corner = onScreen(MapPoint(tile.x / span, tile.y / span))
                val far = onScreen(MapPoint((tile.x + 1) / span, (tile.y + 1) / span))
                drawTile(layer.tiles, tile, corner, far, layer.filter)
            }
        }

        for (overlay in overlays) {
            val image = pictures[overlay.id]
            val placement = overlay.placement
            if (image == null || placement == null || !overlay.shown) continue
            val corner = onScreen(placement.toMap(0.0, 0.0))
            val right = onScreen(placement.toMap(overlay.width.toDouble(), 0.0)) - corner
            val down = onScreen(placement.toMap(0.0, overlay.height.toDouble())) - corner
            withTransform({
                transform(
                    Matrix().apply {
                        this[0, 0] = right.x / image.width
                        this[0, 1] = right.y / image.width
                        this[1, 0] = down.x / image.height
                        this[1, 1] = down.y / image.height
                        this[3, 0] = corner.x
                        this[3, 1] = corner.y
                    },
                )
            }) {
                drawImage(
                    image, IntOffset.Zero, IntSize(image.width, image.height), alpha = if (overlay.faint) 0.55f else 1f,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
        if (matching) {
            overlays.flatMap { it.pins }.forEach { drawPin(onScreen(it.place), colours) }
            drawCross(colours)
        }

        if (framing) {
            val side = (this.size.minDimension * MapCamera.FRAME_SHARE).toFloat()
            val corner = Offset(center.x - side / 2, center.y - side / 2)
            drawRect(colours.background, corner, Size(side, side), style = Stroke(6.dp.toPx()))
            drawRect(colours.primary, corner, Size(side, side), style = Stroke(2.dp.toPx()))
        }
        if (me == null || here == null) return@Canvas
        val pixelsPerMetre = worldPx / me.worldWidthM()
        val mine = onScreen(here)
        if (solution != null) {
            val path = Path()
            solution.flight.path.forEachIndexed { i, spot ->
                val at = onScreen(me.offset(spot).toMap())
                if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
            }
            drawPath(path, colours.background, style = Stroke(6.dp.toPx()))
            drawPath(path, colours.primary, style = Stroke(2.dp.toPx(), pathEffect = dashed(6.dp.toPx())))

            val landing = onScreen(me.offset(solution.flight.landing).toMap())
            val radius = (solution.radiusM * pixelsPerMetre).toFloat().coerceAtLeast(8.dp.toPx())
            drawCircle(colours.tertiary.copy(alpha = 0.25f), radius, landing)
            drawCircle(colours.background, radius, landing, style = Stroke(6.dp.toPx()))
            drawCircle(colours.tertiary, radius, landing, style = Stroke(3.dp.toPx()))
            drawCircle(colours.background, 5.dp.toPx(), landing)
            drawCircle(colours.tertiary, 3.dp.toPx(), landing)
        }
        drawShooter(mine, aim, colours)
    }
}

private class Layer(val tiles: Tiles, val visible: List<Tile>, val filter: ColorFilter?)

/** An arrowhead along the barrel, or a dot while the heading is unknown. */
private fun DrawScope.drawShooter(at: Offset, aim: Aim?, colours: ColorScheme) {
    if (aim == null) {
        drawCircle(colours.background, 10.dp.toPx(), at)
        drawCircle(colours.primary, 7.dp.toPx(), at)
        return
    }
    fun corner(turn: Double, reach: Float): Offset {
        val angle = (aim.headingDeg + turn) * PI / 180
        return Offset(at.x + (reach * sin(angle)).toFloat(), at.y - (reach * cos(angle)).toFloat())
    }
    val arrow = Path().apply {
        listOf(
            corner(0.0, 15.dp.toPx()), corner(140.0, 13.dp.toPx()), corner(180.0, 6.dp.toPx()), corner(220.0, 13.dp.toPx()),
        ).forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }
    drawPath(arrow, colours.background, style = Stroke(6.dp.toPx()))
    drawPath(arrow, colours.primary)
}

/** Draws [tile], or while it is on its way, that part of the nearest larger one already held. */
private fun DrawScope.drawTile(tiles: Tiles, tile: Tile, corner: Offset, far: Offset, filter: ColorFilter?) {
    var from = tile
    var parts = 1
    var image = tiles[from]
    while (image == null && parts < 8 && from.zoom > 0) {
        from = from.parent
        parts *= 2
        image = tiles[from]
    }
    if (image == null) return
    val width = image.width / parts
    val height = image.height / parts
    // Rounding both corners alike leaves no seams.
    val start = IntOffset(corner.x.roundToInt(), corner.y.roundToInt())
    val end = IntOffset(far.x.roundToInt(), far.y.roundToInt())
    drawImage(
        image,
        IntOffset((tile.x - from.x * parts) * width, (tile.y - from.y * parts) * height), IntSize(width, height),
        start, IntSize(end.x - start.x, end.y - start.y),
        colorFilter = filter, filterQuality = FilterQuality.Medium,
    )
}

internal fun tilesIn(size: IntSize, centre: MapPoint, worldPx: Double, zoom: Int): List<Tile> {
    if (size == IntSize.Zero) return emptyList()
    val span = 1 shl zoom
    fun range(middle: Double, length: Int): IntRange {
        val half = length / 2 / worldPx
        return floor((middle - half) * span).toInt()..floor((middle + half) * span).toInt()
    }
    return range(centre.y, size.height).filter { it in 0 until span }.flatMap { y ->
        range(centre.x, size.width).filter { it in 0 until span }.map { x -> Tile(zoom, x, y) }
    }
}

/**
 * Redraws the map in the theme's two colours: its paper becomes the background, and the darker the ink, the
 * nearer it comes to the text colour. The map is mostly pale, so contrast is raised as well.
 */
private fun mapFilter(colours: ColorScheme): ColorFilter {
    val paper = colours.background
    val ink = colours.onBackground
    val contrast = if (paper.luminance() < 0.5f) 1.6f else 1.3f
    // Output = paper + (1 - brightness) * contrast * (ink - paper), with colours running from 0 to 255.
    fun row(paper: Float, ink: Float): FloatArray {
        val k = contrast * (ink - paper)
        return floatArrayOf(-0.299f * k, -0.587f * k, -0.114f * k, 0f, (paper + k) * 255)
    }
    return ColorFilter.colorMatrix(
        ColorMatrix(
            row(paper.red, ink.red) + row(paper.green, ink.green) + row(paper.blue, ink.blue) +
                floatArrayOf(0f, 0f, 0f, 1f, 0f),
        ),
    )
}
