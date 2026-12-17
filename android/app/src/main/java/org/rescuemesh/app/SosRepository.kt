package org.rescuemesh.app

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class RelayedSosSummary(
    val id: String,
    val senderName: String?,
    val expiresAtMillis: Long,
    val acceptedByStaging: Boolean,
)

enum class SosSaveOutcome { SAVED, SAVED_LOCALLY_EXPIRED_ENROLLMENT }

interface SosRepository {
    fun observeHistory(): Flow<List<TestSos>>
    fun observeRelayHistory(): Flow<List<RelayedSosSummary>> = flowOf(emptyList())
    suspend fun save(request: TestSos): SosSaveOutcome
}

internal fun interface ReceivedDemoSosStore {
    suspend fun persist(request: TestSos): Boolean
}
