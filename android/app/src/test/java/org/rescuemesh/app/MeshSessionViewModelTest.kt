package org.rescuemesh.app

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.rescuemesh.sdk.MeshTransport
import org.rescuemesh.sdk.Peer
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.SessionPhase
import org.rescuemesh.sdk.TransportEvent
import org.rescuemesh.sdk.TransportState

@OptIn(ExperimentalCoroutinesApi::class)
class MeshSessionViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun deniedPermissionDoesNotStartTransportAndExplicitStartClearsFeedback() = runTest {
        val transport = FakeTransport()
        val viewModel = MeshSessionViewModel(transport, "Phone 1234") { true }

        viewModel.permissionDenied()
        assertEquals(MeshFeedback.PermissionDenied, viewModel.feedback.value)
        assertEquals(SessionPhase.IDLE, viewModel.state.value.session)
        assertNull(transport.startedName)

        viewModel.start()
        assertEquals("Phone 1234", transport.startedName)
        assertEquals(SessionPhase.ACTIVE, viewModel.state.value.session)
        assertNull(viewModel.feedback.value)
    }

    @Test
    fun forwardsConnectionDecisionsAndClearsErrorWhenStopped() = runTest {
        val transport = FakeTransport()
        val viewModel = MeshSessionViewModel(transport, "Phone 1234") { true }
        runCurrent()

        viewModel.start()
        viewModel.connect("peer")
        viewModel.confirm("peer", false)
        viewModel.disconnect("peer")
        assertEquals(listOf("connect:peer", "confirm:peer:false", "disconnect:peer"), transport.actions)

        transport.events.emit(TransportEvent.Error("Discovery failed"))
        runCurrent()
        assertEquals(MeshFeedback.TransportError("Discovery failed"), viewModel.feedback.value)
        viewModel.stop()
        assertEquals(SessionPhase.IDLE, viewModel.state.value.session)
        assertNull(viewModel.feedback.value)
    }

    @Test
    fun receiverWaitsForPersistenceBeforeAcknowledging() = runTest {
        val transport = FakeTransport()
        transport.markConnected()
        val committed = CompletableDeferred<Boolean>()
        val frame = DemoSosFrame(UUID.randomUUID(), acknowledgement = false, category = SosCategory.EVACUATION)
        val viewModel = MeshSessionViewModel(transport, "Phone 1234") {
            assertEquals(frame.id, it.id)
            assertEquals(SosCategory.EVACUATION, it.category)
            assertEquals("Peer", it.drillReceivedFrom)
            assertNull(it.location)
            committed.await()
        }
        runCurrent()

        transport.events.emit(TransportEvent.Received("peer", frame.encode()))
        runCurrent()
        assertEquals(emptyList<DemoSosFrame>(), transport.sentFrames)
        committed.complete(true)
        runCurrent()
        assertEquals(listOf(frame.copy(acknowledgement = true)), transport.sentFrames)
        assertEquals(DrillReceipt("Peer", SosCategory.EVACUATION, saved = true), viewModel.receipt.value)
        assertNull(viewModel.delivery.value)
    }

    @Test
    fun retryReusesIdAndOnlyMatchingPeerAckCompletesDelivery() = runTest {
        val transport = FakeTransport()
        transport.markConnected()
        val savedDrills = mutableListOf<TestSos>()
        val commit = CompletableDeferred<Boolean>()
        val viewModel = MeshSessionViewModel(transport, "Phone 1234", sentDrillStore = {
            savedDrills += it
            commit.await()
        }) { false }
        runCurrent()

        viewModel.sendDemo("peer", SosCategory.SUPPLIES)
        viewModel.retryDemo("peer")
        val frame = transport.sentFrames.first()
        assertEquals(SosCategory.SUPPLIES, frame.category)
        assertEquals(listOf(frame, frame), transport.sentFrames)

        val ack = frame.copy(acknowledgement = true)
        transport.events.emit(TransportEvent.Received("other", ack.encode()))
        runCurrent()
        assertEquals(emptyList<TestSos>(), savedDrills)
        assertEquals(DrillSendPhase.WAITING, viewModel.delivery.value?.phase)
        transport.events.emit(TransportEvent.Received("peer", ack.encode()))
        runCurrent()
        assertEquals(frame.id, savedDrills.single().id)
        assertEquals(SosCategory.SUPPLIES, savedDrills.single().category)
        assertEquals("Peer", savedDrills.single().drillSavedBy)
        assertEquals(false, savedDrills.single().queuedForMesh)
        assertEquals(DrillSendPhase.WAITING, viewModel.delivery.value?.phase)
        commit.complete(true)
        runCurrent()
        assertEquals(DrillSendPhase.SAVED_BY_PEER, viewModel.delivery.value?.phase)
        transport.events.emit(TransportEvent.Received("peer", ack.encode()))
        runCurrent()
        assertEquals(1, savedDrills.size)
    }

    @Test
    fun radioSendAndIncomingReceiptLeaveOutgoingDrillUnconfirmed() = runTest {
        val transport = FakeTransport()
        transport.markConnected()
        val viewModel = MeshSessionViewModel(transport, "Phone 1234") { true }
        runCurrent()

        viewModel.sendDemo("peer", SosCategory.MEDICAL)
        transport.events.emit(TransportEvent.Sent("peer"))
        val incoming = DemoSosFrame(UUID.randomUUID(), acknowledgement = false, category = SosCategory.SUPPLIES)
        transport.events.emit(TransportEvent.Received("other", incoming.encode()))
        runCurrent()

        assertEquals(DrillDelivery("peer", "Peer", SosCategory.MEDICAL, DrillSendPhase.WAITING), viewModel.delivery.value)
        assertEquals(DrillReceipt("Other", SosCategory.SUPPLIES, saved = true), viewModel.receipt.value)
    }

    @Test
    fun enrollmentResetStopsMeshAndBlocksRestartUntilFinished() = runTest {
        val transport = FakeTransport()
        val viewModel = MeshSessionViewModel(transport, "Phone 1234") { true }
        transport.markConnected()
        viewModel.sendDemo("peer", SosCategory.SUPPLIES)

        viewModel.prepareEnrollmentReset()
        assertEquals(SessionPhase.IDLE, viewModel.state.value.session)
        assertEquals(emptyList<Peer>(), viewModel.state.value.peers)
        assertNull(viewModel.delivery.value)
        assertEquals(RelayPreparation.NEEDS_SETUP, viewModel.relayPreparation.value)

        viewModel.start()
        assertEquals(SessionPhase.IDLE, viewModel.state.value.session)
        viewModel.finishEnrollmentReset()
        viewModel.start()
        assertEquals(SessionPhase.ACTIVE, viewModel.state.value.session)
    }

    private class FakeTransport : MeshTransport {
        override val state = MutableStateFlow(TransportState())
        override val events = MutableSharedFlow<TransportEvent>()
        var startedName: String? = null
        val actions = mutableListOf<String>()
        val sentFrames = mutableListOf<DemoSosFrame>()

        fun markConnected() {
            state.value = TransportState(
                SessionPhase.ACTIVE,
                listOf(Peer("peer", "Peer", PeerPhase.CONNECTED), Peer("other", "Other", PeerPhase.CONNECTED)),
            )
        }

        override fun start(displayName: String) {
            startedName = displayName
            state.value = TransportState(SessionPhase.ACTIVE)
        }

        override fun stop() {
            state.value = TransportState()
        }

        override fun connect(peerId: String) {
            actions += "connect:$peerId"
        }

        override fun confirmConnection(peerId: String, matches: Boolean) {
            actions += "confirm:$peerId:$matches"
        }

        override fun disconnect(peerId: String) {
            actions += "disconnect:$peerId"
        }

        override fun send(peerId: String, bytes: ByteArray) {
            sentFrames += checkNotNull(DemoSosFrame.decode(bytes))
        }
    }
}
