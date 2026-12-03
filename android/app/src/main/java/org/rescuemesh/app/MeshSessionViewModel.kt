package org.rescuemesh.app

import java.time.Instant
import java.util.UUID
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.rescuemesh.sdk.MeshTransport
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.TransportEvent

sealed interface MeshFeedback {
    data object PermissionDenied : MeshFeedback
    data class TransportError(val message: String) : MeshFeedback
}

internal enum class DrillSendPhase { WAITING, SAVED_BY_PEER }
internal enum class DrillReceipt { SAVED_LOCALLY, SAVE_FAILED }

internal data class DrillDelivery(val peerId: String, val peerName: String, val phase: DrillSendPhase)

internal class MeshSessionViewModel(
    private val transport: MeshTransport,
    val displayName: String,
    private val receivedStore: ReceivedDemoSosStore,
) : ViewModel() {
    private data class PendingDemo(val peerId: String, val frame: DemoSosFrame)

    private var pendingDemo: PendingDemo? = null
    val state = transport.state
    private val mutableFeedback = MutableStateFlow<MeshFeedback?>(null)
    val feedback = mutableFeedback.asStateFlow()
    private val mutableDelivery = MutableStateFlow<DrillDelivery?>(null)
    val delivery = mutableDelivery.asStateFlow()
    private val mutableReceipt = MutableStateFlow<DrillReceipt?>(null)
    val receipt = mutableReceipt.asStateFlow()

    init {
        viewModelScope.launch {
            transport.events.collect { event ->
                when (event) {
                    is TransportEvent.Error -> mutableFeedback.value = MeshFeedback.TransportError(event.message)
                    is TransportEvent.Received -> receiveDemo(event.peerId, event.bytes)
                    is TransportEvent.Sent -> Unit
                }
            }
        }
    }

    fun start() {
        mutableFeedback.value = null
        transport.start(displayName)
    }

    fun permissionDenied() {
        mutableFeedback.value = MeshFeedback.PermissionDenied
    }

    fun stop() {
        mutableFeedback.value = null
        mutableDelivery.value = null
        mutableReceipt.value = null
        pendingDemo = null
        transport.stop()
    }

    fun connect(peerId: String) {
        mutableFeedback.value = null
        transport.connect(peerId)
    }

    fun confirm(peerId: String, matches: Boolean) = transport.confirmConnection(peerId, matches)

    fun disconnect(peerId: String) = transport.disconnect(peerId)

    fun sendDemo(peerId: String, category: SosCategory) {
        val peer = state.value.peers.firstOrNull { it.id == peerId && it.phase == PeerPhase.CONNECTED } ?: return
        val pending = pendingDemo?.takeIf { it.peerId == peerId && it.frame.category == category }
            ?: PendingDemo(peerId, DemoSosFrame(UUID.randomUUID(), acknowledgement = false, category = category))
        pendingDemo = pending
        mutableDelivery.value = DrillDelivery(peerId, peer.displayName, DrillSendPhase.WAITING)
        transport.send(peerId, pending.frame.encode())
    }

    fun retryDemo(peerId: String) {
        val pending = pendingDemo?.takeIf { it.peerId == peerId } ?: return
        sendDemo(peerId, pending.frame.category)
    }

    private suspend fun receiveDemo(peerId: String, bytes: ByteArray) {
        if (!isConnected(peerId)) return
        val frame = DemoSosFrame.decode(bytes) ?: return
        if (frame.acknowledgement) {
            val pending = pendingDemo
            if (pending?.peerId == peerId && pending.frame.copy(acknowledgement = true) == frame) {
                pendingDemo = null
                mutableDelivery.value = mutableDelivery.value?.copy(phase = DrillSendPhase.SAVED_BY_PEER)
            }
            return
        }

        val persisted = try {
            receivedStore.persist(frame.toHistoryEntry(Instant.now()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!isConnected(peerId)) return
        if (persisted) {
            transport.send(peerId, frame.copy(acknowledgement = true).encode())
            mutableReceipt.value = DrillReceipt.SAVED_LOCALLY
        } else {
            mutableReceipt.value = DrillReceipt.SAVE_FAILED
        }
    }

    private fun isConnected(peerId: String) =
        state.value.peers.any { it.id == peerId && it.phase == PeerPhase.CONNECTED }

    override fun onCleared() {
        transport.stop()
    }
}
