package org.rescuemesh.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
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
            val location = withTimeoutOrNull(8_000) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val cancellation = CancellationSignal()
                    continuation.invokeOnCancellation { cancellation.cancel() }
                    LocationManagerCompat.getCurrentLocation(
                        manager, LocationManager.GPS_PROVIDER, cancellation,
                        ContextCompat.getMainExecutor(context),
                    ) { fix -> continuation.resume(fix) }
                }
            } ?: return LocationAttachment.FixUnavailable
            val ageNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
            if (
                ageNanos !in 0..15_000_000_000L || !location.hasAccuracy() ||
                !location.accuracy.isFinite() || location.accuracy < 0 || location.time <= 0 ||
                location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0
            ) return LocationAttachment.FixUnavailable

            LocationAttachment.Attached(
                SosLocation(location.latitude, location.longitude, location.accuracy, Instant.ofEpochMilli(location.time)),
            )
        } catch (_: SecurityException) {
            LocationAttachment.PrecisePermissionRequired
        } catch (_: IllegalArgumentException) {
            LocationAttachment.FixUnavailable
        }
    }
}
