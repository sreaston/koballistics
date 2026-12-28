package dev.koballistics.net

import android.graphics.Bitmap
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class Tile(val zoom: Int, val x: Int, val y: Int) {
    val parent get() = Tile(zoom - 1, x shr 1, y shr 1)
}

/**
 * Map pictures, held in memory. By default they are OpenStreetMap's, which [Http] also keeps on disk.
 *
 * @param held how many to hold.
 * @param compact holds them in fewer colours, for half the memory.
 */
class Tiles(
    held: Int = 80,
    private val compact: Boolean = false,
    private val fetch: (Tile) -> ByteArray = {
        Http.get("https://tile.openstreetmap.org/${it.zoom}/${it.x}/${it.y}.png", staleOk = true)
    },
) {
    private val held = LruCache<Tile, ImageBitmap>(held)

    // These servers are shared, and OpenStreetMap's ask apps to go easy.
    private val turns = Semaphore(2)

    /** Read while drawing, so that the map is drawn again as tiles arrive. */
    var arrivals by mutableIntStateOf(0)
        private set

    operator fun get(tile: Tile): ImageBitmap? = held[tile]

    /** Fetches whichever of [wanted] are missing, trying again until all have arrived. Counts them on the main thread. */
    suspend fun load(wanted: List<Tile>) = withContext(Dispatchers.Main.immediate) {
        wanted.forEach { tile ->
            launch {
                while (held[tile] == null) {
                    val picture = turns.withPermit { if (held[tile] != null) null else picture(tile) }
                    if (picture == null) delay(RETRY_MS) else arrivals++
                }
            }
        }
    }

    private suspend fun picture(tile: Tile): ImageBitmap? = withContext(Dispatchers.IO + NonCancellable) {
        try {
            val bytes = fetch(tile)
            val options = BitmapFactory.Options().apply {
                if (compact) inPreferredConfig = Bitmap.Config.RGB_565
            }
            // Not cancelled partway, so the download is not wasted if the map has moved on meanwhile.
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()?.also { held.put(tile, it) }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        /** The closest zoom OpenStreetMap draws. */
        const val STREET_ZOOM = 19
        private const val RETRY_MS = 15_000L
    }
}
