package dev.koballistics.data

import android.content.Context
import androidx.core.content.edit
import dev.koballistics.core.Air
import dev.koballistics.core.FEET_PER_METRE
import dev.koballistics.core.MPH_PER_MPS
import dev.koballistics.core.Wind
import java.util.Locale

/** Which part of the phone points the same way as the barrel. */
enum class Mount { TopEdge, Back }

/** [Aerial] covers the US only. */
enum class MapStyle { Street, Aerial }

data class Settings(
    val imperial: Boolean = true,
    /** A light screen for use in the sun, in place of the dark one. */
    val daylight: Boolean = false,
    val mount: Mount = Mount.TopEdge,
    /** Added to what the sensors say, to make up for a phone that sits crooked. */
    val pitchTrimDeg: Double = 0.0,
    val headingTrimDeg: Double = 0.0,
    val useWind: Boolean = false,
    /** Set by hand, for use without a signal, in place of what the NWS says. */
    val windByHand: Boolean = false,
    val handWindMps: Double = 0.0,
    val handWindFromDeg: Double = 0.0,
    val mapStyle: MapStyle = MapStyle.Street,
    val muzzleHeightM: Double = 1.5,
    val temperatureC: Double = 15.0,
    val altitudeM: Double = 0.0,
    val dragFactor: Double = 1.0,
    val selectedPreset: Long = 2,
) {
    /** Taken to be measured about where it is felt, and not up a weather station's mast. */
    val handWind get() = Wind(handWindMps, handWindFromDeg, heightM = 2.0)
    val air get() = Air(temperatureC, altitudeM)
    val velocityUnit get() = if (imperial) "fps" else "m/s"
    val distanceUnit get() = if (imperial) "ft" else "m"
    val temperatureUnit get() = if (imperial) "°F" else "°C"
    val windUnit get() = if (imperial) "mph" else "m/s"

    fun velocity(mps: Double) = if (imperial) mps * FEET_PER_METRE else mps
    fun mps(velocity: Double) = if (imperial) velocity / FEET_PER_METRE else velocity
    fun metres(distance: Double) = if (imperial) distance / FEET_PER_METRE else distance
    fun distance(metres: Double) = if (imperial) metres * FEET_PER_METRE else metres
    fun temperature(celsius: Double) = if (imperial) celsius * 9 / 5 + 32 else celsius
    fun celsius(temperature: Double) = if (imperial) (temperature - 32) * 5 / 9 else temperature
    fun windSpeed(mps: Double) = if (imperial) mps * MPH_PER_MPS else mps
    fun windMps(speed: Double) = if (imperial) speed / MPH_PER_MPS else speed
}

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun loadSettings(): Settings {
        val d = Settings(imperial = Locale.getDefault().country in setOf("US", "LR", "MM"))
        return Settings(
            imperial = prefs.getBoolean("imperial", d.imperial),
            daylight = prefs.getBoolean("daylight", d.daylight),
            mount = Mount.entries.firstOrNull { it.name == prefs.getString("mount", null) } ?: d.mount,
            pitchTrimDeg = double("pitch_trim_deg", d.pitchTrimDeg),
            headingTrimDeg = double("heading_trim_deg", d.headingTrimDeg),
            useWind = prefs.getBoolean("use_wind", d.useWind),
            windByHand = prefs.getBoolean("wind_by_hand", d.windByHand),
            handWindMps = double("hand_wind_mps", d.handWindMps),
            handWindFromDeg = double("hand_wind_from_deg", d.handWindFromDeg),
            mapStyle = MapStyle.entries.firstOrNull { it.name == prefs.getString("map_style", null) } ?: d.mapStyle,
            muzzleHeightM = double("muzzle_height_m", d.muzzleHeightM),
            temperatureC = double("temperature_c", d.temperatureC),
            altitudeM = double("altitude_m", d.altitudeM),
            dragFactor = double("drag_factor", d.dragFactor),
            selectedPreset = prefs.getLong("selected_preset", d.selectedPreset),
        )
    }

    fun save(s: Settings) = prefs.edit {
        putBoolean("imperial", s.imperial)
        putBoolean("daylight", s.daylight)
        putString("mount", s.mount.name)
        putString("pitch_trim_deg", s.pitchTrimDeg.toString())
        putString("heading_trim_deg", s.headingTrimDeg.toString())
        putBoolean("use_wind", s.useWind)
        putBoolean("wind_by_hand", s.windByHand)
        putString("hand_wind_mps", s.handWindMps.toString())
        putString("hand_wind_from_deg", s.handWindFromDeg.toString())
        putString("map_style", s.mapStyle.name)
        putString("muzzle_height_m", s.muzzleHeightM.toString())
        putString("temperature_c", s.temperatureC.toString())
        putString("altitude_m", s.altitudeM.toString())
        putString("drag_factor", s.dragFactor.toString())
        putLong("selected_preset", s.selectedPreset)
    }

    fun loadPresets(): List<Preset> =
        prefs.getString("presets", null)
            ?.let { runCatching { presetsFromJson(it) }.getOrNull() }
            ?.ifEmpty { null }
            ?: STARTER_PRESETS

    fun save(presets: List<Preset>) = prefs.edit { putString("presets", presets.toJson()) }

    fun loadFields(): List<Field> =
        prefs.getString("fields", null)?.let { runCatching { fieldsFromJson(it) }.getOrNull() }.orEmpty()

    fun saveFields(fields: List<Field>) = prefs.edit { putString("fields", fields.toJson()) }

    fun loadOverlays(): List<Overlay> =
        prefs.getString("overlays", null)?.let { runCatching { overlaysFromJson(it) }.getOrNull() }.orEmpty()

    fun saveOverlays(overlays: List<Overlay>) = prefs.edit { putString("overlays", overlays.overlaysToJson()) }

    private fun double(name: String, default: Double) = prefs.getString(name, null)?.toDoubleOrNull() ?: default
}
