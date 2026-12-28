package dev.koballistics.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlacementTest {
    private val corner = LatLon(40.05, -83.6)

    /** A picture at a quarter of a metre a pixel, turned [turn] degrees clockwise, with its top left at [corner]. */
    private fun truth(x: Double, y: Double, turn: Double = 30.0): MapPoint {
        val a = turn * PI / 180
        val east = 0.25 * (x * cos(a) - y * sin(a))
        val south = 0.25 * (x * sin(a) + y * cos(a))
        return corner.offset(Spot(east, -south)).toMap()
    }

    private fun pin(x: Double, y: Double) = Pin(x, y, truth(x, y))

    private fun metresApart(a: MapPoint, b: MapPoint) =
        kotlin.math.hypot(a.x - b.x, a.y - b.y) * corner.worldWidthM()

    @Test fun `two pins fix the size, turn and position`() {
        val placement = Placement.of(listOf(pin(100.0, 900.0), pin(1100.0, 200.0)))!!
        assertTrue(metresApart(truth(1288.0, 1095.0), placement.toMap(1288.0, 1095.0)) < 0.1)
        assertTrue(metresApart(truth(0.0, 0.0), placement.toMap(0.0, 0.0)) < 0.1)
    }

    @Test fun `more pins average out a careless one`() {
        val careless = pin(1100.0, 200.0).let { it.copy(x = it.x + 40) } // Ten metres off.
        val two = listOf(pin(100.0, 900.0), careless)
        val five = two + listOf(pin(100.0, 100.0), pin(1100.0, 1000.0), pin(600.0, 500.0))
        fun error(pins: List<Pin>) = metresApart(truth(1100.0, 200.0), Placement.of(pins)!!.toMap(1100.0, 200.0))
        assertTrue(error(five) < error(two) / 2)
        assertEquals(0.0, Placement.of(two)!!.missM(two), 0.01) // Two always agree, right or wrong.
        assertTrue(Placement.of(five)!!.missM(five) > 2)
    }

    @Test fun `pins on one spot are not enough`() {
        assertNull(Placement.of(emptyList()))
        assertNull(Placement.of(listOf(pin(5.0, 5.0))))
        assertNull(Placement.of(listOf(pin(5.0, 5.0), pin(5.0, 5.0))))
        assertNull(Placement.of(listOf(pin(5.0, 5.0), pin(500.0, 5.0).copy(place = truth(5.0, 5.0)))))
    }
}
