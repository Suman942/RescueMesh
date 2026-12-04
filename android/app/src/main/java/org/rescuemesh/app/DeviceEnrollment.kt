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
import java.security.PrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.OffsetDateTime
import java.time.Instant
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.rescuemesh.sdk.protocol.FrameDecodeResult
import org.rescuemesh.sdk.protocol.MeshEnvelopeCodec

internal class DeviceEnrollment(context: Context) {
    private val preferences = context.getSharedPreferences("staging_enrollment", Context.MODE_PRIVATE)
    private val storageLock = Mutex()

    fun configuredServer(): String? = preferences.getString(BASE_URL, null) ?: saved()?.baseUrl

    fun canReset(): Boolean = preferences.contains(DEVICE_ID) || preferences.contains(REGISTRATION)

    suspend fun reset() = withContext(Dispatchers.IO) {
        storageLock.withLock {
            val server = configuredServer()
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
            val editor = preferences.edit().remove(REGISTRATION).remove(DEVICE_ID)
            if (server != null) editor.putString(BASE_URL, server)
            check(editor.commit())
        }
    }

    fun saved(): EnrollmentStatus.Enrolled? = preferences.getString(REGISTRATION, null)?.let {
        val stored = JSONObject(it)
        EnrollmentStatus.Enrolled(stored.getString("baseUrl"), stored.getString("certExpiresAt"))
    }

    fun relayCredentials(): RelayCredentials? {
        val stored = preferences.getString(REGISTRATION, null) ?: return null
        val registration = JSONObject(stored)
        val trust = registration.optJSONObject("peerTrust") ?: return null
        return relayCredentials(registration, trust)
    }

    suspend fun prepareRelay() = withContext(Dispatchers.IO) {
        storageLock.withLock { prepareRelayBlocking() }
    }

    private fun prepareRelayBlocking() {
        val registration = JSONObject(checkNotNull(preferences.getString(REGISTRATION, null)))
        val base = validatedBase(registration.getString("baseUrl"))
        val trust = request(base, "/v1/device-auth/peer-trust", 200)
        relayCredentials(registration, trust)
        registration.put("peerTrust", trust)
        check(preferences.edit().putString(REGISTRATION, registration.toString()).commit())
    }

    private fun relayCredentials(registration: JSONObject, trust: JSONObject): RelayCredentials {
        val verifier = RelayTrust(
            trust.getString("issuer"), trust.getJSONObject("signingPublicJwk"),
            UUID.fromString(registration.getString("realmId")),
        )
        val certificate = registration.getString("deviceCertificate")
        val identity = verifier.verifyCertificate(certificate, Instant.now())
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val jwk = publicKeyJwk(store)
        require(identity.deviceId.toString() == registration.getString("deviceId") &&
            identity.keyId == DeviceProof.keyId(jwk.getString("x"), jwk.getString("y")))
        return RelayCredentials(verifier, certificate, identity, store.getKey(KEY_ALIAS, null) as PrivateKey)
    }

    suspend fun sealForOutbox(sos: TestSos): ByteArray? = withEnrollmentStorage {
        val stored = preferences.getString(REGISTRATION, null) ?: return@withEnrollmentStorage null
        val registration = JSONObject(stored)
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val publicKey = publicKeyJwk(keyStore)
        require(DeviceProof.keyId(publicKey.getString("x"), publicKey.getString("y")) ==
            registration.getString("keyId"))
        val key = keyStore.getKey(KEY_ALIAS, null) as java.security.PrivateKey
        SosEnvelopeSealer.seal(sos, registration, key)
    }

    suspend fun enroll(baseUrl: String, invitation: String? = null): EnrollmentStatus.Enrolled = withContext(Dispatchers.IO) {
        storageLock.withLock { enrollBlocking(baseUrl, invitation) }
    }

    private fun enrollBlocking(baseUrl: String, invitation: String?): EnrollmentStatus.Enrolled {
        val base = validatedBase(baseUrl)
        require(invitation == null || invitation.length in 1..128)
        val fixedBase = preferences.getString(BASE_URL, null)
        if (fixedBase != null && fixedBase != base) throw EnrollmentServerMismatch()
        val deviceId = preferences.getString(DEVICE_ID, null) ?: UUID.randomUUID().toString()
        check(preferences.edit().putString(DEVICE_ID, deviceId).commit())
        val code = invitation ?: request(
            base, "/v1/device-auth/enrollment-invite", 201, JSONObject().put("deviceId", deviceId),
        ).getString("invitation").also { require(ISSUED_INVITATION.matches(it)) }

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
        val jwk = publicKeyJwk(keyStore)
        val keyId = DeviceProof.keyId(jwk.getString("x"), jwk.getString("y"))
        val challenge = request(base, "/v1/device-auth/challenges", 201, JSONObject()
            .put("purpose", "enroll").put("deviceId", deviceId).put("publicKeyJwk", jwk)
            .put("invite", code))
        val realmId = UUID.fromString(challenge.getString("realmId")).toString()
        val proof = signChallenge(keyStore, challenge, deviceId, realmId, keyId, "enroll")
        // Keep the identity tied to this server once a registration may have committed.
        check(preferences.edit().putString(BASE_URL, base).commit())
        val registered = request(base, "/v1/devices", 201, proof)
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
        return EnrollmentStatus.Enrolled(base, expiration)
    }

    suspend fun fetchIncidentStatus(id: UUID): OriginIncidentStatus = withEnrollmentStorage {
        val registration = JSONObject(checkNotNull(preferences.getString(REGISTRATION, null)))
        val base = validatedBase(registration.getString("baseUrl"))
        val response = request(base, "/v1/devices/me/sos/$id", 200, bearer = deviceToken(base, registration))
        require(response.getString("messageId") == id.toString())
        val phase = OriginIncidentPhase.entries.single { it.wireValue == response.getString("status") }
        val version = response.getInt("version")
        require(version >= 1)
        OriginIncidentStatus(id, phase, version)
    }

    suspend fun uploadQueuedSos(id: UUID, bytes: ByteArray): String = withEnrollmentStorage {
        val decoded = MeshEnvelopeCodec.decode(bytes, Instant.now())
        if (decoded !is FrameDecodeResult.Decoded) throw UnavailableQueuedSos()
        val envelope = decoded.frame.envelope
        val registration = JSONObject(checkNotNull(preferences.getString(REGISTRATION, null)))
        require(envelope.messageId == id)
        val ownSos = envelope.originDeviceId.toString() == registration.getString("deviceId")
        require(envelope.hopCount == if (ownSos) 0 else 1)
        require(envelope.realmId.toString() == registration.getString("realmId"))
        val base = validatedBase(registration.getString("baseUrl"))
        val requestBody = JSONObject(bytes.decodeToString()).getJSONObject("envelope")
        val receipt = request(base, "/v1/sos", 200, requestBody, deviceToken(base, registration))
        require(receipt.getString("messageId") == id.toString())
        require(receipt.getString("realmId") == envelope.realmId.toString())
        require(receipt.getString("envelopeDigest") == MeshEnvelopeCodec.digest(envelope))
        UUID.fromString(receipt.getString("incidentId"))
        require(OffsetDateTime.parse(receipt.getString("receiptExpiresAt")).toInstant() > Instant.now())
        require(DETACHED_SIGNATURE.matches(receipt.getString("receiptJws")))
        receipt.toString()
    }

    private suspend fun <T> withEnrollmentStorage(action: () -> T): T =
        withContext(Dispatchers.IO) { storageLock.withLock { action() } }

    private fun deviceToken(base: String, registration: JSONObject): String {
        val deviceId = registration.getString("deviceId")
        val realmId = registration.getString("realmId")
        val keyId = registration.getString("keyId")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val jwk = publicKeyJwk(keyStore)
        require(DeviceProof.keyId(jwk.getString("x"), jwk.getString("y")) == keyId)
        val challenge = request(base, "/v1/device-auth/challenges", 201, JSONObject()
            .put("purpose", "token").put("deviceId", deviceId).put("publicKeyJwk", jwk))
        val proof = signChallenge(keyStore, challenge, deviceId, realmId, keyId, "token")
        val token = request(base, "/v1/device-auth/tokens", 200, proof)
        require(token.getString("tokenType") == "Bearer")
        val bearer = token.getString("accessToken")
        require(bearer.length in 1..4096 && COMPACT_TOKEN.matches(bearer))
        return bearer
    }

    private fun publicKeyJwk(keyStore: KeyStore): JSONObject {
        val key = checkNotNull(keyStore.getCertificate(KEY_ALIAS)).publicKey as ECPublicKey
        val x = DeviceProof.base64Url(DeviceProof.coordinate(key.w.affineX))
        val y = DeviceProof.base64Url(DeviceProof.coordinate(key.w.affineY))
        return JSONObject().put("kty", "EC").put("crv", "P-256").put("x", x).put("y", y)
    }

    private fun signChallenge(
        keyStore: KeyStore,
        challenge: JSONObject,
        deviceId: String,
        realmId: String,
        keyId: String,
        purpose: String,
    ): JSONObject {
        val challengeId = UUID.fromString(challenge.getString("challengeId")).toString()
        require(challenge.getString("realmId") == realmId)
        val nonce = challenge.getString("nonce")
        require(BASE64_COORDINATE.matches(nonce))
        val claims = JSONObject().put("aud", "rescuemesh-device-proof").put("sub", deviceId)
            .put("purpose", purpose).put("realmId", realmId).put("keyId", keyId)
            .put("challengeId", challengeId).put("nonce", nonce)
        val signingInput = DeviceProof.base64Url("""{"alg":"ES256"}""".toByteArray()) +
            "." + DeviceProof.base64Url(claims.toString().toByteArray())
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyStore.getKey(KEY_ALIAS, null) as java.security.PrivateKey)
            update(signingInput.toByteArray())
            DeviceProof.base64Url(DeviceProof.joseSignature(sign()))
        }
        return JSONObject().put("deviceId", deviceId)
            .put("challengeId", challengeId).put("proofJws", "$signingInput.$signature")
    }

    private fun validatedBase(value: String): String {
        val uri = URI(value)
        require(uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null &&
            uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null &&
            (uri.port == -1 || uri.port in 1..65535))
        return URI("https", null, uri.host.lowercase(), if (uri.port == 443) -1 else uri.port, null, null, null)
            .toASCIIString()
    }

    private fun request(
        base: String,
        path: String,
        expectedStatus: Int,
        body: JSONObject? = null,
        bearer: String? = null,
    ): JSONObject {
        val connection = URI(base + path).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 75_000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toString().toByteArray()
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status != expectedStatus) throw EnrollmentHttpException(status)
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
        val COMPACT_TOKEN = Regex("[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")
        val DETACHED_SIGNATURE = Regex("[A-Za-z0-9_-]+[.][.][A-Za-z0-9_-]+")
        val ISSUED_INVITATION = Regex("[A-Za-z0-9_-]{43}")
    }
}

internal class EnrollmentHttpException(val status: Int) : IOException()
internal class EnrollmentServerMismatch : IllegalStateException()
internal class UnavailableQueuedSos : IllegalStateException()
