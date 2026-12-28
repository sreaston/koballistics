package dev.koballistics.net

import android.content.Context
import android.net.http.HttpResponseCache
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpError(val code: Int) : IOException("HTTP $code")

/** Both OpenStreetMap and the NWS ask apps to say who they are. */
private const val USER_AGENT = "dev.koballistics/0.2.0 (Android)"

object Http {
    /** Keeps replies on disk for as long as each server allows, so maps are not downloaded twice. */
    fun installCache(context: Context) {
        if (HttpResponseCache.getInstalled() == null) {
            runCatching { HttpResponseCache.install(File(context.cacheDir, "http"), 100L * 1024 * 1024) }
        }
    }

    /** @param staleOk falls back on an expired copy from the cache when there is no signal. */
    fun get(url: String, staleOk: Boolean = false, timeoutMs: Int = 15_000): ByteArray = try {
        request(url, null, timeoutMs)
    } catch (e: IOException) {
        if (!staleOk) throw e
        request(url, "only-if-cached, max-stale=${365 * 24 * 3600}", timeoutMs)
    }

    private fun request(url: String, cacheControl: String?, timeoutMs: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = timeoutMs
        connection.setRequestProperty("User-Agent", USER_AGENT)
        cacheControl?.let { connection.setRequestProperty("Cache-Control", it) }
        val code = connection.responseCode
        if (code != 200) {
            connection.disconnect()
            throw HttpError(code)
        }
        // Closing the stream, and not disconnecting, lets the connection be used again.
        return connection.inputStream.use { it.readBytes() }
    }
}
