package org.rescuemesh.app

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SosCategory(@StringRes val label: Int) {
    MEDICAL(R.string.category_medical), EVACUATION(R.string.category_evacuation),
    SUPPLIES(R.string.category_supplies), OTHER(R.string.category_other),
}

enum class RescueTab { SOS, HISTORY }

data class TestSos(
    val id: UUID,
    val category: SosCategory,
    val note: String,
    val createdAt: Instant,
)

data class RescueUiState(
    val tab: RescueTab = RescueTab.SOS,
    val category: SosCategory? = null,
    val note: String = "",
    val reviewOpen: Boolean = false,
    val history: List<TestSos> = emptyList(),
)

const val MAX_NOTE_LENGTH = 500

class RescueViewModel(private val saved: SavedStateHandle) : ViewModel() {
    private val mutableState = MutableStateFlow(
        RescueUiState(
            tab = RescueTab.entries.firstOrNull { it.name == saved.get<String>("tab") } ?: RescueTab.SOS,
            category = SosCategory.entries.firstOrNull { it.name == saved.get<String>("category") },
            note = saved.get<String>("note").orEmpty(),
            reviewOpen = saved.get<Boolean>("review") == true,
        ),
    )
    val state = mutableState.asStateFlow()

    fun selectTab(tab: RescueTab) = setState(state.value.copy(tab = tab, reviewOpen = false))

    fun selectCategory(category: SosCategory) = setState(state.value.copy(category = category))

    fun editNote(note: String) {
        if (note.length <= MAX_NOTE_LENGTH) setState(state.value.copy(note = note))
    }

    fun review() {
        if (state.value.category != null) setState(state.value.copy(reviewOpen = true))
    }

    fun dismissReview() = setState(state.value.copy(reviewOpen = false))

    fun saveTestRequest() {
        val current = state.value
        val category = current.category ?: return
        if (!current.reviewOpen) return
        val entry = TestSos(UUID.randomUUID(), category, current.note.trim(), Instant.now())
        setState(RescueUiState(tab = RescueTab.HISTORY, history = listOf(entry) + current.history))
    }

    private fun setState(state: RescueUiState) {
        saved["tab"] = state.tab.name
        saved["category"] = state.category?.name
        saved["note"] = state.note
        saved["review"] = state.reviewOpen
        mutableState.value = state
    }
}
