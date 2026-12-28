package dev.koballistics

import android.app.Application
import android.hardware.GeomagneticField
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.koballistics.core.Aim
import dev.koballistics.core.Ballistics
import dev.koballistics.core.LatLon
import dev.koballistics.core.Shot
import dev.koballistics.core.Solution
import dev.koballistics.core.wrapHeading
import dev.koballistics.data.Field
import dev.koballistics.data.Mount
import dev.koballistics.data.Overlay
import dev.koballistics.data.OverlayPictures
import dev.koballistics.data.Preset
import dev.koballistics.data.Settings
import dev.koballistics.data.Store
import dev.koballistics.net.Aerial
import dev.koballistics.net.AerialPicture
import dev.koballistics.net.Http
import dev.koballistics.net.HttpError
import dev.koballistics.net.Maps
import dev.koballistics.net.Weather
import dev.koballistics.net.WindReport
import dev.koballistics.net.pictures
import dev.koballistics.sensors.Attitude
import dev.koballistics.sensors.Fix
import dev.koballistics.sensors.LocationAccess
import dev.koballistics.sensors.attitudes
import dev.koballistics.sensors.fixes
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** @param problem why there is no fresh report, in words for the user. */
data class WindState(val report: WindReport? = null, val problem: String? = null)

/** @param saved how many of its [total] pictures are on the phone. */
data class FieldState(val field: Field, val saved: Int, val total: Int) {
    val complete get() = saved == total
}

/**
 * @param downloading the id of the field being downloaded, if any.
 * @param failed true when the last download stopped short.
 */
data class FieldsState(val list: List<FieldState> = emptyList(), val downloading: Long? = null, val failed: Boolean = false)

/**
 * @param pictures by the id of their overlay, once loaded.
 * @param failed true when the last picture chosen could not be read.
 */
data class OverlaysState(
    val list: List<Overlay> = emptyList(), val pictures: Map<Long, ImageBitmap> = emptyMap(), val failed: Boolean = false,
)

data class UiState(
    val settings: Settings = Settings(),
    val presets: List<Preset> = emptyList(),
    val fields: FieldsState = FieldsState(),
    val overlays: OverlaysState = OverlaysState(),
    val access: LocationAccess = LocationAccess.None,
    val fix: Fix? = null,
    val sensorsMissing: Boolean = false,
    val compassPoor: Boolean = false,
    val aim: Aim? = null,
    val wind: WindState = WindState(),
    val solution: Solution? = null,
) {
    val preset get() = presets.firstOrNull { it.id == settings.selectedPreset } ?: presets.firstOrNull()
}

/** Works out where [preset] would land, or null while the aim is unknown. */
fun solve(aim: Aim?, preset: Preset?, settings: Settings, wind: WindState): Solution? {
    if (aim == null || preset == null) return null
    val shot = Shot(
        preset.bbMassGrams, preset.firedSpeedMps, aim.pitchDeg, aim.headingDeg,
        preset.calibration?.hop ?: preset.hop, settings.muzzleHeightM,
    )
    val blowing = when {
        !settings.useWind -> null
        settings.windByHand -> settings.handWind
        else -> wind.report?.wind
    }
    return Ballistics(settings.air, preset.calibration?.dragFactor ?: settings.dragFactor, blowing).solve(shot)
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoballisticsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val weather = Weather()
    private val settings = MutableStateFlow(store.loadSettings())
    private val presets = MutableStateFlow(store.loadPresets())
    private val access = MutableStateFlow(LocationAccess.of(app))

    private val fields = MutableStateFlow(FieldsState())
    private val overlays = MutableStateFlow(OverlaysState(store.loadOverlays()))
    private var download: Job? = null
    private var calibrating: Job? = null

    // Kept out of Android's backups, which are dropped whole when they grow too big.
    private val aerial = Aerial(File(app.noBackupFilesDir, "aerial"), File(app.cacheDir, "aerial"))
    val maps = Maps(aerial)
    private val overlayPictures = OverlayPictures(File(app.noBackupFilesDir, "overlays"))

    init {
        Http.installCache(app)
        overlays.value.list.filter { it.shown }.forEach { loadPicture(it.id) }
        viewModelScope.launch {
            fields.value = withContext(Dispatchers.IO) {
                aerial.trim()
                FieldsState(store.loadFields().map(::stateOf))
            }
        }
    }

    /** The last report, kept so that leaving the app for a moment does not lose it. */
    private var heldWind: HeldWind? = null

    private class HeldWind(val place: LatLon, val report: WindReport, val fetchedAt: Long)

    // Shared by the state and the wind, so location is only asked for once.
    private val fix: StateFlow<Fix?> = access
        .flatMapLatest { if (it == LocationAccess.None) flowOf(null) else fixes(app, it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private val wind: Flow<WindState> = settings.map { it.useWind && !it.windByHand }.distinctUntilChanged().flatMapLatest { wanted ->
        if (!wanted) flowOf(WindState())
        else fix.filterNotNull().map { it.place }.distinctUntilChanged(::near).flatMapLatest(::windAt)
    }

    private val steady = settings.map { it.mount }.distinctUntilChanged().flatMapLatest { steadied(app, it) }

    private val aimed = combine(steady, settings, fix) { attitude, settings, fix ->
        attitude?.copy(aim = attitude.aim?.corrected(settings, fix))
    }

    val state: StateFlow<UiState> = combine(
        combine(settings, presets, fields, overlays, access) { settings, presets, fields, overlays, access ->
            UiState(settings, presets, fields, overlays, access)
        },
        fix, aimed, startingEmpty(wind),
    ) { state, fix, aimed, wind ->
        state.copy(
            fix = fix, sensorsMissing = aimed?.missing == true, compassPoor = aimed?.poor == true, aim = aimed?.aim, wind = wind,
        )
    }
        .conflate()
        .map { it.copy(solution = solve(it.aim, it.preset, it.settings, it.wind)) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(1_000),
            UiState(settings.value, presets.value, access = access.value),
        )

    /** Call whenever permissions may have changed. */
    fun checkAccess() {
        access.value = LocationAccess.of(getApplication())
    }

    fun setSettings(new: Settings) {
        settings.value = new
        store.save(new)
    }

    /** Adds [preset], or replaces the one with its id, and then brings its calibration up to date. */
    fun savePreset(preset: Preset) {
        changePresets { all ->
            if (all.any { it.id == preset.id }) all.map { if (it.id == preset.id) preset else it } else all + preset
        }
        calibrating?.cancel()
        calibrating = viewModelScope.launch {
            val fresh = withContext(Dispatchers.Default) { preset.calibrated() }
            if (fresh != preset) changePresets { all -> all.map { if (it == preset) fresh else it } }
        }
    }

    /** The last one stays, so that there is always something to shoot. */
    fun deletePreset(preset: Preset) = changePresets { all ->
        if (all.size > 1) all.filter { it.id != preset.id } else all
    }

    /** Adds [field] if it is new, and downloads whatever it lacks. One field at a time. */
    fun saveField(field: Field) {
        download?.cancel()
        if (fields.value.list.none { it.field.id == field.id }) {
            fields.update { it.copy(list = it.list + FieldState(field, 0, field.area.pictures().size)) }
            store.saveFields(fields.value.list.map { it.field })
        }
        fields.update { it.copy(downloading = field.id, failed = false) }
        download = viewModelScope.launch {
            val turns = Semaphore(2)
            // Never throws, so that one missing picture does not stop the rest.
            val worked = field.area.pictures().map { picture ->
                async(Dispatchers.IO) {
                    val done = turns.withPermit { saveWithRetries(picture) }
                    if (done) refresh(field)
                    done
                }
            }.awaitAll().all { it }
            refresh(field)
            fields.update { it.copy(downloading = null, failed = !worked) }
        }
    }

    fun stopDownload() {
        download?.cancel()
        fields.update { it.copy(downloading = null) }
    }

    fun deleteField(field: Field) {
        if (fields.value.downloading == field.id) stopDownload()
        fields.update { all -> all.copy(list = all.list.filter { it.field.id != field.id }) }
        val left = fields.value.list.map { it.field }
        store.saveFields(left)
        viewModelScope.launch(Dispatchers.IO) { aerial.keepOnly(left) }
    }

    /** Takes a copy of the picture at [uri], still to be placed on the map. */
    fun importOverlay(uri: Uri) {
        overlays.update { it.copy(failed = false) }
        viewModelScope.launch {
            try {
                val new = withContext(Dispatchers.IO) {
                    overlayPictures.import(getApplication<Application>().contentResolver, uri, System.currentTimeMillis())
                }
                changeOverlays { it + new }
                loadPicture(new.id)
            } catch (_: IOException) {
                overlays.update { it.copy(failed = true) }
            } catch (_: SecurityException) {
                overlays.update { it.copy(failed = true) }
            }
        }
    }

    fun saveOverlay(overlay: Overlay) = changeOverlays { all -> all.map { if (it.id == overlay.id) overlay else it } }

    fun deleteOverlay(overlay: Overlay) {
        changeOverlays { all -> all.filter { it.id != overlay.id } }
        overlays.update { it.copy(pictures = it.pictures - overlay.id) }
        viewModelScope.launch(Dispatchers.IO) { overlayPictures.delete(overlay.id) }
    }

    fun loadPicture(id: Long) {
        if (id in overlays.value.pictures) return
        viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { overlayPictures.load(id)?.asImageBitmap() } ?: return@launch
            overlays.update { all -> if (all.list.any { it.id == id }) all.copy(pictures = all.pictures + (id to picture)) else all }
        }
    }

    private fun changeOverlays(change: (List<Overlay>) -> List<Overlay>) {
        overlays.update { it.copy(list = change(it.list)) }
        store.saveOverlays(overlays.value.list)
    }

    private suspend fun saveWithRetries(picture: AerialPicture): Boolean {
        repeat(DOWNLOAD_TRIES) { attempt ->
            if (attempt > 0) delay(2_000L * attempt)
            try {
                aerial.save(picture)
                return true
            } catch (_: IOException) {
                currentCoroutineContext().ensureActive()
            }
        }
        return false
    }

    private fun refresh(field: Field) {
        val now = stateOf(field)
        fields.update { all -> all.copy(list = all.list.map { if (it.field.id == field.id) now else it }) }
    }

    private fun stateOf(field: Field) =
        field.area.pictures().let { FieldState(field, it.count(aerial::isSaved), it.size) }

    private fun changePresets(change: (List<Preset>) -> List<Preset>) {
        presets.update(change)
        store.save(presets.value)
    }

    private fun windAt(place: LatLon): Flow<WindState> = flow {
        heldWind = heldWind?.takeIf { near(it.place, place) }
        while (true) {
            val held = heldWind
            val age = held?.let { System.currentTimeMillis() - it.fetchedAt }
            if (held != null && age!! in 0 until REFRESH_MS) {
                emit(WindState(held.report))
                delay(REFRESH_MS - age)
                continue
            }
            emit(WindState(held?.report))
            try {
                val report = withContext(Dispatchers.IO) { weather.wind(place) }
                heldWind = HeldWind(place, report, System.currentTimeMillis())
            } catch (e: IOException) {
                if (age != null && age > GIVE_UP_MS) heldWind = null
                val problem = if ((e as? HttpError)?.code == 404) "the NWS does not cover this place" else "could not reach the NWS"
                emit(WindState(heldWind?.report, problem))
                delay(RETRY_MS)
            }
        }
    }

    private companion object {
        const val REFRESH_MS = 10 * 60_000L
        const val RETRY_MS = 60_000L
        const val GIVE_UP_MS = 60 * 60_000L
        const val DOWNLOAD_TRIES = 3
    }
}

private fun near(a: LatLon, b: LatLon) = abs(a.lat - b.lat) < 0.02 && abs(a.lon - b.lon) < 0.02

/** So that the map does not wait on the weather. */
private fun startingEmpty(wind: Flow<WindState>) = flow {
    emit(WindState())
    wind.collect { emit(it) }
}

private data class Steadied(val aim: Aim?, val poor: Boolean = false, val missing: Boolean = false)

/** Where the barrel points by the sensors alone, with the tremble taken out. */
private fun steadied(app: Application, mount: Mount): Flow<Steadied?> = flow {
    emit(null)
    var held: DoubleArray? = null
    attitudes(app).collect { attitude ->
        when (attitude) {
            Attitude.Missing -> emit(Steadied(null, missing = true))
            is Attitude.Known -> {
                val barrel = barrelDirection(attitude.rotation, mount)
                val steady = held?.let { old -> DoubleArray(3) { old[it] + (barrel[it] - old[it]) * EASE } } ?: barrel
                held = steady
                val length = sqrt(steady.sumOf { it * it }).coerceAtLeast(1e-6)
                emit(Steadied(Aim.of(steady[0] / length, steady[1] / length, steady[2] / length), attitude.compassPoor))
            }
        }
    }
}

/** How much of each new reading to take. They come some fifty times a second. */
private const val EASE = 0.2

/** East, north and up of the barrel, given which of the phone's axes lies along it. */
internal fun barrelDirection(rotation: FloatArray, mount: Mount) = when (mount) {
    // The phone's y axis runs out of its top edge, and its z axis out of the screen.
    Mount.TopEdge -> doubleArrayOf(rotation[1].toDouble(), rotation[4].toDouble(), rotation[7].toDouble())
    Mount.Back -> doubleArrayOf(-rotation[2].toDouble(), -rotation[5].toDouble(), -rotation[8].toDouble())
}

/** Applies the user's trim, and turns magnetic north into true north. */
private fun Aim.corrected(settings: Settings, fix: Fix?): Aim {
    val declination = fix?.let {
        GeomagneticField(
            it.place.lat.toFloat(), it.place.lon.toFloat(), it.altitudeM.toFloat(), System.currentTimeMillis(),
        ).declination
    } ?: 0f
    return Aim(
        (pitchDeg + settings.pitchTrimDeg).coerceIn(-90.0, 90.0),
        wrapHeading(headingDeg + settings.headingTrimDeg + declination),
    )
}
