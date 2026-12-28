package dev.koballistics.core

import kotlin.math.abs
import kotlin.math.sqrt

/** A shot whose landing point was measured, and the conditions it was fired in. */
data class RangedShot(val pitchDeg: Double, val distanceM: Double, val muzzleHeightM: Double, val air: Air)

/** @param missM how far the ranged shots typically land from where this predicts. */
data class Calibration(val hop: Double, val dragFactor: Double, val missM: Double)

/** Fewer ranged shots than this say too little to be used. */
const val MIN_RANGED_SHOTS = 3

/**
 * Finds the hop-up lift and drag that best explain where [shots] landed, or null if there are too few.
 *
 * Least squares, with each shot trusted less the more its angle magnifies a wobble in aim. Both numbers are
 * also drawn gently towards textbook values, which settles the matter when the angles are too alike to tell
 * lift from drag, and fades as good shots build up.
 */
fun calibrate(shots: List<RangedShot>, bbMassGrams: Double, speedMps: Double): Calibration? {
    if (shots.size < MIN_RANGED_SHOTS) return null

    fun range(shot: RangedShot, hop: Double, drag: Double, extraPitch: Double = 0.0) = Ballistics(shot.air, drag)
        .fly(Shot(bbMassGrams, speedMps, shot.pitchDeg + extraPitch, 0.0, hop, shot.muzzleHeightM)).landing.northM

    var hop = HOP_GUESS
    var drag = DRAG_GUESS
    repeat(ROUNDS) {
        // One over the square of each shot's expected error.
        val trust = shots.map { shot ->
            val perDegree = range(shot, hop, drag, 0.5) - range(shot, hop, drag, -0.5)
            val byAim = AIM_ERROR_DEG * perDegree
            val bySpeed = SPEED_ERROR * range(shot, hop, drag)
            1 / (MEASURING_ERROR_M * MEASURING_ERROR_M + byAim * byAim + bySpeed * bySpeed)
        }

        fun cost(hop: Double, drag: Double) =
            shots.indices.sumOf { i -> trust[i] * (shots[i].distanceM - range(shots[i], hop, drag)).squared() } +
                ((hop - HOP_GUESS) / HOP_SPREAD).squared() + ((drag - DRAG_GUESS) / DRAG_SPREAD).squared()

        // Gauss-Newton, cutting short any step that would make matters worse.
        var best = cost(hop, drag)
        for (step in 0 until MAX_STEPS) {
            var hh = 1 / HOP_SPREAD.squared()
            var dd = 1 / DRAG_SPREAD.squared()
            var hd = 0.0
            var h = (HOP_GUESS - hop) * hh
            var d = (DRAG_GUESS - drag) * dd
            shots.forEachIndexed { i, shot ->
                val now = range(shot, hop, drag)
                val byHop = (range(shot, hop + NUDGE, drag) - now) / NUDGE
                val byDrag = (range(shot, hop, drag + NUDGE) - now) / NUDGE
                val miss = shot.distanceM - now
                hh += trust[i] * byHop * byHop
                dd += trust[i] * byDrag * byDrag
                hd += trust[i] * byHop * byDrag
                h += trust[i] * byHop * miss
                d += trust[i] * byDrag * miss
            }
            val determinant = hh * dd - hd * hd
            var hopStep = (h * dd - d * hd) / determinant
            var dragStep = (d * hh - h * hd) / determinant
            var moved = false
            for (attempt in 0 until 6) {
                val newHop = (hop + hopStep).coerceIn(HOP_LIMITS)
                val newDrag = (drag + dragStep).coerceIn(DRAG_LIMITS)
                val new = cost(newHop, newDrag)
                if (new < best) {
                    moved = abs(newHop - hop) + abs(newDrag - drag) > 1e-3
                    hop = newHop
                    drag = newDrag
                    best = new
                    break
                }
                hopStep /= 2
                dragStep /= 2
            }
            if (!moved) break
        }
    }
    val miss = sqrt(shots.sumOf { (it.distanceM - range(it, hop, drag)).squared() } / shots.size)
    return Calibration(hop, drag, miss)
}

private fun Double.squared() = this * this

// Where to start, and how far real replicas are likely to be from it.
private const val HOP_GUESS = 1.0
private const val HOP_SPREAD = 0.4
private const val DRAG_GUESS = 1.0
private const val DRAG_SPREAD = 0.2
private val HOP_LIMITS = 0.0..2.5
private val DRAG_LIMITS = 0.5..2.0

// Likely errors in a calibration shot.
private const val AIM_ERROR_DEG = 0.5
private const val SPEED_ERROR = 0.01
private const val MEASURING_ERROR_M = 1.0

private const val ROUNDS = 2
private const val MAX_STEPS = 8
private const val NUDGE = 0.01
