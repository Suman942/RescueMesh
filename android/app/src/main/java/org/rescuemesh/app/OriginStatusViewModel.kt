package org.rescuemesh.app

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class OriginIncidentPhase(val wireValue: String, @StringRes val label: Int) {
    RECEIVED("received", R.string.incident_received),
    ACKNOWLEDGED("acknowledged", R.string.incident_acknowledged),
    IN_PROGRESS("in_progress", R.string.incident_in_progress),
    RESOLVED("resolved", R.string.incident_resolved),
    DISMISSED("dismissed", R.string.incident_dismissed),
}

internal data class OriginIncidentStatus(val id: UUID, val phase: OriginIncidentPhase, val version: Int)

internal data class OriginStatusState(
    val latest: OriginIncidentStatus? = null,
    val refreshing: Boolean = false,
    @StringRes val error: Int? = null,
)

internal class OriginStatusViewModel(
    private val fetch: suspend (UUID) -> OriginIncidentStatus,
) : ViewModel() {
    private val mutableState = MutableStateFlow(OriginStatusState())
    val state = mutableState.asStateFlow()
    private var refreshJob: Job? = null

    fun clear() {
        refreshJob?.cancel()
        mutableState.value = OriginStatusState()
    }

    fun refresh(messageId: String) {
        if (state.value.refreshing) return
        val input = messageId.trim()
        val id = runCatching { UUID.fromString(input) }.getOrNull()
        if (id == null || !id.toString().equals(input, ignoreCase = true)) {
            mutableState.value = state.value.copy(error = R.string.incident_invalid_id)
            return
        }
        mutableState.value = state.value.copy(refreshing = true, error = null)
        refreshJob = viewModelScope.launch {
            mutableState.value = try {
                val result = fetch(id)
                val previous = state.value.latest
                require(result.id == id)
                if (previous?.id == id) {
                    require(result.version > previous.version || result == previous)
                }
                OriginStatusState(latest = result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val status = (error as? EnrollmentHttpException)?.status
                state.value.copy(refreshing = false, error = when (status) {
                    401, 403 -> R.string.incident_status_auth_failed
                    404 -> R.string.incident_status_not_found
                    else -> R.string.incident_status_failed
                })
            }
        }
    }
}
