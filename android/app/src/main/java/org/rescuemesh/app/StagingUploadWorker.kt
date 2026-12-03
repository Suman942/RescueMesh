package org.rescuemesh.app

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException

class StagingUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(SOS_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return Result.failure()
        val app = applicationContext as RescueMeshApplication
        return try {
            app.stagingUploader.uploadPending(id)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (shouldRetryStagingUpload(error, runAttemptCount)) Result.retry() else Result.failure()
        }
    }

    internal companion object {
        private const val SOS_ID = "sos_id"

        fun enqueue(workManager: WorkManager, id: String) {
            val request = OneTimeWorkRequestBuilder<StagingUploadWorker>()
                .setInputData(workDataOf(SOS_ID to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork("staging-upload-$id", ExistingWorkPolicy.KEEP, request)
        }
    }
}

internal fun shouldRetryStagingUpload(error: Exception, attempt: Int): Boolean {
    if (attempt >= 4) return false
    return when (error) {
        is EnrollmentHttpException -> error.status == 408 || error.status == 429 || error.status in 500..599
        is SSLHandshakeException, is SSLPeerUnverifiedException -> false
        is IOException -> true
        else -> false
    }
}
