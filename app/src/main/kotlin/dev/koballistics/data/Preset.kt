package dev.koballistics.data

import dev.koballistics.core.Air
import dev.koballistics.core.Calibration
import dev.koballistics.core.FEET_PER_METRE
import dev.koballistics.core.RangedShot
import dev.koballistics.core.calibrate
import dev.koballistics.core.speedForMass
import org.json.JSONArray
import org.json.JSONObject

/** Speeds on the box are nearly always for this weight, whatever is fired afterwards. */
const val CHRONO_GRAMS = 0.20

/**
 * One shot fired to calibrate a preset, in the conditions of the moment.
 *
 * @param distanceM where it first landed, or null until that has been measured.
 */
data class TestShot(val pitchDeg: Double, val distanceM: Double?, val muzzleHeightM: Double, val air: Air)

/**
 * @param speedMps muzzle speed, as measured.
 * @param measuredWithChronoBb true when [speedMps] was measured with a 0.20 g BB, and not with [bbMassGrams].
 * @param hop lift from hop-up as a share of the BB's weight; see [dev.koballistics.core.Shot].
 * @param tests shots fired to calibrate it.
 * @param calibration what [tests] amount to, used in place of [hop] and the drag factor in Settings.
 */
data class Preset(
    val id: Long,
    val name: String,
    val speedMps: Double,
    val bbMassGrams: Double,
    val measuredWithChronoBb: Boolean = true,
    val hop: Double = 1.0,
    val tests: List<TestShot> = emptyList(),
    val calibration: Calibration? = null,
) {
    /** Muzzle speed with the BB this replica fires. */
    val firedSpeedMps
        get() = if (measuredWithChronoBb) speedForMass(speedMps, CHRONO_GRAMS, bbMassGrams) else speedMps

    /** Works [calibration] out afresh. Takes a moment. */
    fun calibrated() = copy(
        calibration = calibrate(
            tests.mapNotNull { t -> t.distanceM?.let { RangedShot(t.pitchDeg, it, t.muzzleHeightM, t.air) } },
            bbMassGrams, firedSpeedMps,
        ),
    )

    /** Test shots only speak for the speed and BB they were fired with. */
    fun firesLike(other: Preset) = firedSpeedMps == other.firedSpeedMps && bbMassGrams == other.bbMassGrams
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
            .put("tests", JSONArray(it.tests.map { t -> t.toJson() }))
            .putOpt("calibration", it.calibration?.let { c ->
                JSONObject().put("hop", c.hop).put("drag", c.dragFactor).put("miss_m", c.missM)
            })
    },
).toString()

fun presetsFromJson(json: String): List<Preset> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        Preset(
            o.getLong("id"), o.getString("name"), o.getDouble("speed_mps"), o.getDouble("bb_g"),
            o.getBoolean("chrono_bb"), o.getDouble("hop"),
            // Presets saved before version 0.2 have neither of these.
            o.optJSONArray("tests")?.let { a -> List(a.length()) { testShot(a.getJSONObject(it)) } }.orEmpty(),
            o.optJSONObject("calibration")?.let { Calibration(it.getDouble("hop"), it.getDouble("drag"), it.getDouble("miss_m")) },
        )
    }
}

private fun TestShot.toJson() = JSONObject()
    .put("pitch", pitchDeg).putOpt("distance_m", distanceM).put("height_m", muzzleHeightM)
    .put("temperature_c", air.temperatureC).put("altitude_m", air.altitudeM)

private fun testShot(o: JSONObject) = TestShot(
    o.getDouble("pitch"), if (o.has("distance_m")) o.getDouble("distance_m") else null, o.getDouble("height_m"),
    Air(o.getDouble("temperature_c"), o.getDouble("altitude_m")),
)
