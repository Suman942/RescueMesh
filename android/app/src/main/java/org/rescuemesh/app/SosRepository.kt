package org.rescuemesh.app

import kotlinx.coroutines.flow.Flow

interface SosRepository {
    fun observeHistory(): Flow<List<TestSos>>
    suspend fun save(request: TestSos)
}

internal fun interface ReceivedDemoSosStore {
    suspend fun persist(request: TestSos): Boolean
}
