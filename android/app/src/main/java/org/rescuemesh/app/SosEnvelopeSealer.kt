package org.rescuemesh.app

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.rescuemesh.sdk.protocol.DataFrame
import org.rescuemesh.sdk.protocol.MeshEnvelope
import org.rescuemesh.sdk.protocol.MeshEnvelopeCodec
import org.rescuemesh.sdk.protocol.MessagePriority

internal class ExpiredSosEnrollment : IllegalStateException("Staging enrollment credentials have expired.")

internal object SosEnvelopeSealer {
    fun seal(request: TestSos, registration: JSONObject, signingKey: PrivateKey): ByteArray {
        val created = request.createdAt.truncatedTo(ChronoUnit.SECONDS)
        val credentialExpiry = minOf(
            Instant.parse(registration.getString("certExpiresAt")),
            Instant.parse(registration.getString("encryptionKeyExpiresAt")),
        ).truncatedTo(ChronoUnit.SECONDS)
        val now = Instant.now()
        if (credentialExpiry <= now) throw ExpiredSosEnrollment()
        val expires = minOf(created.plus(1, ChronoUnit.HOURS), credentialExpiry)
        require(expires > now) { "SOS has expired." }
        val payload = JSONObject()
            .put("category", request.category.name.lowercase(Locale.ROOT))
            .put("note", request.note)
        if (request.isMobileDrill) payload.put("kind", "drill")
        request.location?.let {
            payload.put("location", JSONObject().put("latitude", it.latitude).put("longitude", it.longitude)
                .put("accuracyM", it.accuracyMeters.toDouble()).put("capturedAt", it.capturedAt.toString()))
        }
        val protectedHeader = encode("""{"alg":"ES256"}""".toByteArray())
        val envelope = MeshEnvelope(
            realmId = UUID.fromString(registration.getString("realmId")),
            messageId = request.id,
            originDeviceId = UUID.fromString(registration.getString("deviceId")),
            originKeyId = registration.getString("keyId"),
            createdAt = created.toString(),
            expiresAt = expires.toString(),
            priority = MessagePriority.URGENT,
            payloadType = "rescuemesh.sos.v1",
            ciphertextJwe = encrypt(payload.toString().toByteArray(), registration.getJSONObject("encryptionPublicJwk")),
            originSignatureJws = "$protectedHeader..AA",
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signingKey)
            update("$protectedHeader.${encode(MeshEnvelopeCodec.canonicalBytes(envelope))}".toByteArray())
            encode(DeviceProof.joseSignature(sign()))
        }
        return MeshEnvelopeCodec.encode(DataFrame(
            registration.getString("deviceCertificate"),
            envelope.copy(originSignatureJws = "$protectedHeader..$signature"),
        ))
    }

    private fun encrypt(payload: ByteArray, receiver: JSONObject): String {
        val curve = ECGenParameterSpec("secp256r1")
        val parameters = AlgorithmParameters.getInstance("EC").apply { init(curve) }
            .getParameterSpec(ECParameterSpec::class.java)
        val point = ECPoint(
            BigInteger(1, Base64.getUrlDecoder().decode(receiver.getString("x"))),
            BigInteger(1, Base64.getUrlDecoder().decode(receiver.getString("y"))),
        )
        val recipientKey = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, parameters))
        val ephemeral = KeyPairGenerator.getInstance("EC").apply { initialize(curve) }.generateKeyPair()
        val publicKey = ephemeral.public as ECPublicKey
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(ephemeral.private)
            doPhase(recipientKey, true)
            generateSecret()
        }
        val algorithm = "A256GCM".toByteArray()
        // RFC 7518 Concat KDF: one round, empty PartyUInfo and PartyVInfo.
        val kdf = ByteBuffer.allocate(20 + secret.size + algorithm.size)
            .putInt(1).put(secret).putInt(algorithm.size).put(algorithm).putInt(0).putInt(0).putInt(256)
        val key = MessageDigest.getInstance("SHA-256").digest(kdf.array())
        val epk = JSONObject().put("kty", "EC").put("crv", "P-256")
            .put("x", encode(DeviceProof.coordinate(publicKey.w.affineX)))
            .put("y", encode(DeviceProof.coordinate(publicKey.w.affineY)))
        val header = encode(JSONObject().put("alg", "ECDH-ES").put("enc", "A256GCM")
            .put("kid", receiver.getString("kid")).put("epk", epk).toString().toByteArray())
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val sealed = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(header.toByteArray())
            doFinal(payload)
        }
        return listOf(header, "", encode(iv), encode(sealed.copyOf(sealed.size - 16)),
            encode(sealed.copyOfRange(sealed.size - 16, sealed.size))).joinToString(".")
    }

    private fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
