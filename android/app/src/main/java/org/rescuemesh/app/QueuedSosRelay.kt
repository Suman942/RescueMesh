package org.rescuemesh.app

import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.rescuemesh.app.data.RelayInboxEntity
import org.rescuemesh.app.data.RoomSosRepository
import org.rescuemesh.sdk.MeshTransport
import org.rescuemesh.sdk.Peer
import org.rescuemesh.sdk.PeerLink
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.TransportEvent
import org.rescuemesh.sdk.protocol.FrameDecodeResult
import org.rescuemesh.sdk.protocol.MeshEnvelopeCodec

/** First-hop SOS relay. The original envelope stays encrypted at the receiving phone. */
internal class QueuedSosRelay(
    private val transport: MeshTransport,
    private val enrollment: DeviceEnrollment,
    private val repository: RoomSosRepository,
) {
    private val mutex = Mutex()
    private val random = SecureRandom()
    private val sessions = mutableMapOf<String, Session>()

    suspend fun prepare() = enrollment.prepareRelay()
    fun cachedCredentials() = enrollment.relayCredentials()
    fun observeInboxSize() = repository.observeRelayCount()
    fun observeAcceptedSize() = repository.observeAcceptedRelayCount()

    private class Session(val link: PeerLink, val nonce: String) {
        var hello: Hello? = null
        var authenticated = false
        var handshakeSends = 0
        val sent = mutableMapOf<UUID, Sent>()
    }

    private data class Hello(val identity: RelayIdentity, val nonce: String)
    private data class Sent(val digest: String, val attempts: Int)

    suspend fun tick(credentials: RelayCredentials?) = mutex.withLock {
        val peers = transport.state.value.peers.filter { it.phase == PeerPhase.CONNECTED && it.link != null }
        sessions.keys.retainAll(peers.mapTo(mutableSetOf()) { it.id })
        if (credentials == null) return@withLock
        val now = Instant.now()
        if (credentials.identity.expires <= now) return@withLock
        for (peer in peers) {
            val session = session(peer)
            if (session.handshakeSends < 5) {
                session.handshakeSends++
                send(peer.id, session.link, JSONObject().put("relay", "hello").put("nonce", session.nonce)
                    .put("certificate", credentials.certificate))
                session.hello?.let { sendProof(peer.id, session, credentials, it) }
            }
            val remote = session.hello?.identity ?: continue
            if (!session.authenticated || remote.expires <= now) continue
            for (bytes in repository.pendingPeerFrames(now)) {
                val frame = (MeshEnvelopeCodec.decode(bytes, now) as? FrameDecodeResult.Decoded)?.frame ?: continue
                val original = frame.envelope
                if (original.originDeviceId != credentials.identity.deviceId || original.realmId != credentials.trust.realm ||
                    original.hopCount != 0) continue
                val forwarded = original.nextHop(now) ?: continue
                val sent = session.sent[original.messageId]
                if ((sent?.attempts ?: 0) >= 3) continue
                val digest = MeshEnvelopeCodec.digest(original)
                session.sent[original.messageId] = Sent(digest, (sent?.attempts ?: 0) + 1)
                transport.sendBound(peer.id, session.link, MeshEnvelopeCodec.encode(frame.copy(envelope = forwarded)))
            }
        }
    }

    suspend fun receive(event: TransportEvent.Received, credentials: RelayCredentials?) = mutex.withLock {
        val link = event.link ?: return@withLock
        if (credentials == null) return@withLock
        val peer = currentPeer(event.peerId, link) ?: return@withLock
        val session = session(peer)
        val now = Instant.now()
        if (credentials.identity.expires <= now) return@withLock
        val message = JSONObject(event.bytes.decodeToString())
        when (message.optString("relay")) {
            "hello" -> {
                val nonce = message.getString("nonce")
                require(nonce.length == 43 && Base64.getUrlDecoder().decode(nonce).size == 32)
                val identity = credentials.trust.verifyCertificate(message.getString("certificate"), now)
                require(identity.deviceId != credentials.identity.deviceId)
                val candidate = Hello(identity, nonce)
                if (session.hello == null) {
                    session.hello = candidate
                    send(peer.id, session.link, JSONObject().put("relay", "hello").put("nonce", session.nonce)
                        .put("certificate", credentials.certificate))
                    sendProof(peer.id, session, credentials, candidate)
                } else {
                    require(session.hello == candidate)
                }
            }
            "auth" -> {
                val hello = session.hello ?: return@withLock
                require(hello.identity.expires > now &&
                    verifySignature(hello.identity.publicKey, transcript(session, credentials, hello, local = false),
                        message.getString("signature")))
                session.authenticated = true
            }
            "ack" -> {
                val remote = session.hello?.identity ?: return@withLock
                if (!session.authenticated || remote.expires <= now) return@withLock
                val id = UUID.fromString(message.getString("id"))
                val outstanding = session.sent[id] ?: return@withLock
                require(message.getString("digest") == outstanding.digest && message.getInt("hop") == 1)
                repository.savePeerReceipt(id, remote.deviceId)
            }
            "" -> {
                val remote = session.hello?.identity ?: return@withLock
                if (!session.authenticated || remote.expires <= now) return@withLock
                val frame = (MeshEnvelopeCodec.decode(event.bytes, now) as? FrameDecodeResult.Decoded)?.frame
                    ?: return@withLock
                val envelope = frame.envelope
                require(envelope.originDeviceId == remote.deviceId && envelope.realmId == credentials.trust.realm &&
                    envelope.originKeyId == remote.keyId && envelope.hopCount == 1 &&
                    Instant.parse(envelope.expiresAt) <= remote.expires)
                require(credentials.trust.verifyCertificate(frame.originCertificate, now) == remote)
                val signature = envelope.originSignatureJws.split('.')
                val header = JSONObject(Base64.getUrlDecoder().decode(signature[0]).decodeToString())
                require(header.length() == 1 && header.getString("alg") == "ES256")
                val payload = DeviceProof.base64Url(MeshEnvelopeCodec.canonicalBytes(envelope))
                require(verifySignature(remote.publicKey, "${signature[0]}.$payload".toByteArray(), signature[2]))
                val digest = MeshEnvelopeCodec.digest(envelope)
                val saved = repository.persistRelay(RelayInboxEntity(
                    envelope.messageId.toString(), digest, event.bytes, remote.deviceId.toString(),
                    Instant.parse(envelope.expiresAt).toEpochMilli(),
                    senderName = peer.displayName.trim().take(32).ifBlank { null },
                ))
                if (saved && currentPeer(peer.id, session.link) != null) {
                    send(peer.id, session.link, JSONObject().put("relay", "ack").put("id", envelope.messageId.toString())
                        .put("digest", digest).put("hop", 1))
                }
            }
        }
    }

    private fun currentPeer(id: String, link: PeerLink): Peer? = transport.state.value.peers.firstOrNull {
        it.id == id && it.link === link && it.phase == PeerPhase.CONNECTED
    }

    private fun session(peer: Peer): Session {
        val link = checkNotNull(peer.link)
        return sessions[peer.id]?.takeIf { it.link === link } ?: Session(
            link, DeviceProof.base64Url(ByteArray(32).also(random::nextBytes)),
        ).also { sessions[peer.id] = it }
    }

    private fun sendProof(peerId: String, session: Session, credentials: RelayCredentials, hello: Hello) {
        val signature = credentials.sign(transcript(session, credentials, hello, local = true))
        send(peerId, session.link, JSONObject().put("relay", "auth").put("signature", signature))
    }

    private fun transcript(session: Session, credentials: RelayCredentials, hello: Hello, local: Boolean): ByteArray {
        return relayTranscript(
            credentials.trust.realm,
            credentials.identity.deviceId, session.nonce,
            hello.identity.deviceId, hello.nonce,
            session.link.localInitiator, local, session.link.bindingBytes(),
        )
    }

    private fun send(peerId: String, link: PeerLink, message: JSONObject) {
        transport.sendBound(peerId, link, message.toString().toByteArray())
    }
}

internal fun relayTranscript(
    realm: UUID,
    localId: UUID,
    localNonce: String,
    peerId: UUID,
    peerNonce: String,
    localInitiator: Boolean,
    localSigner: Boolean,
    binding: ByteArray,
): ByteArray {
    val localFields = listOf(localId.toString(), localNonce)
    val peerFields = listOf(peerId.toString(), peerNonce)
    val ordered = if (localInitiator) localFields + peerFields else peerFields + localFields
    val role = if (localSigner == localInitiator) "initiator" else "responder"
    return (listOf("rescuemesh-peer-auth-v1", realm.toString(), role) +
        ordered + DeviceProof.base64Url(binding)).joinToString("\n").toByteArray()
}
