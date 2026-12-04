package org.rescuemesh.app

import java.time.Instant
import java.util.UUID
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rescuemesh.sdk.MeshTransport
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.TransportEvent

sealed interface MeshFeedback {
    data object PermissionDenied : MeshFeedback
    data class TransportError(val message: String) : MeshFeedback
}

internal enum class DrillSendPhase { WAITING, SAVED_BY_PEER }
internal data class DrillReceipt(val peerName: String, val category: SosCategory, val saved: Boolean)
internal enum class RelayPreparation { NEEDS_SETUP, PREPARING, READY, FAILED }

internal data class DrillDelivery(
    val peerId: String,
    val peerName: String,
    val category: SosCategory,
    val phase: DrillSendPhase,
)

internal class MeshSessionViewModel(
    private val transport: MeshTransport,
    val displayName: String,
    private val relay: QueuedSosRelay? = null,
    private val sentDrillStore: ReceivedDemoSosStore = ReceivedDemoSosStore { true },
    private val receivedStore: ReceivedDemoSosStore,
) : ViewModel() {
    private data class PendingDemo(val peerId: String, val peerName: String, val frame: DemoSosFrame)

    private var pendingDemo: PendingDemo? = null
    val state = transport.state
    private val mutableFeedback = MutableStateFlow<MeshFeedback?>(null)
    val feedback = mutableFeedback.asStateFlow()
    private val mutableDelivery = MutableStateFlow<DrillDelivery?>(null)
    val delivery = mutableDelivery.asStateFlow()
    private val mutableReceipt = MutableStateFlow<DrillReceipt?>(null)
    val receipt = mutableReceipt.asStateFlow()
    private val mutableRelayPreparation = MutableStateFlow(RelayPreparation.NEEDS_SETUP)
    val relayPreparation = mutableRelayPreparation.asStateFlow()
    val relayInboxSize = (relay?.observeInboxSize() ?: flowOf(0))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val acceptedRelayCount = (relay?.observeAcceptedSize() ?: flowOf(0))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    private var relayCredentials: RelayCredentials? = null
    private var relayPreparationJob: Job? = null
    private var resettingEnrollment = false

    init {
        viewModelScope.launch {
            transport.events.collect { event ->
                when (event) {
                    is TransportEvent.Error -> mutableFeedback.value = MeshFeedback.TransportError(event.message)
                    is TransportEvent.Received -> {
                        if (event.bytes.firstOrNull() == '{'.code.toByte() && relay != null) {
                            if (!resettingEnrollment) runRelay { relay.receive(event, relayCredentials) }
                        } else {
                            receiveDemo(event.peerId, event.bytes)
                        }
                    }
                    is TransportEvent.Sent -> Unit
                }
            }
        }
        if (relay != null) {
            relayPreparationJob = viewModelScope.launch { loadRelayCredentials() }
            viewModelScope.launch {
                transport.state.collectLatest { state ->
                    if (state.peers.none { it.link != null }) {
                        relay.tick(null)
                        return@collectLatest
                    }
                    while (true) {
                        if (!resettingEnrollment) runRelay { relay.tick(relayCredentials) }
                        delay(2_000)
                    }
                }
            }
        }
    }

    fun prepareRelay() {
        val client = relay ?: return
        if (resettingEnrollment || relayPreparation.value == RelayPreparation.PREPARING) return
        mutableRelayPreparation.value = RelayPreparation.PREPARING
        relayPreparationJob?.cancel()
        relayPreparationJob = viewModelScope.launch {
            if (runRelay { client.prepare() }) loadRelayCredentials()
            else mutableRelayPreparation.value = RelayPreparation.FAILED
        }
    }

    private suspend fun loadRelayCredentials() {
        if (!runRelay { relayCredentials = withContext(Dispatchers.IO) { relay?.cachedCredentials() } }) {
            relayCredentials = null
        }
        mutableRelayPreparation.value = if (relayCredentials == null) RelayPreparation.NEEDS_SETUP
        else RelayPreparation.READY
    }

    private suspend fun runRelay(action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    fun start() {
        if (resettingEnrollment) return
        mutableFeedback.value = null
        transport.start(displayName)
    }

    fun permissionDenied() {
        mutableFeedback.value = MeshFeedback.PermissionDenied
    }

    fun stop() {
        clearSessionFeedback()
        transport.stop()
    }

    suspend fun prepareEnrollmentReset() {
        resettingEnrollment = true
        relayCredentials = null
        clearSessionFeedback()
        transport.stopAndAwait()
        relayPreparationJob?.cancelAndJoin()
        relayCredentials = null
        relay?.tick(null)
        mutableRelayPreparation.value = RelayPreparation.NEEDS_SETUP
    }

    fun finishEnrollmentReset() {
        resettingEnrollment = false
    }

    private fun clearSessionFeedback() {
        mutableFeedback.value = null
        mutableDelivery.value = null
        mutableReceipt.value = null
        pendingDemo = null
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
            ?: PendingDemo(peerId, peer.displayName, DemoSosFrame(UUID.randomUUID(), acknowledgement = false, category = category))
        pendingDemo = pending
        mutableDelivery.value = DrillDelivery(peerId, pending.peerName, pending.frame.category, DrillSendPhase.WAITING)
        transport.send(peerId, pending.frame.encode())
    }

    fun retryDemo(peerId: String) {
        val pending = pendingDemo?.takeIf { it.peerId == peerId } ?: return
        sendDemo(peerId, pending.frame.category)
    }

    private suspend fun receiveDemo(peerId: String, bytes: ByteArray) {
        val peer = state.value.peers.firstOrNull { it.id == peerId && it.phase == PeerPhase.CONNECTED } ?: return
        val frame = DemoSosFrame.decode(bytes) ?: return
        if (frame.acknowledgement) {
            val pending = pendingDemo
            if (pending?.peerId == peerId && pending.frame.copy(acknowledgement = true) == frame) {
                val saved = persistDrill(sentDrillStore, pending.frame.toHistoryEntry(Instant.now())
                    .copy(drillSavedBy = pending.peerName))
                if (pendingDemo === pending) {
                    if (saved) {
                        pendingDemo = null
                        mutableDelivery.value = mutableDelivery.value?.copy(phase = DrillSendPhase.SAVED_BY_PEER)
                    } else {
                        mutableFeedback.value = MeshFeedback.TransportError("Could not save the drill confirmation. Retry the drill.")
                    }
                }
            }
            return
        }

        val persisted = persistDrill(receivedStore, frame.toHistoryEntry(Instant.now())
            .copy(drillReceivedFrom = peer.displayName))
        if (!isConnected(peerId)) return
        if (persisted) {
            transport.send(peerId, frame.copy(acknowledgement = true).encode())
        }
        mutableReceipt.value = DrillReceipt(peer.displayName, frame.category, saved = persisted)
    }

    private suspend fun persistDrill(store: ReceivedDemoSosStore, entry: TestSos): Boolean = try {
        store.persist(entry)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun isConnected(peerId: String) =
        state.value.peers.any { it.id == peerId && it.phase == PeerPhase.CONNECTED }

    override fun onCleared() {
        transport.stop()
    }
}
