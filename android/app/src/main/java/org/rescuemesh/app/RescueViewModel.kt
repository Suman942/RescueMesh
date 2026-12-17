package org.rescuemesh.app

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class SosCategory(@StringRes val label: Int) {
    MEDICAL(R.string.category_medical), EVACUATION(R.string.category_evacuation),
    SUPPLIES(R.string.category_supplies), OTHER(R.string.category_other),
}

enum class RescueTab { SOS, HISTORY, MESH }

data class TestSos(
    val id: UUID,
    val category: SosCategory,
    val note: String,
    val createdAt: Instant,
    val location: SosLocation? = null,
    val queuedForMesh: Boolean = false,
    val acceptedByStaging: Boolean = false,
    val receivedByPeer: Boolean = false,
    val drillSavedBy: String? = null,
    val drillReceivedFrom: String? = null,
    val isMobileDrill: Boolean = false,
)

data class RescueUiState(
    val tab: RescueTab = RescueTab.SOS,
    val category: SosCategory? = null,
    val note: String = "",
    val reviewOpen: Boolean = false,
    val mobileDrill: Boolean = false,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
    val location: LocationAttachment = LocationAttachment.Idle,
    val history: SosHistory = SosHistory.Loading,
    val savedLocallyForExpiredEnrollment: Boolean = false,
)

sealed interface SosHistory {
    data object Loading : SosHistory
    data object Unavailable : SosHistory
    data class Ready(val items: List<TestSos>, val relayed: List<RelayedSosSummary> = emptyList()) : SosHistory
}

const val MAX_NOTE_LENGTH = 500

class RescueViewModel(
    private val saved: SavedStateHandle,
    private val repository: SosRepository,
    private val locationSource: SosLocationSource = SosLocationSource { LocationAttachment.FixUnavailable },
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        RescueUiState(
            tab = RescueTab.entries.firstOrNull { it.name == saved.get<String>("tab") } ?: RescueTab.SOS,
            category = SosCategory.entries.firstOrNull { it.name == saved.get<String>("category") },
            note = saved.get<String>("note").orEmpty(),
            reviewOpen = saved.get<Boolean>("review") == true,
            mobileDrill = saved.get<Boolean>("mobileDrill") == true,
        ),
    )
    val state = mutableState.asStateFlow()
    private var historyJob: Job? = null
    private var locationJob: Job? = null

    init {
        reloadHistory()
    }

    fun reloadHistory() {
        historyJob?.cancel()
        mutableState.value = state.value.copy(history = SosHistory.Loading)
        historyJob = viewModelScope.launch {
            repository.observeHistory().combine(repository.observeRelayHistory()) { items, relayed ->
                SosHistory.Ready(items, relayed)
            }
                .catch { mutableState.value = state.value.copy(history = SosHistory.Unavailable) }
                .collect { history -> mutableState.value = state.value.copy(history = history) }
        }
    }

    fun selectTab(tab: RescueTab) {
        if (!state.value.saving) {
            if (tab != RescueTab.SOS) stopLocationSearch()
            setState(state.value.copy(tab = tab, reviewOpen = false, saveFailed = false))
        }
    }

    fun selectCategory(category: SosCategory) {
        if (!state.value.saving && state.value.category != category) {
            clearPendingRequest()
            setState(state.value.copy(category = category))
        }
    }

    fun editNote(note: String) {
        if (!state.value.saving && note.length <= MAX_NOTE_LENGTH && state.value.note != note) {
            clearPendingRequest()
            setState(state.value.copy(note = note))
        }
    }

    fun review() = reviewRequest(mobileDrill = false)

    fun reviewMobileDrill() = reviewRequest(mobileDrill = true)

    private fun reviewRequest(mobileDrill: Boolean) {
        if (state.value.category != null && !state.value.saving) {
            stopLocationSearch()
            if (state.value.mobileDrill != mobileDrill) clearPendingRequest()
            setState(state.value.copy(reviewOpen = true, mobileDrill = mobileDrill))
        }
    }

    fun captureLocation() {
        val current = state.value
        if (current.tab != RescueTab.SOS || current.saving || current.reviewOpen ||
            current.location == LocationAttachment.Finding
        ) return
        setState(current.copy(location = LocationAttachment.Finding))
        locationJob = viewModelScope.launch {
            val result = locationSource.capture()
            if (result is LocationAttachment.Attached) clearPendingRequest()
            setState(state.value.copy(location = result))
        }
    }

    fun locationPermissionUnavailable() {
        if (state.value.tab == RescueTab.SOS && !state.value.reviewOpen && !state.value.saving) {
            setState(state.value.copy(location = LocationAttachment.PrecisePermissionRequired))
        }
    }

    fun removeLocation() {
        if (!state.value.saving && state.value.location is LocationAttachment.Attached) {
            clearPendingRequest()
            setState(state.value.copy(location = LocationAttachment.Idle))
        }
    }

    fun stopLocationSearch() {
        if (state.value.location == LocationAttachment.Finding) {
            locationJob?.cancel()
            setState(state.value.copy(location = LocationAttachment.Idle))
        }
    }

    fun dismissReview() {
        if (!state.value.saving) setState(state.value.copy(reviewOpen = false, saveFailed = false))
    }

    fun saveTestRequest() {
        val current = state.value
        val category = current.category ?: return
        if (!current.reviewOpen || current.saving) return
        val requestId = saved.get<String>("requestId")?.let(UUID::fromString) ?: UUID.randomUUID()
        val createdAt = saved.get<Long>("requestTime") ?: Instant.now().toEpochMilli()
        saved["requestId"] = requestId.toString()
        saved["requestTime"] = createdAt
        val entry = TestSos(
            requestId, category, current.note.trim(), Instant.ofEpochMilli(createdAt),
            (current.location as? LocationAttachment.Attached)?.fix,
            isMobileDrill = current.mobileDrill,
        )
        setState(current.copy(saving = true, saveFailed = false))
        viewModelScope.launch {
            try {
                val outcome = repository.save(entry)
                setState(RescueUiState(
                    tab = RescueTab.HISTORY,
                    history = state.value.history,
                    savedLocallyForExpiredEnrollment = outcome == SosSaveOutcome.SAVED_LOCALLY_EXPIRED_ENROLLMENT,
                ))
                clearPendingRequest()
                if (state.value.history == SosHistory.Unavailable) reloadHistory()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                setState(state.value.copy(saving = false, saveFailed = true))
            }
        }
    }

    private fun clearPendingRequest() {
        saved.remove<String>("requestId")
        saved.remove<Long>("requestTime")
    }

    private fun setState(state: RescueUiState) {
        saved["tab"] = state.tab.name
        saved["category"] = state.category?.name
        saved["note"] = state.note
        saved["review"] = state.reviewOpen
        saved["mobileDrill"] = state.mobileDrill
        mutableState.value = state
    }
}
