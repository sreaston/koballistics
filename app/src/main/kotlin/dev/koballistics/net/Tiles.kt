package dev.koballistics.net

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class Tile(val zoom: Int, val x: Int, val y: Int) {
    val parent get() = Tile(zoom - 1, x shr 1, y shr 1)
}

/** Map pictures from OpenStreetMap: kept in memory here, and on disk by [Http]. */
class Tiles(
    private val fetch: (Tile) -> ByteArray = {
        Http.get("https://tile.openstreetmap.org/${it.zoom}/${it.x}/${it.y}.png", staleOk = true)
    },
) {
    private val held = LruCache<Tile, ImageBitmap>(80)

    // OpenStreetMap's servers are shared, and ask apps to go easy.
    private val turns = Semaphore(2)

    /** Read while drawing, so that the map is drawn again as tiles arrive. */
    var arrivals by mutableIntStateOf(0)
        private set

    operator fun get(tile: Tile): ImageBitmap? = held[tile]

    /** Fetches whichever of [wanted] are missing, trying again until all have arrived. */
    suspend fun load(wanted: List<Tile>) = coroutineScope {
        wanted.forEach { tile ->
            launch {
                while (held[tile] == null) {
                    val picture = turns.withPermit { if (held[tile] != null) null else picture(tile) }
                    if (picture == null) delay(RETRY_MS) else synchronized(turns) { arrivals++ }
                }
            }
        }
    }

    private suspend fun picture(tile: Tile): ImageBitmap? = withContext(Dispatchers.IO + NonCancellable) {
        try {
            val bytes = fetch(tile)
            // Not cancelled partway, so the download is not wasted if the map has moved on meanwhile.
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also { held.put(tile, it) }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        /** The closest zoom OpenStreetMap draws. */
        const val MAX_ZOOM = 19
        private const val RETRY_MS = 15_000L
    }
}
