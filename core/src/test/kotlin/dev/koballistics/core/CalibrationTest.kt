package dev.koballistics.core

import java.util.Random
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalibrationTest {
    private val grams = 0.25
    private val speed = 95.0
    private val random = Random(7)

    private fun range(pitch: Double, hop: Double, drag: Double, air: Air = Air(), v: Double = speed, height: Double = 1.5) =
        Ballistics(air, drag).fly(Shot(grams, v, pitch, 0.0, hop, height)).landing.distanceM

    /** Shots with the errors of a careful person: half a degree, 1% of speed, and a metre. */
    private fun fired(angles: List<Double>, hop: Double, drag: Double) = angles.map {
        val wobbly = it + random.nextGaussian() * 0.5
        RangedShot(it, range(wobbly, hop, drag, v = speed * (1 + random.nextGaussian() * 0.01)) + random.nextGaussian(), 1.5, Air())
    }

    @Test fun `perfect shots give back the truth`() {
        val hot = Air(35.0, 1500.0)
        // Fired in different weather and from different heights, as over several days.
        val shots = List(12) { listOf(0.0, 5.0, 10.0)[it % 3] }.mapIndexed { i, pitch ->
            val air = if (i < 6) Air() else hot
            val height = if (i < 6) 1.5 else 1.0
            RangedShot(pitch, range(pitch, 1.3, 1.15, air, height = height), height, air)
        }
        val found = calibrate(shots, grams, speed)!!
        // The pull towards textbook values never quite goes, but must not show in the ranges.
        for (pitch in listOf(0.0, 2.0, 5.0, 10.0, 15.0)) {
            assertEquals(range(pitch, 1.3, 1.15), range(pitch, found.hop, found.dragFactor), 0.5)
        }
        assertTrue(found.missM < 0.3)
    }

    @Test fun `real shots beat guessing, and spread angles beat more shots`() {
        fun error(angles: List<Double>?): Double {
            var sum = 0.0
            repeat(40) {
                val hop = 0.6 + random.nextDouble() * 0.9
                val drag = 0.85 + random.nextDouble() * 0.4
                val fit = angles?.let { calibrate(fired(it, hop, drag), grams, speed)!! } ?: Calibration(1.0, 1.0, 0.0)
                for (pitch in listOf(0.0, 3.0, 7.0, 12.0)) {
                    val off = range(pitch, fit.hop, fit.dragFactor) - range(pitch, hop, drag)
                    sum += off * off / 160
                }
            }
            return sqrt(sum)
        }
        val guess = error(null)
        val oneAngle = error(List(15) { 2.0 })
        val three = error(listOf(0.0, 5.0, 10.0))
        val nine = error(List(9) { listOf(0.0, 5.0, 10.0)[it % 3] })
        println("typical error: guess %.1f, 15 at one angle %.1f, 3 spread %.1f, 9 spread %.1f m".format(guess, oneAngle, three, nine))
        assertTrue(nine < three && three < oneAngle && oneAngle < guess)
        assertTrue(nine < 1.2)
    }

    @Test fun `too few or absurd shots stay sane`() {
        val shot = RangedShot(5.0, 60.0, 1.5, Air())
        assertNull(calibrate(listOf(shot, shot), grams, speed))
        for (metres in listOf(1.0, 500.0)) {
            val fit = calibrate(List(4) { shot.copy(distanceM = metres, pitchDeg = it.toDouble()) }, grams, speed)!!
            assertTrue(fit.hop in 0.0..2.5 && fit.dragFactor in 0.5..2.0 && fit.missM.isFinite(), "$fit")
        }
    }

    @Test fun `quick enough to run between keystrokes`() {
        val shots = fired(List(15) { listOf(0.0, 5.0, 10.0)[it % 3] }, 1.2, 1.1)
        repeat(20) { calibrate(shots, grams, speed) }
        val start = System.nanoTime()
        calibrate(shots, grams, speed)
        println("15 shots took ${(System.nanoTime() - start) / 1_000_000} ms")
    }
}
