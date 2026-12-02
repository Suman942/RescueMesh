package org.rescuemesh.sdk

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Direct peer links. Endpoint IDs are temporary identifiers for this session. */
interface MeshTransport {
    val state: StateFlow<TransportState>
    val events: SharedFlow<TransportEvent>

    fun start(displayName: String)
    fun stop()
    fun connect(peerId: String)
    fun confirmConnection(peerId: String, matches: Boolean)
    fun disconnect(peerId: String)
    fun send(peerId: String, bytes: ByteArray)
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
)

sealed interface TransportEvent {
    data class Received(val peerId: String, val bytes: ByteArray) : TransportEvent
    data class Sent(val peerId: String) : TransportEvent
    data class Error(val message: String) : TransportEvent
}
