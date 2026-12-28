package dev.koballistics.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import dev.koballistics.core.LatLon
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class Fix(val place: LatLon, val accuracyM: Double, val altitudeM: Double)

enum class LocationAccess {
    None, Approximate, Precise;

    companion object {
        fun of(context: Context): LocationAccess {
            fun has(name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
            return when {
                has(Manifest.permission.ACCESS_FINE_LOCATION) -> Precise
                has(Manifest.permission.ACCESS_COARSE_LOCATION) -> Approximate
                else -> None
            }
        }
    }
}

/** Follows the phone's location for as long as the flow is collected. Call only once location is allowed. */
@SuppressLint("MissingPermission")
fun fixes(context: Context, access: LocationAccess): Flow<Fix> = callbackFlow {
    val manager = context.getSystemService(LocationManager::class.java)
    var last: Location? = null
    fun offer(location: Location) {
        // Without the fused provider, a rough network fix must not displace a recent, better GPS one.
        val held = last
        val newer = held == null || location.elapsedRealtimeNanos - held.elapsedRealtimeNanos > STALE_NS
        if (!newer && location.accuracy > 2 * held!!.accuracy) return
        last = location
        trySend(
            Fix(LatLon(location.latitude, location.longitude), location.accuracy.toDouble(), location.altitude),
        )
    }
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = offer(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        // Android 9 and older still call this, and there it has no default.
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    val present = manager.allProviders
    val fused = LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 && it in present }
    val providers = (if (fused != null) listOf(fused) else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER))
        .filter { it in present }
        // Before Android 12, GPS cannot be used at all with approximate access.
        .filter { access == LocationAccess.Precise || it != LocationManager.GPS_PROVIDER }
    providers.mapNotNull(manager::getLastKnownLocation).maxByOrNull { it.elapsedRealtimeNanos }?.let(::offer)
    providers.forEach { manager.requestLocationUpdates(it, 1_000, 0f, listener, Looper.getMainLooper()) }
    awaitClose { manager.removeUpdates(listener) }
}

private const val STALE_NS = 10_000_000_000
