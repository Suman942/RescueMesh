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

internal class RoomSosRepository(private val dao: TestSosDao) : SosRepository, ReceivedDemoSosStore {
    override fun observeHistory(): Flow<List<TestSos>> = dao.observeHistory().map { entries ->
        entries.map { entry ->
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
            )
        }
    }

    override suspend fun save(request: TestSos) {
        dao.insertIfAbsent(request.toEntity())
    }

    override suspend fun persist(request: TestSos): Boolean = dao.persistDemo(request.toEntity())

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
