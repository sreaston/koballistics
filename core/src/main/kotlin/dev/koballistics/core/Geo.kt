package dev.koballistics.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

private const val EARTH_CIRCUMFERENCE_M = 2 * PI * 6_378_137.0

data class LatLon(val lat: Double, val lon: Double) {
    /** The point [spot] away. Flat-earth arithmetic, which is exact enough for a BB. */
    fun offset(spot: Spot) = LatLon(
        lat + spot.northM / EARTH_CIRCUMFERENCE_M * 360,
        lon + spot.eastM / (EARTH_CIRCUMFERENCE_M * cos(radians(lat))) * 360,
    )
}

/** A place on the square web map, where the whole world runs from 0 to 1 each way and y points south. */
data class MapPoint(val x: Double, val y: Double) {
    fun toLatLon() = LatLon(degrees(atan(sinh(PI * (1 - 2 * y)))), x * 360 - 180)
}

fun LatLon.toMap(): MapPoint {
    val phi = radians(lat.coerceIn(-85.05, 85.05))
    return MapPoint((lon + 180) / 360, (1 - ln(tan(phi) + 1 / cos(phi)) / PI) / 2)
}

/** How many metres one world-width of the map covers at this latitude. */
fun LatLon.worldWidthM() = EARTH_CIRCUMFERENCE_M * cos(radians(lat))

/** Which way the barrel points, in degrees: up from level, and clockwise from north. */
data class Aim(val pitchDeg: Double, val headingDeg: Double) {
    companion object {
        /** From a direction in the world, as east, north and up. */
        fun of(east: Double, north: Double, up: Double) =
            Aim(degrees(asin(up.coerceIn(-1.0, 1.0))), wrapHeading(degrees(atan2(east, north))))
    }
}

/** Into 0 up to, but not including, 360. */
fun wrapHeading(degrees: Double) = degrees.mod(360.0)

private val POINTS = listOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
)

fun compassPoint(degrees: Double) = POINTS[(wrapHeading(degrees) / 22.5 + 0.5).toInt() % 16]

/** Degrees for a compass point such as "NNW", or null if it is not one. */
fun compassDegrees(point: String): Double? = POINTS.indexOf(point).takeIf { it >= 0 }?.let { it * 22.5 }
