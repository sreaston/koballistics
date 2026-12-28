package dev.koballistics.core

import kotlin.math.hypot
import kotlin.math.sqrt

/** The same spot on a picture, in pixels from its top left, and on the map. */
data class Pin(val x: Double, val y: Double, val place: MapPoint)

/** Lays a picture on the map: turned, scaled and moved, but never stretched or skewed. */
class Placement private constructor(
    private val from: Pin, private val along: Double, private val across: Double,
) {
    fun toMap(x: Double, y: Double): MapPoint {
        val dx = x - from.x
        val dy = y - from.y
        return MapPoint(from.place.x + along * dx - across * dy, from.place.y + across * dx + along * dy)
    }

    /** How far [pins] typically are from where this puts them. */
    fun missM(pins: List<Pin>): Double {
        val metres = from.place.toLatLon().worldWidthM()
        return sqrt(pins.sumOf { pin ->
            val at = toMap(pin.x, pin.y)
            val off = hypot(at.x - pin.place.x, at.y - pin.place.y) * metres
            off * off
        } / pins.size)
    }

    companion object {
        /** The placement that best suits all of [pins], or null while there are not two apart from each other. */
        fun of(pins: List<Pin>): Placement? {
            if (pins.size < 2) return null
            val middle = Pin(
                pins.map { it.x }.average(), pins.map { it.y }.average(),
                MapPoint(pins.map { it.place.x }.average(), pins.map { it.place.y }.average()),
            )
            var along = 0.0
            var across = 0.0
            var spread = 0.0
            for (pin in pins) {
                val x = pin.x - middle.x
                val y = pin.y - middle.y
                val east = pin.place.x - middle.place.x
                val south = pin.place.y - middle.place.y
                along += x * east + y * south
                across += x * south - y * east
                spread += x * x + y * y
            }
            // Pins all on one spot, in the picture or on the map, say nothing of size or turn.
            if (spread < 1 || hypot(along, across) == 0.0) return null
            return Placement(middle, along / spread, across / spread)
        }
    }
}
