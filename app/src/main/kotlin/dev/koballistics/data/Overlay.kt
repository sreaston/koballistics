package dev.koballistics.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import dev.koballistics.core.MapPoint
import dev.koballistics.core.Pin
import dev.koballistics.core.Placement
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject

/** The user's own picture of a field, laid over the map wherever [pins] put it. */
data class Overlay(
    val id: Long, val name: String, val width: Int, val height: Int,
    val pins: List<Pin> = emptyList(), val shown: Boolean = true, val faint: Boolean = false,
) {
    val placement by lazy { Placement.of(pins) }

    /** The square of map that holds all of it, or null until it is placed. */
    val area: Area?
        get() = placement?.let { on ->
            val corners = listOf(0 to 0, width to 0, 0 to height, width to height).map { (x, y) -> on.toMap(x.toDouble(), y.toDouble()) }
            val centre = on.toMap(width / 2.0, height / 2.0)
            Area(centre, corners.maxOf { max(abs(it.x - centre.x), abs(it.y - centre.y)) })
        }
}

fun List<Overlay>.overlaysToJson(): String = JSONArray(
    map { o ->
        JSONObject().put("id", o.id).put("name", o.name).put("width", o.width).put("height", o.height)
            .put("shown", o.shown).put("faint", o.faint)
            .put("pins", JSONArray(o.pins.map { JSONArray(listOf(it.x, it.y, it.place.x, it.place.y)) }))
    },
).toString()

fun overlaysFromJson(json: String): List<Overlay> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        val pins = o.getJSONArray("pins")
        Overlay(
            o.getLong("id"), o.getString("name"), o.getInt("width"), o.getInt("height"),
            List(pins.length()) { j ->
                val p = pins.getJSONArray(j)
                Pin(p.getDouble(0), p.getDouble(1), MapPoint(p.getDouble(2), p.getDouble(3)))
            },
            o.getBoolean("shown"), o.getBoolean("faint"),
        )
    }
}

/** The app's own copies of overlay pictures, so that they outlast the originals. */
class OverlayPictures(private val folder: File) {
    /** Copies the picture at [uri], made smaller if it is huge. */
    fun import(resolver: ContentResolver, uri: Uri, id: Long): Overlay {
        val bitmap = decode(resolver, uri)
        folder.mkdirs()
        // The newer names for this format do not exist on Android 10 and older.
        @Suppress("DEPRECATION")
        val saved = file(id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP, 90, it) }
        if (!saved) throw IOException("Could not save the picture")
        return Overlay(id, nameOf(resolver, uri), bitmap.width, bitmap.height)
    }

    fun load(id: Long): Bitmap? = BitmapFactory.decodeFile(file(id).path)

    fun delete(id: Long) = file(id).delete()

    private fun file(id: Long) = File(folder, "$id.webp")

    private fun decode(resolver: ContentResolver, uri: Uri): Bitmap {
        // Read whole, as pictures from the cloud may come as a stream that cannot be read twice.
        val bytes = (resolver.openInputStream(uri) ?: throw IOException("Cannot open it")).use { it.readBytes() }
        if (Build.VERSION.SDK_INT >= 28) {
            // Unlike the older way, this heeds which way up a photograph was taken.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > MOST_PIXELS) {
                    decoder.setTargetSize(
                        max(1, info.size.width * MOST_PIXELS / longest), max(1, info.size.height * MOST_PIXELS / longest),
                    )
                }
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > MOST_PIXELS) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("Not a picture")
    }

    private fun nameOf(resolver: ContentResolver, uri: Uri): String {
        val file = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return file?.substringBeforeLast('.')?.trim()?.ifEmpty { null } ?: "Picture"
    }

    private companion object {
        /** Along the longer side. Sharp enough to read, and small enough to hold. */
        const val MOST_PIXELS = 2048
    }
}
