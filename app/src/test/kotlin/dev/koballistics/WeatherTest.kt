package dev.koballistics

import dev.koballistics.core.LatLon
import dev.koballistics.net.HttpError
import dev.koballistics.net.Weather
import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Replies here are cut down to the fields used, in the shapes api.weather.gov documents. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeatherTest {
    private val now = Instant.parse("2026-05-01T18:00:00Z")
    private val seattle = LatLon(47.60621, -122.33207)
    private val base = "https://api.weather.gov"

    private fun observation(speed: String, from: String, time: String = "2026-05-01T17:53:00+00:00") = """
        {"properties":{"timestamp":"$time",
        "windDirection":{"unitCode":"wmoUnit:degree_(angle)","value":$from},
        "windSpeed":{"unitCode":"wmoUnit:km_h-1","value":$speed},
        "windGust":{"unitCode":"wmoUnit:km_h-1","value":null}}}"""

    private val replies = mutableMapOf(
        "$base/points/47.61,-122.33" to """{"properties":{
            "observationStations":"$base/gridpoints/SEW/125,68/stations",
            "forecastHourly":"$base/gridpoints/SEW/125,68/forecast/hourly"}}""",
        "$base/gridpoints/SEW/125,68/stations" to """{"features":[
            {"properties":{"stationIdentifier":"KBFI"}},{"properties":{"stationIdentifier":"KSEA"}}]}""",
        "$base/gridpoints/SEW/125,68/forecast/hourly" to """{"properties":{"periods":[
            {"startTime":"2026-05-01T09:00:00-07:00","endTime":"2026-05-01T10:00:00-07:00","windSpeed":"30 mph","windDirection":"E"},
            {"startTime":"2026-05-01T11:00:00-07:00","endTime":"2026-05-01T12:00:00-07:00","windSpeed":"5 to 15 mph","windDirection":"NNW"}]}}""",
    )

    private fun wind() = Weather { replies[it] ?: throw HttpError(404) }.wind(seattle, now)

    @Test fun `uses the nearest station`() {
        replies["$base/stations/KBFI/observations/latest"] = observation("18", "270")
        val report = wind()
        assertEquals("KBFI", report.source)
        assertEquals(5.0, report.wind.speedMps, 1e-9)
        assertEquals(270.0, report.wind.fromDeg, 0.0)
        assertNull(report.gustMps)
    }

    @Test fun `passes over stations with gaps`() {
        replies["$base/stations/KBFI/observations/latest"] = observation("null", "null")
        replies["$base/stations/KSEA/observations/latest"] = observation("0", "null")
        val report = wind()
        assertEquals("KSEA", report.source)
        assertEquals(0.0, report.wind.speedMps, 0.0)
    }

    @Test fun `falls back on the current hour of the forecast`() {
        replies["$base/stations/KBFI/observations/latest"] = observation("18", "270", "2026-05-01T08:00:00+00:00")
        replies["$base/stations/KSEA/observations/latest"] = observation("18", "270", "nonsense")
        val report = wind()
        assertNull(report.source)
        assertEquals(10 * 0.44704, report.wind.speedMps, 1e-9)
        assertEquals(337.5, report.wind.fromDeg, 0.0)
    }

    @Test fun `failures are all network errors`() {
        replies.clear()
        assertEquals(404, assertThrows(HttpError::class.java) { wind() }.code)
        replies["$base/points/47.61,-122.33"] = "<html>"
        assertThrows(IOException::class.java) { wind() }
    }
}
