package org.rescuemesh.app

import androidx.lifecycle.SavedStateHandle
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RescueViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun reviewRequiresCategoryAndConfirmAddsOnlyOneEntry() = runTest {
        val viewModel = RescueViewModel(SavedStateHandle(), repository)

        viewModel.review()
        assertFalse(viewModel.state.value.reviewOpen)
        viewModel.selectCategory(SosCategory.MEDICAL)
        viewModel.editNote("  Test note  ")
        viewModel.review()
        assertTrue(viewModel.state.value.reviewOpen)
        viewModel.saveTestRequest()
        viewModel.saveTestRequest()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(1, repository.attempts.size)
        assertFalse(repository.attempts.single().isMobileDrill)
        assertEquals(RescueTab.HISTORY, state.tab)
        assertFalse(state.savedLocallyForExpiredEnrollment)
        assertEquals("Test note", (state.history as SosHistory.Ready).items.single().note)
        assertFalse(state.reviewOpen)
        assertEquals("", state.note)
    }

    @Test
    fun mobileDrillReviewSurvivesSavedStateAndConfirmsOnce() = runTest {
        val saved = SavedStateHandle()
        val original = RescueViewModel(saved, repository)
        original.selectCategory(SosCategory.SUPPLIES)
        original.reviewMobileDrill()
        val recreated = RescueViewModel(saved, repository)

        assertTrue(recreated.state.value.mobileDrill)
        recreated.saveTestRequest()
        recreated.saveTestRequest()
        advanceUntilIdle()

        assertTrue(repository.attempts.single().isMobileDrill)
        assertTrue((recreated.state.value.history as SosHistory.Ready).items.single().isMobileDrill)
    }

    @Test
    fun restoringDraftDoesNotCreateAHistoryEntry() = runTest {
        val viewModel = RescueViewModel(SavedStateHandle(mapOf(
            "category" to SosCategory.SUPPLIES.name,
            "note" to "Water",
            "review" to true,
        )), repository)
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(SosCategory.SUPPLIES, state.category)
        assertEquals("Water", state.note)
        assertTrue(state.reviewOpen)
        assertTrue((state.history as SosHistory.Ready).items.isEmpty())
    }

    @Test
    fun relayHistoryShowsAnOlderSavedEnvelopeAndUpdatesAfterStagingAcceptsIt() = runTest {
        val relay = RelayedSosSummary("test-relay-id", null, Long.MAX_VALUE, acceptedByStaging = false)
        repository.relayed.value = listOf(relay)
        val viewModel = RescueViewModel(SavedStateHandle(), repository)
        advanceUntilIdle()
        assertEquals(SosHistory.Ready(emptyList(), listOf(relay)), viewModel.state.value.history)

        val accepted = relay.copy(acceptedByStaging = true)
        repository.relayed.value = listOf(accepted)
        advanceUntilIdle()
        assertEquals(SosHistory.Ready(emptyList(), listOf(accepted)), viewModel.state.value.history)
    }

    @Test
    fun failedSaveKeepsDraftAndRetryUsesSameRequest() = runTest {
        repository.failNextSave = true
        val viewModel = RescueViewModel(SavedStateHandle(), repository)
        viewModel.selectCategory(SosCategory.SUPPLIES)
        viewModel.editNote("Water")
        viewModel.review()
        viewModel.saveTestRequest()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.saveFailed)
        assertTrue(viewModel.state.value.reviewOpen)
        assertEquals("Water", viewModel.state.value.note)
        viewModel.saveTestRequest()
        advanceUntilIdle()

        assertEquals(2, repository.attempts.size)
        assertEquals(repository.attempts[0], repository.attempts[1])
        assertEquals(1, (viewModel.state.value.history as SosHistory.Ready).items.size)
    }

    @Test
    fun attachedGpsFixIsIncludedOnlyIfConfirmedWithTheRequest() = runTest {
        val fix = SosLocation(26.1445, 91.7362, 9f, Instant.parse("2026-12-02T10:00:00Z"))
        val viewModel = RescueViewModel(SavedStateHandle(), repository) {
            LocationAttachment.Attached(fix)
        }
        viewModel.selectCategory(SosCategory.MEDICAL)
        viewModel.captureLocation()
        advanceUntilIdle()
        assertEquals(LocationAttachment.Attached(fix), viewModel.state.value.location)
        assertTrue(repository.attempts.isEmpty())

        viewModel.review()
        viewModel.saveTestRequest()
        advanceUntilIdle()
        assertEquals(fix, repository.attempts.single().location)
    }

    @Test
    fun unavailablePermissionAndRemovedFixDoNotBlockSaving() = runTest {
        val fix = SosLocation(26.1445, 91.7362, 9f, Instant.parse("2026-12-02T10:00:00Z"))
        val viewModel = RescueViewModel(SavedStateHandle(), repository) {
            LocationAttachment.Attached(fix)
        }
        viewModel.selectCategory(SosCategory.OTHER)
        viewModel.locationPermissionUnavailable()
        assertEquals(LocationAttachment.PrecisePermissionRequired, viewModel.state.value.location)
        viewModel.review()
        viewModel.saveTestRequest()
        advanceUntilIdle()
        assertEquals(null, repository.attempts.single().location)

        viewModel.selectTab(RescueTab.SOS)
        viewModel.selectCategory(SosCategory.OTHER)
        viewModel.captureLocation()
        advanceUntilIdle()
        viewModel.removeLocation()
        viewModel.review()
        viewModel.saveTestRequest()
        advanceUntilIdle()
        assertEquals(null, repository.attempts.last().location)
        assertEquals(2, repository.attempts.size)
    }

    @Test
    fun expiredEnrollmentSavesWithoutLocationAndOpensHistoryWithLocalOnlyNotice() = runTest {
        repository.outcome = SosSaveOutcome.SAVED_LOCALLY_EXPIRED_ENROLLMENT
        val viewModel = RescueViewModel(SavedStateHandle(), repository)
        viewModel.selectCategory(SosCategory.MEDICAL)
        viewModel.locationPermissionUnavailable()
        viewModel.review()
        viewModel.saveTestRequest()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(RescueTab.HISTORY, state.tab)
        assertFalse(state.saveFailed)
        assertTrue(state.savedLocallyForExpiredEnrollment)
        assertEquals(null, (state.history as SosHistory.Ready).items.single().location)
    }

    private class FakeRepository : SosRepository {
        private val items = MutableStateFlow(emptyList<TestSos>())
        val relayed = MutableStateFlow(emptyList<RelayedSosSummary>())
        val attempts = mutableListOf<TestSos>()
        var failNextSave = false
        var outcome = SosSaveOutcome.SAVED

        override fun observeHistory() = items
        override fun observeRelayHistory() = relayed

        override suspend fun save(request: TestSos): SosSaveOutcome {
            attempts += request
            if (failNextSave) {
                failNextSave = false
                throw IOException("Local storage unavailable")
            }
            items.value = listOf(request) + items.value
            return outcome
        }
    }
}
