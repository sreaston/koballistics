package dev.koballistics.data

import dev.koballistics.core.FEET_PER_METRE
import dev.koballistics.core.speedForMass
import org.json.JSONArray
import org.json.JSONObject

/** Speeds on the box are nearly always for this weight, whatever is fired afterwards. */
const val CHRONO_GRAMS = 0.20

/**
 * @param speedMps muzzle speed, as measured.
 * @param measuredWithChronoBb true when [speedMps] was measured with a 0.20 g BB, and not with [bbMassGrams].
 * @param hop lift from hop-up as a share of the BB's weight; see [dev.koballistics.core.Shot].
 */
data class Preset(
    val id: Long,
    val name: String,
    val speedMps: Double,
    val bbMassGrams: Double,
    val measuredWithChronoBb: Boolean = true,
    val hop: Double = 1.0,
) {
    /** Muzzle speed with the BB this replica fires. */
    val firedSpeedMps
        get() = if (measuredWithChronoBb) speedForMass(speedMps, CHRONO_GRAMS, bbMassGrams) else speedMps
}

/** Typical figures to start from, meant to be edited. */
val STARTER_PRESETS = listOf(
    Preset(1, "Pistol", 300 / FEET_PER_METRE, 0.20),
    Preset(2, "Rifle", 350 / FEET_PER_METRE, 0.25),
    Preset(3, "DMR", 450 / FEET_PER_METRE, 0.32),
    Preset(4, "Sniper", 500 / FEET_PER_METRE, 0.40),
)

fun List<Preset>.toJson(): String = JSONArray(
    map {
        JSONObject()
            .put("id", it.id).put("name", it.name).put("speed_mps", it.speedMps).put("bb_g", it.bbMassGrams)
            .put("chrono_bb", it.measuredWithChronoBb).put("hop", it.hop)
    },
).toString()

fun presetsFromJson(json: String): List<Preset> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        Preset(
            o.getLong("id"), o.getString("name"), o.getDouble("speed_mps"), o.getDouble("bb_g"),
            o.getBoolean("chrono_bb"), o.getDouble("hop"),
        )
    }
}
