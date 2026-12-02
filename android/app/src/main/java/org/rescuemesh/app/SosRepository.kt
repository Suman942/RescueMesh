package org.rescuemesh.app

import kotlinx.coroutines.flow.Flow

interface SosRepository {
    fun observeHistory(): Flow<List<TestSos>>
    suspend fun save(request: TestSos)
}
