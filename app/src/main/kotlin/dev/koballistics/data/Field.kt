package dev.koballistics.data

import dev.koballistics.core.MapPoint
import dev.koballistics.net.Tile
import kotlin.math.floor
import org.json.JSONArray
import org.json.JSONObject

/** A square of the map, reaching [half] a world-width from [centre] each way. */
data class Area(val centre: MapPoint, val half: Double) {
    fun tiles(zoom: Int): List<Tile> =
        range(centre.y, zoom).flatMap { y -> range(centre.x, zoom).map { x -> Tile(zoom, x, y) } }

    /** Without listing them, since a view of a whole country holds millions. */
    fun tileCount(zoom: Int): Long {
        fun IntRange.size() = (last - first + 1).toLong()
        return range(centre.x, zoom).size() * range(centre.y, zoom).size()
    }

    private fun range(middle: Double, zoom: Int): IntRange {
        val span = 1 shl zoom
        return floor((middle - half) * span).toInt().coerceAtLeast(0)..floor((middle + half) * span).toInt().coerceAtMost(span - 1)
    }
}

/** A place whose aerial map is kept on the phone. */
data class Field(val id: Long, val name: String, val area: Area)

fun List<Field>.toJson(): String = JSONArray(
    map {
        JSONObject().put("id", it.id).put("name", it.name)
            .put("x", it.area.centre.x).put("y", it.area.centre.y).put("half", it.area.half)
    },
).toString()

fun fieldsFromJson(json: String): List<Field> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        Field(o.getLong("id"), o.getString("name"), Area(MapPoint(o.getDouble("x"), o.getDouble("y")), o.getDouble("half")))
    }
}
