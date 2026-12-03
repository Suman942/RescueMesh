package org.rescuemesh.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import java.time.Instant
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.rescuemesh.app.LocationAttachment
import org.rescuemesh.app.SosLocation
import org.rescuemesh.app.SosLocationSource

internal class GpsLocationSource(private val context: Context) : SosLocationSource {
    override suspend fun capture(): LocationAttachment {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return LocationAttachment.PrecisePermissionRequired

        val manager = context.getSystemService(LocationManager::class.java)
            ?: return LocationAttachment.FixUnavailable
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationAttachment.GpsDisabled

        return try {
            val location = withTimeoutOrNull(30_000) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val listener = object : LocationListenerCompat {
                        override fun onLocationChanged(fix: Location) {
                            if (continuation.isActive && fix.isUsable()) {
                                manager.removeUpdates(this)
                                continuation.resume(fix)
                            }
                        }

                        override fun onProviderDisabled(provider: String) {
                            manager.removeUpdates(this)
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                    manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
                    continuation.invokeOnCancellation { manager.removeUpdates(listener) }
                }
            } ?: return if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                LocationAttachment.FixUnavailable
            } else {
                LocationAttachment.GpsDisabled
            }

            LocationAttachment.Attached(
                SosLocation(location.latitude, location.longitude, location.accuracy, Instant.ofEpochMilli(location.time)),
            )
        } catch (_: SecurityException) {
            LocationAttachment.PrecisePermissionRequired
        } catch (_: IllegalArgumentException) {
            LocationAttachment.FixUnavailable
        }
    }

    private fun Location.isUsable(): Boolean {
        val ageNanos = SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos
        return ageNanos in 0..15_000_000_000L && hasAccuracy() && accuracy.isFinite() &&
            accuracy >= 0 && time > 0 && latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
}
