package org.rescuemesh.sdk.protocol

import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshEnvelopeCodecTest {
    private val now = Instant.parse("2026-12-02T08:05:00Z")
    private val envelope = MeshEnvelope(
        realmId = UUID.fromString("11111111-1111-4111-8111-111111111111"),
        messageId = UUID.fromString("22222222-2222-4222-8222-222222222222"),
        originDeviceId = UUID.fromString("33333333-3333-4333-8333-333333333333"),
        originKeyId = "test_key",
        createdAt = "2026-12-02T08:00:00+00:00",
        expiresAt = "2026-12-02T09:00:00Z",
        priority = MessagePriority.URGENT,
        payloadType = "rescuemesh.sos.v1",
        ciphertextJwe = "e30..aXY.Y2lwaGVy.dGFn",
        originSignatureJws = "e30..c2ln",
    )
    private val frame = DataFrame("e30.e30.c2ln", envelope)

    @Test
    fun roundTripPreservesWireTimestampsAndOpaqueCiphertext() {
        val encoded = MeshEnvelopeCodec.encode(frame)
        val result = MeshEnvelopeCodec.decode(encoded, now)

        assertEquals(FrameDecodeResult.Decoded(frame), result)
        assertTrue(encoded.toString(Charsets.UTF_8).contains("2026-12-02T08:00:00+00:00"))
    }

    @Test
    fun digestMatchesPythonBackendFixtureAndIgnoresSignatureAndHop() {
        val expected = "49835aaca774f1107540f85e2dd30a02ebd826f43ccdae39b2eb550739e5c860"
        val forwarded = envelope.copy(hopCount = 1, originSignatureJws = "e30..bmV3")
        assertEquals(expected, MeshEnvelopeCodec.digest(envelope))
        assertEquals(expected, MeshEnvelopeCodec.digest(forwarded))
    }

    @Test
    fun rejectsUnknownVersionsTypesAndNonCanonicalValues() {
        val encoded = MeshEnvelopeCodec.encode(frame).toString(Charsets.UTF_8)
        assertRejected(FrameRejection.UNSUPPORTED_VERSION, encoded.replaceFirst("\"protocolVersion\":1", "\"protocolVersion\":2"))
        assertRejected(FrameRejection.UNSUPPORTED_VERSION, encoded.replace("\"protocolVersion\":1", "\"protocolVersion\":2"))
        assertRejected(FrameRejection.UNSUPPORTED_TYPE, encoded.replace("\"DATA\"", "\"HELLO\""))
        assertRejected(FrameRejection.MALFORMED, encoded.replace("\"hopCount\":0", "\"hopCount\":\"0\""))
        assertRejected(FrameRejection.MALFORMED, encoded.replace("\"hopCount\":0", "\"hopCount\":0,\"hopCount\":1"))
        assertRejected(FrameRejection.MALFORMED, encoded.replace("\"hopCount\":0", "\"hopCount\":7"))
        assertRejected(FrameRejection.MALFORMED, encoded.replace("\"hopCount\":0", "\"unexpected\":0"))
        assertRejected(FrameRejection.MALFORMED, encoded.replace("T08:00:00", "T24:00:00"))
        assertRejected(FrameRejection.MALFORMED, encoded + "{}")
    }

    @Test
    fun rejectsOversizedAndInvalidUtf8BeforeProcessing() {
        assertEquals(
            FrameDecodeResult.Rejected(FrameRejection.OVERSIZE),
            MeshEnvelopeCodec.decode(ByteArray(MeshEnvelopeCodec.MAX_FRAME_BYTES + 1), now),
        )
        assertEquals(
            FrameDecodeResult.Rejected(FrameRejection.MALFORMED),
            MeshEnvelopeCodec.decode(byteArrayOf(0xc3.toByte(), 0x28), now),
        )
    }

    @Test
    fun expiredEnvelopeCannotAdvanceAndHopLimitIsInclusiveOnReceive() {
        val expiry = Instant.parse(envelope.expiresAt)
        assertNull(envelope.nextHop(expiry))
        assertEquals(
            FrameDecodeResult.Rejected(FrameRejection.STALE),
            MeshEnvelopeCodec.decode(MeshEnvelopeCodec.encode(frame), expiry),
        )
        val limited = envelope.copy(hopCount = envelope.maxHops - 1)
        val finalHop = requireNotNull(limited.nextHop(now))
        assertEquals(envelope.maxHops, finalHop.hopCount)
        assertNull(finalHop.nextHop(now))
        val lastFrame = frame.copy(envelope = finalHop)
        assertEquals(FrameDecodeResult.Decoded(lastFrame), MeshEnvelopeCodec.decode(MeshEnvelopeCodec.encode(lastFrame), now))
    }

    private fun assertRejected(reason: FrameRejection, wire: String) {
        assertEquals(FrameDecodeResult.Rejected(reason), MeshEnvelopeCodec.decode(wire.toByteArray(), now))
    }
}
