package org.rescuemesh.sdk

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.Connections
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Foreground-only direct transport. A peer is usable after both users confirm the same code. */
class NearbyMeshTransport(
    context: Context,
    private val serviceId: String,
    private val maxPayloadBytes: Int = MAX_PAYLOAD_BYTES,
) : MeshTransport {
    init {
        require(maxPayloadBytes in 1..Connections.MAX_BYTES_DATA_SIZE)
    }

    private val appContext = context.applicationContext
    private val client = Nearby.getConnectionsClient(appContext)
    private val main = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(TransportState())
    private val mutableEvents = MutableSharedFlow<TransportEvent>(
        extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var session: Session? = null

    override val state = mutableState.asStateFlow()
    override val events = mutableEvents.asSharedFlow()

    override fun start(displayName: String) {
        main.post {
            if (session != null) return@post
            val name = displayName.trim().take(32)
            if (name.isEmpty() || NearbyPermissions.missing(appContext).isNotEmpty()) {
                mutableState.value = TransportState(error = "Enter a name and grant Nearby permissions.")
                return@post
            }

            val starting = Session(name)
            session = starting
            starting.publish()
            try {
                client.startAdvertising(
                    name, serviceId, starting.connections,
                    AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build(),
                ).addOnSuccessListener { starting.discover() }
                    .addOnFailureListener { starting.failStart("Advertising failed", it) }
            } catch (error: SecurityException) {
                starting.failStart("Advertising permission unavailable", error)
            }
        }
    }

    override fun stop() {
        main.post { stopSession() }
    }

    override suspend fun stopAndAwait(): Unit = suspendCancellableCoroutine { continuation ->
        main.post {
            stopSession()
            continuation.resume(Unit)
        }
    }

    override fun connect(peerId: String) = withSession {
        val peer = peers[peerId] ?: return@withSession
        if (peer.phase != PeerPhase.DISCOVERED) return@withSession
        peers[peerId] = peer.copy(phase = PeerPhase.CONNECTING)
        publish()
        client.requestConnection(displayName, peerId, connections)
            .addOnFailureListener {
                if (isCurrent && peers[peerId]?.phase == PeerPhase.CONNECTING) {
                    resetPeer(peerId)
                    report("Connection request failed", it)
                }
            }
    }

    override fun confirmConnection(peerId: String, matches: Boolean) = withSession {
        val peer = peers[peerId] ?: return@withSession
        if (peer.phase != PeerPhase.VERIFYING) return@withSession
        if (matches && peer.verificationCode.isNullOrBlank()) {
            report("No verification code is available. Reject the connection and try again.")
            return@withSession
        }
        peers[peerId] = peer.copy(phase = PeerPhase.CONNECTING, verificationCode = null)
        publish()
        val decision = if (matches) {
            confirmed.add(peerId)
            client.acceptConnection(peerId, payloads)
        } else {
            client.rejectConnection(peerId)
        }
        decision.addOnSuccessListener {
            if (isCurrent && !matches && peers[peerId]?.phase == PeerPhase.CONNECTING) resetPeer(peerId)
        }.addOnFailureListener {
            if (isCurrent && peers[peerId]?.phase == PeerPhase.CONNECTING) {
                client.disconnectFromEndpoint(peerId)
                resetPeer(peerId)
                report("Could not confirm the connection", it)
            }
        }
    }

    override fun disconnect(peerId: String) = withSession {
        val peer = peers[peerId]
        if (peer?.phase == PeerPhase.CONNECTED) {
            // Keep this peer occupied until Nearby reports the disconnect.
            client.disconnectFromEndpoint(peerId)
            peers[peerId] = peer.copy(link = null)
            publish()
        }
    }

    override fun send(peerId: String, bytes: ByteArray) = sendPayload(peerId, null, bytes)

    override fun sendBound(peerId: String, link: PeerLink, bytes: ByteArray) = sendPayload(peerId, link, bytes)

    private fun sendPayload(peerId: String, link: PeerLink?, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > maxPayloadBytes) {
            mutableEvents.tryEmit(TransportEvent.Error("Payload must contain 1–$maxPayloadBytes bytes."))
            return
        }
        val copy = bytes.copyOf()
        withSession {
            val peer = peers[peerId]
            if (link != null && peer?.link !== link) return@withSession
            if (peer?.phase != PeerPhase.CONNECTED) {
                report("Connect to the peer before sending.")
                return@withSession
            }
            val payload = Payload.fromBytes(copy)
            outgoing[payload.id] = peerId
            client.sendPayload(peerId, payload).addOnFailureListener {
                if (isCurrent && outgoing.remove(payload.id) != null) report("Send failed", it)
            }
        }
    }

    private fun withSession(action: Session.() -> Unit) {
        main.post {
            val active = session ?: return@post
            try {
                active.action()
            } catch (_: SecurityException) {
                stopSession("Nearby permissions were revoked. Grant them and start again.")
            }
        }
    }

    private fun stopSession(error: String? = null) {
        val hadSession = session != null
        session = null
        if (hadSession) {
            runCatching { client.stopDiscovery() }
            runCatching { client.stopAdvertising() }
            runCatching { client.stopAllEndpoints() }
        }
        mutableState.value = TransportState(error = error)
    }

    private fun errorMessage(message: String, error: Exception?): String =
        (error as? ApiException)?.let { "$message (Nearby status ${it.statusCode})." } ?: message

    private inner class Session(val displayName: String) {
        val peers = linkedMapOf<String, Peer>()
        val discovered = mutableSetOf<String>()
        val confirmed = mutableSetOf<String>()
        private val pendingLinks = mutableMapOf<String, PeerLink>()
        val outgoing = mutableMapOf<Long, String>()
        var phase = SessionPhase.STARTING
        val isCurrent: Boolean get() = session === this

        fun publish() {
            if (isCurrent) mutableState.value = TransportState(phase, peers.values.toList())
        }

        fun report(message: String, error: Exception? = null) {
            if (isCurrent) mutableEvents.tryEmit(TransportEvent.Error(errorMessage(message, error)))
        }

        fun failStart(message: String, error: Exception) {
            if (isCurrent) stopSession(errorMessage(message, error))
        }

        fun discover() {
            if (!isCurrent) return
            try {
                client.startDiscovery(
                    serviceId, discovery,
                    DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build(),
                ).addOnSuccessListener {
                    if (isCurrent) {
                        phase = SessionPhase.ACTIVE
                        publish()
                    }
                }.addOnFailureListener { failStart("Discovery failed", it) }
            } catch (error: SecurityException) {
                failStart("Discovery permission unavailable", error)
            }
        }

        fun resetPeer(peerId: String) {
            confirmed.remove(peerId)
            pendingLinks.remove(peerId)
            outgoing.values.removeAll { it == peerId }
            val peer = peers[peerId]
            if (peer != null && peerId in discovered) {
                peers[peerId] = peer.copy(phase = PeerPhase.DISCOVERED, verificationCode = null, link = null)
            } else {
                peers.remove(peerId)
            }
            publish()
        }

        private fun dispatch(action: () -> Unit) {
            main.post {
                if (!isCurrent) return@post
                try {
                    action()
                } catch (_: SecurityException) {
                    stopSession("Nearby permissions were revoked. Grant them and start again.")
                }
            }
        }

        private val discovery = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) = dispatch {
                discovered.add(id)
                peers.putIfAbsent(id, Peer(id, info.endpointName, PeerPhase.DISCOVERED))
                publish()
            }

            override fun onEndpointLost(id: String) = dispatch {
                discovered.remove(id)
                if (peers[id]?.phase == PeerPhase.DISCOVERED) peers.remove(id)
                publish()
            }
        }

        val connections = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(id: String, info: ConnectionInfo) = dispatch {
                if (peers[id]?.phase == PeerPhase.CONNECTED) return@dispatch
                confirmed.remove(id)
                pendingLinks.remove(id)
                val rawToken = info.rawAuthenticationToken
                if (rawToken != null && rawToken.isNotEmpty()) {
                    pendingLinks[id] = PeerLink(rawToken, localInitiator = !info.isIncomingConnection)
                }
                peers[id] = Peer(id, info.endpointName, PeerPhase.VERIFYING, info.authenticationDigits)
                publish()
            }

            override fun onConnectionResult(id: String, resolution: ConnectionResolution) = dispatch {
                val peer = peers[id]
                if (resolution.status.isSuccess && peer != null && id in confirmed) {
                    peers[id] = peer.copy(
                        phase = PeerPhase.CONNECTED, verificationCode = null, link = pendingLinks.remove(id),
                    )
                    publish()
                } else {
                    if (resolution.status.isSuccess) client.disconnectFromEndpoint(id)
                    resetPeer(id)
                    report("Connection was not established (Nearby status ${resolution.status.statusCode}).")
                }
            }

            override fun onDisconnected(id: String) = dispatch { resetPeer(id) }
        }

        val payloads = object : PayloadCallback() {
            override fun onPayloadReceived(id: String, payload: Payload) = dispatch {
                val peer = peers[id]
                if (peer?.phase != PeerPhase.CONNECTED || payload.type != Payload.Type.BYTES) return@dispatch
                val bytes = payload.asBytes() ?: return@dispatch
                if (bytes.size in 1..maxPayloadBytes) {
                    mutableEvents.tryEmit(TransportEvent.Received(id, bytes.copyOf(), peer.link))
                }
            }

            override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) = dispatch {
                if (outgoing[update.payloadId] != id || update.status == PayloadTransferUpdate.Status.IN_PROGRESS) {
                    return@dispatch
                }
                outgoing.remove(update.payloadId)
                if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                    mutableEvents.tryEmit(TransportEvent.Sent(id))
                } else {
                    report("Transport did not complete the send.")
                }
            }
        }
    }

    companion object {
        const val MAX_PAYLOAD_BYTES = 1024
    }
}
