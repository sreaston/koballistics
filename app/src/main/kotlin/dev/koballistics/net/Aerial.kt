package dev.koballistics.net

import dev.koballistics.data.Area
import dev.koballistics.data.Field
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.PI

/** The two depths of aerial map, both from the US Geological Survey and in the public domain. */
enum class AerialLayer {
    /** Quick to arrive, but no finer than a couple of metres. */
    Base {
        override fun url(tile: Tile) =
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/${tile.zoom}/${tile.y}/${tile.x}"
    },

    /**
     * About half a metre fine. The server draws each picture to order, which takes it some ten seconds
     * however big it is, so these are few and large.
     */
    Detail {
        override fun url(tile: Tile): String {
            val side = 2 * HALF_WORLD_M / (1 shl tile.zoom)
            val west = tile.x * side - HALF_WORLD_M
            val north = HALF_WORLD_M - tile.y * side
            val box = listOf(west, north - side, west + side, north).joinToString(",") { String.format(Locale.ROOT, "%.4f", it) }
            return "https://imagery.nationalmap.gov/arcgis/rest/services/USGSNAIPImagery/ImageServer/exportImage" +
                "?bbox=$box&bboxSR=3857&imageSR=3857&size=1024,1024&format=jpg&f=image"
        }
    };

    abstract fun url(tile: Tile): String

    companion object {
        /** Detail comes at this zoom alone, and Base goes no closer. */
        const val ZOOM = 16
        private const val HALF_WORLD_M = PI * 6_378_137
    }
}

data class AerialPicture(val layer: AerialLayer, val tile: Tile)

/** Everything needed to show [this] without a signal, from a glance at the district to full detail. */
fun Area.pictures(): List<AerialPicture> =
    (AerialLayer.ZOOM - 4..AerialLayer.ZOOM).flatMap { zoom -> tiles(zoom).map { AerialPicture(AerialLayer.Base, it) } } +
        tiles(AerialLayer.ZOOM).map { AerialPicture(AerialLayer.Detail, it) }

/**
 * Aerial pictures on disk.
 *
 * @param saved holds the fields the user asked to keep.
 * @param passing holds whatever else was looked at; Android may empty it at any time.
 */
class Aerial(
    private val saved: File,
    private val passing: File,
    private val download: (url: String) -> ByteArray = { Http.get(it, timeoutMs = 60_000) },
) {
    fun get(picture: AerialPicture): ByteArray {
        listOf(saved, passing).map { it.of(picture) }.firstOrNull { it.exists() }?.let { return it.readBytes() }
        return fetch(picture).also { runCatching { passing.of(picture).fill(it) } }
    }

    fun isSaved(picture: AerialPicture) = saved.of(picture).exists()

    fun save(picture: AerialPicture) {
        if (!isSaved(picture)) saved.of(picture).fill(get(picture))
    }

    /** Clears out saved pictures that none of [fields] need. */
    fun keepOnly(fields: List<Field>) {
        val wanted = fields.flatMap { it.area.pictures() }.map { saved.of(it).name }.toSet()
        saved.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
    }

    /** Keeps the passing pictures from piling up. */
    fun trim() {
        passing.listFiles()?.sortedByDescending { it.lastModified() }?.drop(PASSING_LIMIT)?.forEach { it.delete() }
    }

    private fun fetch(picture: AerialPicture): ByteArray {
        val bytes = download(picture.layer.url(picture.tile))
        // This server reports some of its troubles as pages of text that claim to be fine.
        val jpeg = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val png = bytes.size > 2 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
        if (!jpeg && !png) throw IOException("Not a picture")
        return bytes
    }

    private fun File.of(picture: AerialPicture) =
        File(this, "${picture.layer.name.lowercase()}-${picture.tile.zoom}-${picture.tile.x}-${picture.tile.y}")

    /** Whole or not at all, even if the app is stopped partway. */
    private fun File.fill(bytes: ByteArray) {
        parentFile!!.mkdirs()
        val part = File.createTempFile("part", null, parentFile)
        try {
            part.writeBytes(bytes)
            if (!part.renameTo(this)) throw IOException("Could not save $name")
        } finally {
            part.delete()
        }
    }

    private companion object {
        const val PASSING_LIMIT = 300
    }
}

/** Every kind of map, ready to draw. */
class Maps(val street: Tiles = Tiles(), val base: Tiles, val detail: Tiles) {
    constructor(aerial: Aerial) : this(
        base = Tiles(fetch = { aerial.get(AerialPicture(AerialLayer.Base, it)) }),
        // Each of these is as big as sixteen street tiles, so hold fewer, and at half the memory.
        detail = Tiles(held = 16, compact = true, fetch = { aerial.get(AerialPicture(AerialLayer.Detail, it)) }),
    )
}
