package org.rescuemesh.app

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OriginStatusViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun failedRefreshPreservesBackendAcknowledgement() = runTest {
        val id = UUID.randomUUID()
        val acknowledged = OriginIncidentStatus(id, OriginIncidentPhase.ACKNOWLEDGED, 2)
        var offline = false
        val viewModel = OriginStatusViewModel {
            assertEquals(id, it)
            if (offline) throw IOException()
            acknowledged
        }
        viewModel.refresh(id.toString())
        runCurrent()
        assertEquals(OriginStatusState(latest = acknowledged), viewModel.state.value)

        offline = true
        viewModel.refresh(id.toString())
        runCurrent()
        assertEquals(
            OriginStatusState(latest = acknowledged, error = R.string.incident_status_failed),
            viewModel.state.value,
        )
    }

    @Test
    fun invalidMessageIdDoesNotCallBackend() = runTest {
        var called = false
        val viewModel = OriginStatusViewModel {
            called = true
            error("Unexpected status request")
        }
        viewModel.refresh("1-2-3-4-5")
        runCurrent()
        assertFalse(called)
        assertEquals(R.string.incident_invalid_id, viewModel.state.value.error)
    }
}
