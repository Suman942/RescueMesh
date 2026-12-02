package org.rescuemesh.app

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64

internal object DeviceProof {
    fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun coordinate(value: BigInteger): ByteArray {
        require(value.signum() >= 0 && value.bitLength() <= 256)
        val bytes = value.toByteArray()
        val size = minOf(bytes.size, 32)
        return ByteArray(32).also { bytes.copyInto(it, 32 - size, bytes.size - size) }
    }

    fun keyId(x: String, y: String): String {
        val canonical = """{"crv":"P-256","kty":"EC","x":"$x","y":"$y"}"""
        return base64Url(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()))
    }

    // A P-256 DER signature always uses short-form lengths. JOSE uses fixed-width R || S.
    fun joseSignature(der: ByteArray): ByteArray {
        require(der.size in 8..72 && der[0] == 0x30.toByte() && der[1].toInt() == der.size - 2)
        var offset = 2
        fun readInteger(): ByteArray {
            require(offset + 2 <= der.size && der[offset++] == 0x02.toByte())
            val length = der[offset++].toInt()
            require(length in 1..33 && offset + length <= der.size)
            val number = BigInteger(der.copyOfRange(offset, offset + length))
            offset += length
            return coordinate(number)
        }
        val result = readInteger() + readInteger()
        require(offset == der.size)
        return result
    }
}
