package dev.koballistics.core

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {
    private val still = Ballistics()
    private val rifle = Shot(0.25, 350 / FEET_PER_METRE, pitchDeg = 0.0)

    @Test fun `without drag or hop it is the schoolbook parabola`() {
        val shot = rifle.copy(hop = 0.0, pitchDeg = 30.0)
        val vz = shot.speedMps * 0.5
        val vx = shot.speedMps * sqrt(3.0) / 2
        val time = (vz + sqrt(vz * vz + 2 * 9.80665 * 1.5)) / 9.80665
        val flight = Ballistics(dragFactor = 0.0).fly(shot)
        assertEquals(time, flight.timeS, 0.001)
        assertEquals(vx * time, flight.landing.distanceM, 0.05)
    }

    @Test fun `ranges are believable for airsoft`() {
        for (g in listOf(0.20, 0.25, 0.30, 0.40)) for (hop in listOf(0.0, 1.0, 1.3)) {
            val v = speedForMass(350 / FEET_PER_METRE, 0.20, g)
            println("$g g hop $hop: " + listOf(-5, 0, 2, 5, 10, 30).joinToString { p ->
                val s = still.solve(Shot(g, v, p.toDouble(), hop = hop))
                "%d° %.0f±%.0f m %.1fs".format(p, s.flight.landing.distanceM, s.radiusM, s.flight.timeS)
            })
        }
        assertTrue(still.fly(rifle.copy(hop = 0.0)).landing.distanceM in 25.0..40.0)
        assertTrue(still.fly(rifle).landing.distanceM in 40.0..65.0)
    }

    @Test fun `heading turns the landing point clockwise from north`() {
        val north = still.fly(rifle).landing
        val east = still.fly(rifle.copy(headingDeg = 90.0)).landing
        assertEquals(0.0, north.eastM, 1e-9)
        assertTrue(north.northM > 0)
        assertEquals(north.northM, east.eastM, 1e-9)
        assertEquals(0.0, east.northM, 1e-9)
    }

    @Test fun `wind pushes the way it blows`() {
        val calm = still.fly(rifle).landing
        val westerly = Ballistics(wind = Wind(5.0, 270.0)).fly(rifle).landing
        assertTrue(westerly.eastM > 0.5, "a west wind should carry the BB east, but got $westerly")
        val tail = Ballistics(wind = Wind(5.0, 180.0)).fly(rifle.copy(hop = 0.0)).landing
        val head = Ballistics(wind = Wind(5.0, 0.0)).fly(rifle.copy(hop = 0.0)).landing
        val none = still.fly(rifle.copy(hop = 0.0)).landing
        assertTrue(tail.northM > none.northM && head.northM < none.northM)
        assertEquals(calm, Ballistics(wind = Wind(0.0, 123.0)).fly(rifle).landing)
    }

    @Test fun `wind measured low down counts for more`() {
        val station = Ballistics(wind = Wind(5.0, 270.0)).fly(rifle).landing
        val handheld = Ballistics(wind = Wind(5.0, 270.0, heightM = 2.0)).fly(rifle).landing
        assertTrue(handheld.eastM > station.eastM * 1.1)
    }

    @Test fun `every angle lands somewhere finite`() {
        for (pitch in -90..90) for (hop in listOf(0.0, 1.0, 2.0)) {
            val s = still.solve(rifle.copy(pitchDeg = pitch.toDouble(), hop = hop))
            assertTrue(s.radiusM.isFinite() && s.flight.landing.distanceM < 200 && s.flight.timeS < 60, "$pitch° $hop")
        }
        assertTrue(still.fly(rifle.copy(pitchDeg = -90.0)).landing.distanceM < 0.01)
    }

    @Test fun `a heavier BB keeps the same energy`() {
        assertEquals(100.0 / sqrt(2.0), speedForMass(100.0, 0.20, 0.40), 1e-9)
    }

    @Test fun `map points round trip and match a known tile`() {
        val place = LatLon(47.6062, -122.3321)
        val back = place.toMap().toLatLon()
        assertEquals(place.lat, back.lat, 1e-9)
        assertEquals(place.lon, back.lon, 1e-9)
        // Central Seattle is in tile 10/164/357.
        assertEquals(164 to 357, place.toMap().let { (it.x * 1024).toInt() to (it.y * 1024).toInt() })
        val moved = place.offset(Spot(30.0, 40.0)).toMap()
        val dx = (moved.x - place.toMap().x) * place.worldWidthM()
        val dy = (place.toMap().y - moved.y) * place.worldWidthM()
        assertTrue(abs(dx - 30) < 0.01 && abs(dy - 40) < 0.01, "$dx $dy")
    }

    @Test fun `aim and compass points`() {
        assertEquals(Aim(0.0, 270.0), Aim.of(-1.0, 0.0, 0.0))
        assertEquals(90.0, Aim.of(0.0, 0.0, 1.0).pitchDeg)
        assertEquals("N", compassPoint(359.0))
        assertEquals("NW", compassPoint(-45.0))
        assertEquals(337.5, compassDegrees("NNW"))
        assertEquals(null, compassDegrees(""))
    }
}
