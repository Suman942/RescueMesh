package org.rescuemesh.sdk

import java.security.MessageDigest
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Shared only by the foreground prototypes used for direct radio testing. */
const val TRANSPORT_DEMO_SERVICE_ID = "org.rescuemesh.transportdemo.v1"

/** Direct peer links. Endpoint IDs are temporary identifiers for this session. */
interface MeshTransport {
    val state: StateFlow<TransportState>
    val events: SharedFlow<TransportEvent>

    fun start(displayName: String)
    fun stop()
    suspend fun stopAndAwait() = stop()
    fun connect(peerId: String)
    fun confirmConnection(peerId: String, matches: Boolean)
    fun disconnect(peerId: String)
    fun send(peerId: String, bytes: ByteArray)
    fun sendBound(peerId: String, link: PeerLink, bytes: ByteArray) = Unit
}

data class TransportState(
    val session: SessionPhase = SessionPhase.IDLE,
    val peers: List<Peer> = emptyList(),
    val error: String? = null,
)

enum class SessionPhase { IDLE, STARTING, ACTIVE }

enum class PeerPhase { DISCOVERED, CONNECTING, VERIFYING, CONNECTED }

data class Peer(
    val id: String,
    val displayName: String,
    val phase: PeerPhase,
    val verificationCode: String? = null,
    val link: PeerLink? = null,
)

/** Local handshake context for a confirmed connection. Keep the binding off the wire. */
class PeerLink internal constructor(rawToken: ByteArray, val localInitiator: Boolean) {
    private val binding = MessageDigest.getInstance("SHA-256").digest(rawToken)

    fun bindingBytes(): ByteArray = binding.copyOf()
}

sealed interface TransportEvent {
    data class Received(val peerId: String, val bytes: ByteArray, val link: PeerLink? = null) : TransportEvent
    data class Sent(val peerId: String) : TransportEvent
    data class Error(val message: String) : TransportEvent
}
