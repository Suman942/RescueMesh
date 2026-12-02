package org.rescuemesh.sdk.protocol

import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class MessagePriority(val wireValue: String) {
    NORMAL("normal"),
    URGENT("urgent"),
}

/** The SDK routes opaque encrypted contents without interpreting the payload type. */
data class MeshEnvelope(
    val realmId: UUID,
    val messageId: UUID,
    val originDeviceId: UUID,
    val originKeyId: String,
    val createdAt: String,
    val expiresAt: String,
    val priority: MessagePriority,
    val maxHops: Int = DEFAULT_MAX_HOPS,
    val payloadType: String,
    val ciphertextJwe: String,
    val originSignatureJws: String,
    val hopCount: Int = 0,
) {
    private val created = parseUtcSeconds(createdAt)
    private val expires = parseUtcSeconds(expiresAt)

    init {
        require(messageId.version() == 4 && messageId.variant() == 2) { "Expected a UUIDv4 message ID." }
        require(originKeyId.length in 1..128 && BASE64URL.matches(originKeyId)) { "Invalid origin key ID." }
        require(expires > created && Duration.between(created, expires) <= MAX_LIFETIME) {
            "Invalid envelope lifetime."
        }
        require(maxHops in 1..8 && hopCount in 0..maxHops) { "Invalid hop budget." }
        require(PAYLOAD_TYPE.matches(payloadType)) { "Invalid payload type." }
        require(
            ciphertextJwe.length in 1..11_000 && COMPACT_JWE.matches(ciphertextJwe) &&
                hasValidSegmentLengths(ciphertextJwe) &&
                ciphertextJwe.split('.')[3].length * 3 / 4 <= 8 * 1024,
        ) { "Invalid compact ciphertext." }
        require(
            originSignatureJws.length in 1..4096 && DETACHED_JWS.matches(originSignatureJws) &&
                hasValidSegmentLengths(originSignatureJws),
        ) {
            "Invalid detached signature."
        }
    }

    fun isFreshAt(now: Instant): Boolean = expires > now && created <= now.plus(FUTURE_SKEW)

    /** A gateway can still upload a fresh envelope received at its hop limit. */
    fun nextHop(now: Instant): MeshEnvelope? =
        if (hopCount < maxHops && isFreshAt(now)) copy(hopCount = hopCount + 1) else null

    companion object {
        const val VERSION = 1
        const val DEFAULT_MAX_HOPS = 6
        private val MAX_LIFETIME = Duration.ofHours(24)
        private val FUTURE_SKEW = Duration.ofMinutes(5)
    }
}

data class DataFrame(val originCertificate: String, val envelope: MeshEnvelope) {
    init {
        require(
            originCertificate.length in 1..4096 && ATTACHED_JWS.matches(originCertificate) &&
                hasValidSegmentLengths(originCertificate),
        ) {
            "Invalid origin certificate encoding."
        }
    }
}

private val UTC_SECONDS = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:Z|[+]00:00)")
private val PAYLOAD_TYPE = Regex("[a-z0-9][a-z0-9._-]{0,127}")
private val BASE64URL = Regex("[A-Za-z0-9_-]+")
private val COMPACT_JWE = Regex("[A-Za-z0-9_-]+[.][.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")
private val DETACHED_JWS = Regex("[A-Za-z0-9_-]+[.][.][A-Za-z0-9_-]+")
private val ATTACHED_JWS = Regex("[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")

private fun hasValidSegmentLengths(value: String): Boolean = value.split('.').none { it.length % 4 == 1 }

private fun parseUtcSeconds(value: String): Instant {
    require(
        UTC_SECONDS.matches(value) && value.substring(11, 13).toInt() <= 23 &&
            value.substring(17, 19).toInt() <= 59,
    ) {
        "Expected a UTC timestamp with seconds precision."
    }
    return Instant.parse(value)
}
