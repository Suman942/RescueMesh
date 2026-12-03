package org.rescuemesh.app

import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class StagingUploader(
    private val pendingEnvelope: suspend (UUID) -> ByteArray?,
    private val upload: suspend (UUID, ByteArray) -> String,
    private val saveReceipt: suspend (UUID, String) -> Unit,
) {
    private val uploadLock = Mutex()

    suspend fun uploadPending(id: UUID) = uploadLock.withLock {
        // Recheck after taking the lock in case foreground or background work just completed it.
        val frame = pendingEnvelope(id) ?: return@withLock
        val receipt = upload(id, frame)
        saveReceipt(id, receipt)
    }
}
