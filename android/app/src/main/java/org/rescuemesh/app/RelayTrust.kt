package org.rescuemesh.app

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PublicKey
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.json.JSONObject

internal class RelayTrust(private val issuer: String, jwk: JSONObject, val realm: UUID) {
    private val key = readPublicKey(jwk)
    private val keyId = jwkKeyId(jwk).also { require(it == jwk.getString("kid")) }

    fun verifyCertificate(certificate: String, now: Instant): RelayIdentity {
        require(certificate.length in 1..4096)
        val parts = certificate.split('.')
        require(parts.size == 3)
        val header = jsonPart(parts[0])
        require(header.getString("alg") == "ES256" && header.getString("kid") == keyId &&
            header.getString("typ") == "rescuemesh-device-cert+jwt")
        require(verifySignature(key, "${parts[0]}.${parts[1]}".toByteArray(), parts[2]))
        val claims = jsonPart(parts[1])
        require(claims.getString("iss") == issuer && claims.getString("aud") == "rescuemesh-mesh-peer")
        require(UUID.fromString(claims.getString("realmId")) == realm)
        val expires = Instant.ofEpochSecond(claims.getLong("exp"))
        require(Instant.ofEpochSecond(claims.getLong("iat")) <= now.plusSeconds(300) && expires > now)
        val jwk = claims.getJSONObject("publicKeyJwk")
        val id = jwkKeyId(jwk)
        require(claims.getString("keyId") == id)
        return RelayIdentity(UUID.fromString(claims.getString("sub")), id, readPublicKey(jwk), expires)
    }
}

internal data class RelayIdentity(val deviceId: UUID, val keyId: String, val publicKey: PublicKey, val expires: Instant)

internal class RelayCredentials(
    val trust: RelayTrust,
    val certificate: String,
    val identity: RelayIdentity,
    private val signingKey: PrivateKey,
) {
    fun sign(bytes: ByteArray): String = Signature.getInstance("SHA256withECDSA").run {
        initSign(signingKey)
        update(bytes)
        DeviceProof.base64Url(DeviceProof.joseSignature(sign()))
    }
}

private fun jsonPart(value: String) = JSONObject(Base64.getUrlDecoder().decode(value).decodeToString())

private fun jwkKeyId(jwk: JSONObject): String = DeviceProof.keyId(jwk.getString("x"), jwk.getString("y"))

private fun readPublicKey(jwk: JSONObject): PublicKey {
    require(jwk.getString("kty") == "EC" && jwk.getString("crv") == "P-256")
    fun coordinate(name: String): BigInteger {
        val decoded = Base64.getUrlDecoder().decode(jwk.getString(name))
        require(decoded.size == 32)
        return BigInteger(1, decoded)
    }
    val curve = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
        .getParameterSpec(ECParameterSpec::class.java)
    val point = ECPoint(coordinate("x"), coordinate("y"))
    return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, curve))
}

internal fun verifySignature(key: PublicKey, bytes: ByteArray, signature: String): Boolean {
    val raw = Base64.getUrlDecoder().decode(signature)
    if (raw.size != 64) return false
    fun integer(offset: Int): ByteArray {
        val encoded = BigInteger(1, raw.copyOfRange(offset, offset + 32)).toByteArray()
        return byteArrayOf(0x02, encoded.size.toByte()) + encoded
    }
    val content = integer(0) + integer(32)
    val der = byteArrayOf(0x30, content.size.toByte()) + content
    return Signature.getInstance("SHA256withECDSA").run {
        initVerify(key)
        update(bytes)
        verify(der)
    }
}
