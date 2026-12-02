package org.rescuemesh.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.OffsetDateTime
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class DeviceEnrollment(context: Context) {
    private val preferences = context.getSharedPreferences("staging_enrollment", Context.MODE_PRIVATE)

    fun saved(): EnrollmentStatus.Enrolled? = preferences.getString(REGISTRATION, null)?.let {
        val stored = JSONObject(it)
        EnrollmentStatus.Enrolled(stored.getString("baseUrl"), stored.getString("certExpiresAt"))
    }

    suspend fun enroll(baseUrl: String, invitation: String): EnrollmentStatus.Enrolled = withContext(Dispatchers.IO) {
        val base = validatedBase(baseUrl)
        require(invitation.length in 1..128)
        val fixedBase = preferences.getString(BASE_URL, null)
        if (fixedBase != null && fixedBase != base) throw EnrollmentServerMismatch()
        val deviceId = preferences.getString(DEVICE_ID, null) ?: UUID.randomUUID().toString()
        check(preferences.edit().putString(DEVICE_ID, deviceId).commit())

        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
                generateKeyPair()
            }
        }
        val key = keyStore.getCertificate(KEY_ALIAS).publicKey as ECPublicKey
        val x = DeviceProof.base64Url(DeviceProof.coordinate(key.w.affineX))
        val y = DeviceProof.base64Url(DeviceProof.coordinate(key.w.affineY))
        val jwk = JSONObject().put("kty", "EC").put("crv", "P-256").put("x", x).put("y", y)
        val keyId = DeviceProof.keyId(x, y)
        val challenge = post(base, "/v1/device-auth/challenges", JSONObject()
            .put("purpose", "enroll").put("deviceId", deviceId).put("publicKeyJwk", jwk)
            .put("invite", invitation))
        val challengeId = UUID.fromString(challenge.getString("challengeId")).toString()
        val realmId = UUID.fromString(challenge.getString("realmId")).toString()
        val nonce = challenge.getString("nonce")
        require(BASE64_COORDINATE.matches(nonce))
        val claims = JSONObject().put("aud", "rescuemesh-device-proof").put("sub", deviceId)
            .put("purpose", "enroll").put("realmId", realmId).put("keyId", keyId)
            .put("challengeId", challengeId).put("nonce", nonce)
        val signingInput = DeviceProof.base64Url("""{"alg":"ES256"}""".toByteArray()) +
            "." + DeviceProof.base64Url(claims.toString().toByteArray())
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyStore.getKey(KEY_ALIAS, null) as java.security.PrivateKey)
            update(signingInput.toByteArray())
            DeviceProof.base64Url(DeviceProof.joseSignature(sign()))
        }
        // Keep the identity tied to this server once a registration may have committed.
        check(preferences.edit().putString(BASE_URL, base).commit())
        val registered = post(base, "/v1/devices", JSONObject().put("deviceId", deviceId)
            .put("challengeId", challengeId).put("proofJws", "$signingInput.$signature"))
        require(registered.getString("deviceId") == deviceId && registered.getString("realmId") == realmId)
        require(registered.getString("keyId") == keyId)
        require(registered.getString("deviceCertificate").length in 1..4096)
        val encryptionKey = registered.getJSONObject("encryptionPublicJwk")
        require(encryptionKey.getString("kty") == "EC" && encryptionKey.getString("crv") == "P-256")
        require(BASE64_COORDINATE.matches(encryptionKey.getString("x")) &&
            BASE64_COORDINATE.matches(encryptionKey.getString("y")))
        require(encryptionKey.getString("kid").isNotBlank())
        OffsetDateTime.parse(registered.getString("encryptionKeyExpiresAt"))
        val expiration = registered.getString("certExpiresAt")
        OffsetDateTime.parse(expiration)
        registered.put("baseUrl", base)
        check(preferences.edit().putString(REGISTRATION, registered.toString()).commit())
        EnrollmentStatus.Enrolled(base, expiration)
    }

    private fun validatedBase(value: String): String {
        val uri = URI(value)
        require(uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null &&
            uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null &&
            (uri.port == -1 || uri.port in 1..65535))
        return URI("https", null, uri.host.lowercase(), if (uri.port == 443) -1 else uri.port, null, null, null)
            .toASCIIString()
    }

    private fun post(base: String, path: String, body: JSONObject): JSONObject {
        val connection = URI(base + path).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            val bytes = body.toString().toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status != 201) throw EnrollmentHttpException(status)
            val response = connection.inputStream.use { input ->
                val response = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (response.size() + count > 16_384) throw IOException("Enrollment response exceeds limit")
                    response.write(buffer, 0, count)
                }
                response.toByteArray()
            }
            return JSONObject(response.decodeToString())
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val KEY_ALIAS = "rescuemesh-staging-device-v1"
        const val DEVICE_ID = "device_id"
        const val REGISTRATION = "registration"
        const val BASE_URL = "base_url"
        val BASE64_COORDINATE = Regex("[A-Za-z0-9_-]{43}")
    }
}

internal class EnrollmentHttpException(val status: Int) : IOException()
internal class EnrollmentServerMismatch : IllegalStateException()
