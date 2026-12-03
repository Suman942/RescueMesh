package org.rescuemesh.app

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StagingUploadViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aFailedUploadRetainsTheEnvelopeForRetryAndOnlyCommitsAReceiptOnSuccess() = runTest {
        val id = UUID.randomUUID()
        val frame = byteArrayOf(1, 2, 3)
        val attempts = mutableListOf<Pair<UUID, List<Byte>>>()
        val saved = mutableListOf<Pair<UUID, String>>()
        val secondResponse = CompletableDeferred<String>()
        val uploader = StagingUploader(
            pendingEnvelope = { frame },
            upload = { uuid, bytes ->
                attempts += uuid to bytes.toList()
                if (attempts.size == 1) throw IOException()
                secondResponse.await()
            },
            saveReceipt = { uuid, receipt -> saved += uuid to receipt },
        )
        val model = StagingUploadViewModel(uploader::uploadPending)

        model.send(id)
        runCurrent()
        assertEquals(StagingUploadState(id, error = R.string.staging_upload_failed), model.state.value)
        assertTrue(saved.isEmpty())

        model.send(id)
        model.send(id)
        runCurrent()
        assertTrue(model.state.value.uploading)
        assertEquals(listOf(id to frame.toList(), id to frame.toList()), attempts)
        assertTrue(saved.isEmpty())

        secondResponse.complete("staging receipt")
        runCurrent()
        assertEquals(listOf(id to "staging receipt"), saved)
        assertEquals(StagingUploadState(), model.state.value)
    }

    @Test
    fun foregroundAndBackgroundUploadTheSameQueuedEntryOnlyOnce() = runTest {
        val id = UUID.randomUUID()
        val response = CompletableDeferred<String>()
        var envelope: ByteArray? = byteArrayOf(1, 2, 3)
        var uploads = 0
        val uploader = StagingUploader(
            pendingEnvelope = { envelope },
            upload = { _, _ ->
                uploads++
                response.await()
            },
            saveReceipt = { _, _ -> envelope = null },
        )
        launch { uploader.uploadPending(id) }
        launch { uploader.uploadPending(id) }
        runCurrent()
        assertEquals(1, uploads)

        response.complete("staging receipt")
        runCurrent()
        assertEquals(1, uploads)
    }

    @Test
    fun backgroundRetryIsLimitedToTransientFailures() {
        assertTrue(shouldRetryStagingUpload(IOException(), 0))
        assertTrue(shouldRetryStagingUpload(EnrollmentHttpException(503), 3))
        assertTrue(shouldRetryStagingUpload(EnrollmentHttpException(429), 0))
        assertFalse(shouldRetryStagingUpload(IOException(), 4))
        assertFalse(shouldRetryStagingUpload(EnrollmentHttpException(403), 0))
        assertFalse(shouldRetryStagingUpload(UnavailableQueuedSos(), 0))
        assertFalse(shouldRetryStagingUpload(javax.net.ssl.SSLHandshakeException("Trust failure"), 0))
    }
}
