package org.rescuemesh.app

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProofTest {
    @Test
    fun thumbprintUsesBackendCanonicalJwk() {
        val x = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
        val y = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8"
        assertEquals("0r62zgBj277RicA3LnaBKQ5_9RCDIomrlbpWjO0QTG0", DeviceProof.keyId(x, y))
    }

    @Test
    fun derConversionProducesVerifiableJoseSignature() {
        val keys = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val input = "protected.payload".toByteArray()
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(input)
            sign()
        }
        val jose = DeviceProof.joseSignature(der)
        assertEquals(64, jose.size)
        val verified = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(keys.public)
            update(input)
            verify(jose)
        }
        assertTrue(verified)
    }
}
