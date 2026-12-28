package dev.koballistics.net

import dev.koballistics.core.LatLon
import dev.koballistics.core.MPH_PER_MPS
import dev.koballistics.core.Wind
import dev.koballistics.core.compassDegrees
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

/** @param source a station's code, or null when this is a forecast. */
data class WindReport(val wind: Wind, val gustMps: Double?, val source: String?, val time: Instant)

/** Wind from the US National Weather Service: measured nearby if possible, and otherwise the hourly forecast. */
class Weather(private val get: (url: String) -> String = { Http.get(it).decodeToString() }) {
    /** @throws HttpError with code 404 for places the NWS does not cover. */
    fun wind(place: LatLon, now: Instant = Instant.now()): WindReport {
        // Two decimals is about a kilometre: close enough for weather, without saying just where you are.
        val at = String.format(Locale.ROOT, "%.2f,%.2f", place.lat, place.lon)
        try {
            val points = JSONObject(get("https://api.weather.gov/points/$at")).getJSONObject("properties")
            val stations = JSONObject(get(points.getString("observationStations"))).getJSONArray("features")
            // Nearest first. Stations often leave the wind out, so try a few.
            for (i in 0 until minOf(stations.length(), 3)) {
                val id = stations.getJSONObject(i).getJSONObject("properties").getString("stationIdentifier")
                val report = try {
                    observation(id, get("https://api.weather.gov/stations/$id/observations/latest"))
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                } catch (_: DateTimeException) {
                    null
                }
                if (report != null && report.time.isAfter(now.minusSeconds(MAX_AGE_S))) return report
            }
            return forecast(get(points.getString("forecastHourly")), now) ?: throw IOException("No wind in the forecast")
        } catch (e: JSONException) {
            throw IOException("Unexpected reply from the NWS", e)
        } catch (e: DateTimeException) {
            throw IOException("Unexpected reply from the NWS", e)
        }
    }

    companion object {
        /** Older than this, a wind reading says little about now. */
        const val MAX_AGE_S = 2 * 3600L

        internal fun observation(station: String, json: String): WindReport? {
            val p = JSONObject(json).getJSONObject("properties")
            val speed = p.speed("windSpeed") ?: return null
            // Calm air has no direction. Moving air without one is too variable to use.
            val from = p.optJSONObject("windDirection")?.number("value") ?: if (speed == 0.0) 0.0 else return null
            return WindReport(
                Wind(speed, from), p.speed("windGust"), station, OffsetDateTime.parse(p.getString("timestamp")).toInstant(),
            )
        }

        internal fun forecast(json: String, now: Instant): WindReport? {
            val periods = JSONObject(json).getJSONObject("properties").getJSONArray("periods")
            for (i in 0 until periods.length()) {
                val p = periods.getJSONObject(i)
                val start = OffsetDateTime.parse(p.getString("startTime")).toInstant()
                if (OffsetDateTime.parse(p.getString("endTime")).toInstant() <= now) continue
                // Written as "10 mph", or "5 to 10 mph".
                val speeds = Regex("\\d+").findAll(p.getString("windSpeed")).map { it.value.toDouble() }.toList()
                if (speeds.isEmpty()) return null
                val speed = speeds.average() / MPH_PER_MPS
                val from = compassDegrees(p.optString("windDirection")) ?: if (speed == 0.0) 0.0 else return null
                return WindReport(Wind(speed, from), null, null, start)
            }
            return null
        }

        private fun JSONObject.number(name: String) = if (isNull(name)) null else getDouble(name)

        private fun JSONObject.speed(name: String): Double? {
            val o = optJSONObject(name) ?: return null
            val value = o.number("value") ?: return null
            return when (o.optString("unitCode").substringAfter(':')) {
                "km_h-1" -> value / 3.6
                "m_s-1" -> value
                else -> null
            }
        }
    }
}
