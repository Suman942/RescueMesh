package org.rescuemesh.app

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class StagingUploadState(
    val requestId: UUID? = null,
    val uploading: Boolean = false,
    @StringRes val error: Int? = null,
)

internal class StagingUploadViewModel(
    private val uploadPending: suspend (UUID) -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(StagingUploadState())
    val state = mutableState.asStateFlow()

    fun send(id: UUID) {
        if (mutableState.value.uploading) return
        mutableState.value = StagingUploadState(id, uploading = true)
        viewModelScope.launch {
            try {
                uploadPending(id)
                mutableState.value = StagingUploadState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = StagingUploadState(
                    requestId = id,
                    error = if (error is UnavailableQueuedSos) R.string.staging_upload_unavailable
                    else R.string.staging_upload_failed,
                )
            }
        }
    }
}
