package org.rescuemesh.sdk

import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerLinkTest {
    @Test
    fun bothRolesDeriveTheSameBindingWithoutSharingMutableBytes() {
        val token = byteArrayOf(4, 12, 63, 9)
        val expected = MessageDigest.getInstance("SHA-256").digest(token)
        val initiator = PeerLink(token, localInitiator = true)
        val responder = PeerLink(token, localInitiator = false)
        token.fill(0)
        initiator.bindingBytes().fill(0)

        assertTrue(initiator.localInitiator)
        assertFalse(responder.localInitiator)
        assertArrayEquals(expected, initiator.bindingBytes())
        assertArrayEquals(expected, responder.bindingBytes())
    }
}
