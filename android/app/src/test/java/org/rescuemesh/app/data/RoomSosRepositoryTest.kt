package org.rescuemesh.app.data

import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rescuemesh.app.ExpiredSosEnrollment
import org.rescuemesh.app.SosCategory
import org.rescuemesh.app.SosSaveOutcome
import org.rescuemesh.app.TestSos

class RoomSosRepositoryTest {
    private val dao = FakeDao()
    private val request = TestSos(UUID.randomUUID(), SosCategory.MEDICAL, "Synthetic", Instant.EPOCH, null)

    @Test
    fun mobileDrillUsesSameDurableEnvelopeAndSkipsDuplicateSave() = runTest {
        val dao = FakeDao()
        val frame = byteArrayOf(9, 7)
        var seals = 0
        val repository = RoomSosRepository(dao) {
            assertTrue(it.isMobileDrill)
            seals++
            frame
        }
        val drill = request.copy(isMobileDrill = true)

        repository.save(drill)
        repository.save(drill)

        assertEquals(1, seals)
        assertTrue(repository.observeHistory().first().single().isMobileDrill)
        assertTrue(frame.contentEquals(checkNotNull(repository.pendingEnvelope(drill.id))))
    }

    @Test
    fun expiredEnrollmentSavesHistoryWithoutAnOutboxEntry() = runTest {
        val repository = RoomSosRepository(dao) { throw ExpiredSosEnrollment() }

        assertEquals(SosSaveOutcome.SAVED_LOCALLY_EXPIRED_ENROLLMENT, repository.save(request))
        val saved = repository.observeHistory().first().single()
        assertEquals(request.id, saved.id)
        assertNull(saved.location)
        assertFalse(saved.queuedForMesh)
        assertNull(repository.pendingEnvelope(request.id))
    }

    @Test
    fun healthyEnrollmentSavesHistoryAndQueuesAnEnvelopeWithoutLocation() = runTest {
        val frame = byteArrayOf(1, 2, 3)
        val repository = RoomSosRepository(dao) { frame }

        assertEquals(SosSaveOutcome.SAVED, repository.save(request))
        val saved = repository.observeHistory().first().single()
        assertNull(saved.location)
        assertTrue(saved.queuedForMesh)
        assertArrayEquals(frame, repository.pendingEnvelope(request.id))
    }

    @Test
    fun unexpectedSealingFailureDoesNotSilentlySaveLocally() = runTest {
        val repository = RoomSosRepository(dao) { throw IOException("Synthetic sealing failure") }

        val failure = runCatching { repository.save(request) }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue(repository.observeHistory().first().isEmpty())
        assertNull(repository.pendingEnvelope(request.id))
    }

    private class FakeDao : TestSosDao {
        private val entries = mutableMapOf<String, TestSosEntity>()
        private val outbox = mutableMapOf<String, SosOutboxEntity>()
        private val history = MutableStateFlow(emptyList<SosHistoryRow>())

        override fun observeHistory() = history
        override suspend fun findById(id: String) = entries[id]
        override suspend fun pendingEnvelope(id: String) = outbox[id]?.frame

        override suspend fun insertIfAbsent(entry: TestSosEntity): Long {
            if (entries.putIfAbsent(entry.id, entry) != null) return -1L
            publishHistory()
            return 1L
        }

        override suspend fun insertOutbox(entry: SosOutboxEntity) {
            outbox[entry.id] = entry
            publishHistory()
        }

        private fun publishHistory() {
            history.value = entries.values.map { SosHistoryRow(it, it.id in outbox, false, false) }
        }

        override fun observePendingEnvelopeIds() = flowOf(emptyList<String>())
        override suspend fun saveOriginStagingReceipt(id: String, receipt: String): Unit = unused()
        override suspend fun saveRelayStagingReceipt(id: String, receipt: String): Unit = unused()
        override suspend fun pendingPeerFrames(cutoff: Long): List<ByteArray> = unused()
        override suspend fun savePeerReceipt(id: String, peer: String): Unit = unused()
        override suspend fun insertRelay(entry: RelayInboxEntity): Long = unused()
        override suspend fun relayDigest(id: String): String? = unused()
        override suspend fun expireRelayEntries(now: Long): Unit = unused()
        override suspend fun relayCount(): Int = unused()
        override fun observeRelayCount() = flowOf(0)
        override fun observeAcceptedRelayCount() = flowOf(0)
        override fun observeRelayHistory() = flowOf(emptyList<org.rescuemesh.app.RelayedSosSummary>())

        private fun unused(): Nothing = error("Unexpected DAO call")
    }
}
