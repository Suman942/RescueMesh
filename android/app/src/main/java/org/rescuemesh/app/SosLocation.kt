package org.rescuemesh.app

import java.time.Instant

data class SosLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val capturedAt: Instant,
)

sealed interface LocationAttachment {
    data object Idle : LocationAttachment
    data object Finding : LocationAttachment
    data object PrecisePermissionRequired : LocationAttachment
    data object GpsDisabled : LocationAttachment
    data object FixUnavailable : LocationAttachment
    data class Attached(val fix: SosLocation) : LocationAttachment
}

fun interface SosLocationSource {
    suspend fun capture(): LocationAttachment
}
