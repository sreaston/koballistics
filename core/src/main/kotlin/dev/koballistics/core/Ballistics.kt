package dev.koballistics.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

const val FEET_PER_METRE = 1 / 0.3048
const val MPH_PER_MPS = 3600 / 1609.344
private const val GRAVITY = 9.80665

data class Air(val temperatureC: Double = 15.0, val altitudeM: Double = 0.0) {
    private val kelvin = temperatureC + 273.15

    /** Dry air, with pressure from the standard barometric formula. */
    val densityKgM3 = 101_325.0 * exp(-altitudeM / 8_434.0) / (287.05 * kelvin)

    /** Sutherland's formula. */
    val viscosityPaS = 1.716e-5 * (kelvin / 273.15).pow(1.5) * (273.15 + 110.4) / (kelvin + 110.4)
}

/**
 * Steady wind, named for where it comes from.
 *
 * @param heightM where it was measured: weather stations do so 10 m up.
 */
data class Wind(val speedMps: Double, val fromDeg: Double, val heightM: Double = 10.0)

/**
 * @param hop lift from backspin as the BB leaves the barrel, as a share of its weight. At 1 it hangs
 *   level to begin with; at 0 there is no hop-up.
 * @param headingDeg clockwise from true north.
 */
data class Shot(
    val bbMassGrams: Double,
    val speedMps: Double,
    val pitchDeg: Double,
    val headingDeg: Double = 0.0,
    val hop: Double = 1.0,
    val muzzleHeightM: Double = 1.5,
)

/** Metres from the shooter. */
data class Spot(val eastM: Double, val northM: Double) {
    val distanceM get() = hypot(eastM, northM)
    fun distanceTo(other: Spot) = hypot(eastM - other.eastM, northM - other.northM)
}

/** @param path the ground beneath the BB on its way, from the shooter to [landing]. */
data class Flight(val landing: Spot, val timeS: Double, val speedMps: Double, val path: List<Spot>)

/** @param radiusM how far the BB might land from where it is expected to. */
data class Solution(val flight: Flight, val radiusM: Double)

/** The muzzle speed of a heavier or lighter BB leaving with the same energy. */
fun speedForMass(speedMps: Double, measuredWithGrams: Double, grams: Double) =
    speedMps * sqrt(measuredWithGrams / grams)

/**
 * Flies a smooth 6 mm BB over flat ground until it lands.
 *
 * Drag is Morrison's correlation for a smooth sphere, scaled by [dragFactor]. Lift from hop-up falls
 * off in step with airspeed; the spin itself is taken as constant, since it barely slows in a flight.
 */
class Ballistics(private val air: Air = Air(), private val dragFactor: Double = 1.0, wind: Wind? = null) {
    // The wind blows towards the opposite of where it comes from.
    private val windEast = -(wind?.speedMps ?: 0.0) * sin(radians(wind?.fromDeg ?: 0.0))
    private val windNorth = -(wind?.speedMps ?: 0.0) * cos(radians(wind?.fromDeg ?: 0.0))
    private val windHeightM = wind?.heightM ?: 10.0

    fun fly(shot: Shot): Flight {
        require(shot.bbMassGrams > 0 && shot.speedMps > 0) { "BB mass and speed must be positive" }
        val pitch = radians(shot.pitchDeg)
        val heading = radians(shot.headingDeg)
        val rightEast = cos(heading)
        val rightNorth = -sin(heading)
        val lift = shot.hop * GRAVITY / shot.speedMps
        val dragPerDensity = dragFactor * AREA_M2 / (2 * shot.bbMassGrams / 1000)

        fun slope(s: State): State {
            val gust = windAt(s.z)
            val u = s.vx - windEast * gust
            val v = s.vy - windNorth * gust
            val w = s.vz
            val speed = sqrt(u * u + v * v + w * w)
            val reynolds = air.densityKgM3 * speed * DIAMETER_M / air.viscosityPaS
            val drag = air.densityKgM3 * sphereDragCoefficient(reynolds) * dragPerDensity * speed
            // Backspin turns about the axis pointing right, so lift follows right × airspeed.
            return State(
                s.vx, s.vy, s.vz,
                -drag * u + lift * rightNorth * w,
                -drag * v - lift * rightEast * w,
                -drag * w + lift * (rightEast * v - rightNorth * u) - GRAVITY,
            )
        }

        var now = State(
            0.0, 0.0, shot.muzzleHeightM,
            shot.speedMps * cos(pitch) * sin(heading),
            shot.speedMps * cos(pitch) * cos(heading),
            shot.speedMps * sin(pitch),
        )
        val path = mutableListOf(Spot(0.0, 0.0))
        var steps = 0
        while (true) {
            // Fourth-order Runge-Kutta.
            val a = slope(now)
            val b = slope(now.plus(a, STEP_S / 2))
            val c = slope(now.plus(b, STEP_S / 2))
            val d = slope(now.plus(c, STEP_S))
            val next = now.plus(a, STEP_S / 6).plus(b, STEP_S / 3).plus(c, STEP_S / 3).plus(d, STEP_S / 6)
            if (next.z <= 0 || steps >= MAX_STEPS) {
                val part = if (next.z <= 0) now.z / (now.z - next.z) else 1.0
                val end = Spot(now.x + (next.x - now.x) * part, now.y + (next.y - now.y) * part)
                val speed = sqrt(next.vx * next.vx + next.vy * next.vy + next.vz * next.vz)
                return Flight(end, (steps + part) * STEP_S, speed, path + end)
            }
            now = next
            if (++steps % PATH_EVERY == 0) path += Spot(now.x, now.y)
        }
    }

    /**
     * The flight, with a radius covering the ways a real shot strays from it: 1° of pitch, 3° of
     * heading, or 3% of muzzle speed.
     */
    fun solve(shot: Shot): Solution {
        val flight = fly(shot)
        val strays = listOf(
            shot.copy(pitchDeg = shot.pitchDeg + 1), shot.copy(pitchDeg = shot.pitchDeg - 1),
            shot.copy(headingDeg = shot.headingDeg + 3),
            shot.copy(speedMps = shot.speedMps * 1.03), shot.copy(speedMps = shot.speedMps * 0.97),
        )
        val radius = strays.maxOf { fly(it).landing.distanceTo(flight.landing) }
        return Solution(flight, radius.coerceAtLeast(1.0))
    }

    /** Share of the measured wind felt at [heightM], by the usual one-seventh power law for open ground. */
    private fun windAt(heightM: Double) = (heightM.coerceAtLeast(0.0) / windHeightM).pow(1.0 / 7)

    private class State(
        val x: Double, val y: Double, val z: Double, val vx: Double, val vy: Double, val vz: Double,
    ) {
        fun plus(d: State, t: Double) =
            State(x + d.x * t, y + d.y * t, z + d.z * t, vx + d.vx * t, vy + d.vy * t, vz + d.vz * t)
    }

    companion object {
        /** "6 mm" BBs are made to 5.95 mm. */
        const val DIAMETER_M = 0.00595
        private const val AREA_M2 = PI * DIAMETER_M * DIAMETER_M / 4
        private const val STEP_S = 0.01
        private const val MAX_STEPS = 6_000
        private const val PATH_EVERY = 10

        /** Smooth-sphere correlation from F. A. Morrison, valid for Reynolds numbers up to 1e6. */
        fun sphereDragCoefficient(reynolds: Double): Double {
            val re = reynolds.coerceAtLeast(1.0) // Still air: drag vanishes anyway, but must not divide by zero.
            val a = re / 5.0
            val b = re / 2.63e5
            val c = re / 1e6
            return 24 / re +
                2.6 * a / (1 + a.pow(1.52)) +
                0.411 * b.pow(-7.94) / (1 + b.pow(-8.0)) +
                0.25 * c / (1 + c)
        }
    }
}

internal fun radians(degrees: Double) = degrees * PI / 180
internal fun degrees(radians: Double) = radians * 180 / PI
