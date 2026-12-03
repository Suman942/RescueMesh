package org.rescuemesh.app.data

import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.rescuemesh.app.SosCategory
import org.rescuemesh.app.ReceivedDemoSosStore
import org.rescuemesh.app.SosLocation
import org.rescuemesh.app.SosRepository
import org.rescuemesh.app.TestSos

internal class RoomSosRepository(
    private val dao: TestSosDao,
    private val sealForOutbox: suspend (TestSos) -> ByteArray?,
) : SosRepository, ReceivedDemoSosStore {
    override fun observeHistory(): Flow<List<TestSos>> = dao.observeHistory().map { entries ->
        entries.map { (entry, queued, acceptedByStaging) ->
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
            )
        }
    }

    override suspend fun save(request: TestSos) {
        if (dao.findById(request.id.toString()) == null) {
            dao.saveOrigin(request.toEntity(), sealForOutbox(request))
        }
    }

    override suspend fun persist(request: TestSos): Boolean = dao.persistDemo(request.toEntity())

    suspend fun pendingEnvelope(id: UUID): ByteArray? = dao.pendingEnvelope(id.toString())

    fun observePendingEnvelopeIds(): Flow<List<String>> = dao.observePendingEnvelopeIds()

    suspend fun saveStagingReceipt(id: UUID, receipt: String) = dao.saveStagingReceipt(id.toString(), receipt)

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
            )
}
