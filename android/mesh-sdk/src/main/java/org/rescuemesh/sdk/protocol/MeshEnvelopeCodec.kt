package org.rescuemesh.sdk.protocol

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.Instant
import java.util.UUID
import okio.Buffer

sealed interface FrameDecodeResult {
    data class Decoded(val frame: DataFrame) : FrameDecodeResult
    data class Rejected(val reason: FrameRejection) : FrameDecodeResult
}

enum class FrameRejection { MALFORMED, OVERSIZE, UNSUPPORTED_VERSION, UNSUPPORTED_TYPE, STALE }

/** Structural validation only. The caller must verify origin identity and signature before forwarding. */
object MeshEnvelopeCodec {
    const val MAX_FRAME_BYTES = 24 * 1024

    fun encode(frame: DataFrame): ByteArray = writeJson {
        beginObject()
        name("protocolVersion").value(MeshEnvelope.VERSION.toLong())
        name("type").value("DATA")
        name("originCertificate").value(frame.originCertificate)
        name("envelope").writeFields(fields(frame.envelope, includeRoute = true))
        endObject()
    }.also { require(it.size <= MAX_FRAME_BYTES) }

    fun decode(bytes: ByteArray, now: Instant): FrameDecodeResult {
        if (bytes.size > MAX_FRAME_BYTES) return FrameDecodeResult.Rejected(FrameRejection.OVERSIZE)
        return try {
            val decoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            JsonReader.of(Buffer().writeUtf8(decoded)).use { reader ->
                val fields = reader.readObject(FRAME_FIELDS)
                require(reader.peek() == JsonReader.Token.END_DOCUMENT)
                if (fields.integer("protocolVersion") != MeshEnvelope.VERSION) {
                    return FrameDecodeResult.Rejected(FrameRejection.UNSUPPORTED_VERSION)
                }
                if (fields.string("type") != "DATA") {
                    return FrameDecodeResult.Rejected(FrameRejection.UNSUPPORTED_TYPE)
                }
                val envelopeFields = fields.getValue("envelope") as WireObject
                if (envelopeFields.integer("protocolVersion") != MeshEnvelope.VERSION) {
                    return FrameDecodeResult.Rejected(FrameRejection.UNSUPPORTED_VERSION)
                }
                val envelope = fromFields(envelopeFields)
                val frame = DataFrame(fields.string("originCertificate"), envelope)
                if (envelope.isFreshAt(now)) FrameDecodeResult.Decoded(frame)
                else FrameDecodeResult.Rejected(FrameRejection.STALE)
            }
        } catch (_: IOException) {
            FrameDecodeResult.Rejected(FrameRejection.MALFORMED)
        } catch (_: JsonDataException) {
            FrameDecodeResult.Rejected(FrameRejection.MALFORMED)
        } catch (_: IllegalArgumentException) {
            FrameDecodeResult.Rejected(FrameRejection.MALFORMED)
        } catch (_: DateTimeException) {
            FrameDecodeResult.Rejected(FrameRejection.MALFORMED)
        }
    }

    /** RFC 8785 for this schema's ASCII field names, restricted strings and bounded integers. */
    fun canonicalBytes(envelope: MeshEnvelope): ByteArray = writeJson {
        writeFields(fields(envelope, includeRoute = false))
    }

    fun digest(envelope: MeshEnvelope): String =
        MessageDigest.getInstance("SHA-256").digest(canonicalBytes(envelope))
            .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }

    private fun fromFields(fields: WireObject) = MeshEnvelope(
        realmId = fields.uuid("realmId"),
        messageId = fields.uuid("messageId"),
        originDeviceId = fields.uuid("originDeviceId"),
        originKeyId = fields.string("originKeyId"),
        createdAt = fields.string("createdAt"),
        expiresAt = fields.string("expiresAt"),
        priority = MessagePriority.entries.firstOrNull { it.wireValue == fields.string("priority") }
            ?: throw IllegalArgumentException("Unknown priority."),
        maxHops = fields.integer("maxHops"),
        payloadType = fields.string("payloadType"),
        ciphertextJwe = fields.string("ciphertextJwe"),
        originSignatureJws = fields.string("originSignatureJws"),
        hopCount = fields.integer("hopCount"),
    )

    private fun fields(envelope: MeshEnvelope, includeRoute: Boolean): Map<String, Any> = buildMap {
        put("protocolVersion", MeshEnvelope.VERSION)
        put("realmId", envelope.realmId.toString())
        put("messageId", envelope.messageId.toString())
        put("originDeviceId", envelope.originDeviceId.toString())
        put("originKeyId", envelope.originKeyId)
        put("createdAt", envelope.createdAt)
        put("expiresAt", envelope.expiresAt)
        put("priority", envelope.priority.wireValue)
        put("maxHops", envelope.maxHops)
        put("payloadType", envelope.payloadType)
        put("ciphertextJwe", envelope.ciphertextJwe)
        if (includeRoute) {
            put("originSignatureJws", envelope.originSignatureJws)
            put("hopCount", envelope.hopCount)
        }
    }

    private fun JsonReader.readObject(expected: Set<String>): WireObject {
        val values = mutableMapOf<String, Any>()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            require(name in expected && name !in values) { "Unexpected or duplicate field." }
            values[name] = when {
                name == "envelope" -> readObject(ENVELOPE_FIELDS)
                name in INTEGER_FIELDS -> {
                    require(peek() == JsonReader.Token.NUMBER)
                    nextString().toIntOrNull() ?: throw IllegalArgumentException("Expected an integer.")
                }
                else -> {
                    require(peek() == JsonReader.Token.STRING)
                    nextString()
                }
            }
        }
        endObject()
        require(values.keys == expected)
        return WireObject(values)
    }

    private fun JsonWriter.writeFields(fields: Map<String, Any>): JsonWriter {
        beginObject()
        for ((name, value) in fields.toSortedMap()) {
            name(name)
            if (value is Int) this.value(value.toLong()) else this.value(value as String)
        }
        return endObject()
    }

    private fun writeJson(block: JsonWriter.() -> Unit): ByteArray {
        val buffer = Buffer()
        JsonWriter.of(buffer).use { writer -> writer.block() }
        return buffer.readByteArray()
    }

    private class WireObject(private val fields: Map<String, Any>) {
        fun getValue(name: String): Any = fields.getValue(name)
        fun string(name: String): String = getValue(name) as String
        fun integer(name: String): Int = getValue(name) as Int

        fun uuid(name: String): UUID {
            val raw = string(name)
            return UUID.fromString(raw).also { require(it.toString() == raw) }
        }
    }

    private val FRAME_FIELDS = setOf("protocolVersion", "type", "originCertificate", "envelope")
    private val INTEGER_FIELDS = setOf("protocolVersion", "maxHops", "hopCount")
    private val ENVELOPE_FIELDS = setOf(
        "protocolVersion", "realmId", "messageId", "originDeviceId", "originKeyId",
        "createdAt", "expiresAt", "priority", "maxHops", "payloadType", "ciphertextJwe",
        "originSignatureJws", "hopCount",
    )
}
