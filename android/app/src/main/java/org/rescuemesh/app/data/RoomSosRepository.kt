package org.rescuemesh.app.data

import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.rescuemesh.app.ExpiredSosEnrollment
import org.rescuemesh.app.SosCategory
import org.rescuemesh.app.ReceivedDemoSosStore
import org.rescuemesh.app.SosLocation
import org.rescuemesh.app.SosRepository
import org.rescuemesh.app.SosSaveOutcome
import org.rescuemesh.app.TestSos

internal class RoomSosRepository(
    private val dao: TestSosDao,
    private val sealForOutbox: suspend (TestSos) -> ByteArray?,
) : SosRepository, ReceivedDemoSosStore {
    override fun observeHistory(): Flow<List<TestSos>> = dao.observeHistory().map { entries ->
        entries.map { (entry, queued, acceptedByStaging, receivedByPeer) ->
            val fix = if (entry.latitude != null && entry.longitude != null &&
                entry.accuracyMeters != null && entry.fixCapturedAtMillis != null
            ) {
                SosLocation(
                    entry.latitude, entry.longitude, entry.accuracyMeters,
                    Instant.ofEpochMilli(entry.fixCapturedAtMillis),
                )
            } else null
            TestSos(
                id = UUID.fromString(entry.id),
                category = SosCategory.valueOf(entry.category),
                note = entry.note,
                createdAt = Instant.ofEpochMilli(entry.createdAtMillis),
                location = fix,
                queuedForMesh = queued,
                acceptedByStaging = acceptedByStaging,
                receivedByPeer = receivedByPeer,
                drillSavedBy = entry.drillSavedBy,
                drillReceivedFrom = entry.drillReceivedFrom,
                isMobileDrill = entry.isMobileDrill,
            )
        }
    }

    override suspend fun save(request: TestSos): SosSaveOutcome {
        if (dao.findById(request.id.toString()) != null) return SosSaveOutcome.SAVED
        val frame = try {
            sealForOutbox(request)
        } catch (_: ExpiredSosEnrollment) {
            dao.saveOrigin(request.toEntity(), null)
            return SosSaveOutcome.SAVED_LOCALLY_EXPIRED_ENROLLMENT
        }
        dao.saveOrigin(request.toEntity(), frame)
        return SosSaveOutcome.SAVED
    }

    override suspend fun persist(request: TestSos): Boolean = dao.persistDemo(request.toEntity())

    suspend fun pendingEnvelope(id: UUID): ByteArray? = dao.pendingEnvelope(id.toString())

    fun observePendingEnvelopeIds(): Flow<List<String>> = dao.observePendingEnvelopeIds()

    suspend fun saveStagingReceipt(id: UUID, receipt: String) = dao.saveStagingReceipt(id.toString(), receipt)

    suspend fun pendingPeerFrames(now: Instant): List<ByteArray> =
        dao.pendingPeerFrames(now.minusSeconds(3600).toEpochMilli())

    suspend fun savePeerReceipt(id: UUID, peer: UUID) = dao.savePeerReceipt(id.toString(), peer.toString())

    suspend fun persistRelay(entry: RelayInboxEntity): Boolean = dao.persistRelay(entry, Instant.now().toEpochMilli())

    fun observeRelayCount(): Flow<Int> = dao.observeRelayCount()

    fun observeAcceptedRelayCount(): Flow<Int> = dao.observeAcceptedRelayCount()

    override fun observeRelayHistory() = dao.observeRelayHistory()

    private fun TestSos.toEntity() =
            TestSosEntity(
                id = id.toString(),
                category = category.name,
                note = note,
                createdAtMillis = createdAt.toEpochMilli(),
                latitude = location?.latitude,
                longitude = location?.longitude,
                accuracyMeters = location?.accuracyMeters,
                fixCapturedAtMillis = location?.capturedAt?.toEpochMilli(),
                drillSavedBy = drillSavedBy,
                drillReceivedFrom = drillReceivedFrom,
                isMobileDrill = isMobileDrill,
            )
}
