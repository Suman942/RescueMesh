package org.rescuemesh.app

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayTrustTest {
    @Test
    fun bothPhonesAgreeOnEachProofAndKeepTheRolesAndLinksDistinct() {
        val realm = UUID.randomUUID()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val binding = ByteArray(32) { 12 }
        val aProof = relayTranscript(realm, a, "nonce-a", b, "nonce-b", true, true, binding)
        val bProof = relayTranscript(realm, b, "nonce-b", a, "nonce-a", false, true, binding)
        assertArrayEquals(aProof, relayTranscript(realm, b, "nonce-b", a, "nonce-a", false, false, binding))
        assertArrayEquals(bProof, relayTranscript(realm, a, "nonce-a", b, "nonce-b", true, false, binding))
        assertFalse(aProof.contentEquals(bProof))
        assertFalse(aProof.contentEquals(relayTranscript(
            realm, a, "nonce-a", b, "nonce-b", true, true, ByteArray(32),
        )))
    }

    @Test
    fun rawJoseProofVerifiesOnlyForTheSignedTranscriptAndKey() {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val peer = generator.generateKeyPair()
        val other = generator.generateKeyPair()
        val transcript = "rescuemesh-peer-auth-v1\ninitiator\nnonce-a\nnonce-b\nlink-a".toByteArray()
        val proof = Signature.getInstance("SHA256withECDSA").run {
            initSign(peer.private)
            update(transcript)
            DeviceProof.base64Url(DeviceProof.joseSignature(sign()))
        }

        assertTrue(verifySignature(peer.public, transcript, proof))
        assertFalse(verifySignature(peer.public, transcript + byteArrayOf(1), proof))
        assertFalse(verifySignature(other.public, transcript, proof))
    }
}
