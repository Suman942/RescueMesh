package org.rescuemesh.app

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RescueViewModelTest {
    @Test
    fun reviewRequiresCategoryAndConfirmAddsOnlyOneEntry() {
        val viewModel = RescueViewModel(SavedStateHandle())

        viewModel.review()
        assertFalse(viewModel.state.value.reviewOpen)
        viewModel.selectCategory(SosCategory.MEDICAL)
        viewModel.editNote("  Test note  ")
        viewModel.review()
        assertTrue(viewModel.state.value.reviewOpen)
        viewModel.saveTestRequest()
        viewModel.saveTestRequest()

        val state = viewModel.state.value
        assertEquals(RescueTab.HISTORY, state.tab)
        assertEquals("Test note", state.history.single().note)
        assertFalse(state.reviewOpen)
        assertEquals("", state.note)
    }

    @Test
    fun restoringDraftDoesNotCreateAHistoryEntry() {
        val viewModel = RescueViewModel(SavedStateHandle(mapOf(
            "category" to SosCategory.SUPPLIES.name,
            "note" to "Water",
            "review" to true,
        )))

        val state = viewModel.state.value
        assertEquals(SosCategory.SUPPLIES, state.category)
        assertEquals("Water", state.note)
        assertTrue(state.reviewOpen)
        assertTrue(state.history.isEmpty())
    }
}
