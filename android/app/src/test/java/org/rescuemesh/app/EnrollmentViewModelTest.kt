package org.rescuemesh.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EnrollmentViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val server = "https://staging.example"
    private val registration = EnrollmentStatus.Enrolled(server, "2026-12-11T00:00:00Z")

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun resetWaitsForMeshStopAndAllowsAutomaticEnrollmentWithSavedServer() = runTest {
        val meshStopped = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val viewModel = EnrollmentViewModel(
            registration, { server }, { true },
            enrollDevice = { url ->
                assertEquals(server, url)
                events += "enroll"
                registration
            },
            resetDevice = { events += "clear local identity" },
            defaultServer = "https://default.example",
        )

        viewModel.reset(
            prepare = {
                meshStopped.await()
                events += "mesh stopped"
            },
            finish = { events += "reset finished" },
        )
        viewModel.enrollAutomatically()
        runCurrent()
        assertEquals(EnrollmentStatus.Resetting, viewModel.status.value)
        assertEquals(emptyList<String>(), events)

        meshStopped.complete(Unit)
        runCurrent()
        assertEquals(listOf("mesh stopped", "clear local identity", "reset finished"), events)
        assertEquals(EnrollmentStatus.NotEnrolled, viewModel.status.value)

        viewModel.enrollAutomatically()
        runCurrent()
        assertEquals(registration, viewModel.status.value)
        assertEquals("enroll", events.last())
    }

    @Test
    fun failedResetBlocksEnrollmentAndCanBeRetried() = runTest {
        var attempts = 0
        var finishes = 0
        val viewModel = EnrollmentViewModel(
            registration, { server }, { true },
            enrollDevice = { error("Enrollment must stay blocked") },
            resetDevice = { if (++attempts == 1) error("Keystore unavailable") },
            defaultServer = server,
        )

        viewModel.reset(prepare = {}, finish = { finishes++ })
        runCurrent()
        assertEquals(EnrollmentStatus.Failed(R.string.enrollment_reset_failed), viewModel.status.value)
        viewModel.enrollAutomatically()
        assertEquals(EnrollmentStatus.Failed(R.string.enrollment_reset_failed), viewModel.status.value)

        viewModel.reset(prepare = {}, finish = { finishes++ })
        runCurrent()
        assertEquals(EnrollmentStatus.NotEnrolled, viewModel.status.value)
        assertEquals(2, finishes)
    }

    @Test
    fun freshInstallationUsesBuildServerForOneTapEnrollment() = runTest {
        val viewModel = EnrollmentViewModel(
            null, { null }, { false },
            enrollDevice = { url ->
                assertEquals(server, url)
                registration
            },
            resetDevice = { error("Reset was not requested") },
            defaultServer = server,
        )

        viewModel.enrollAutomatically()
        runCurrent()
        assertEquals(registration, viewModel.status.value)
    }

    @Test
    fun missingBuildServerShowsConfigurationErrorWithoutMakingRequest() = runTest {
        val viewModel = EnrollmentViewModel(
            null, { null }, { false },
            enrollDevice = { error("Enrollment requires a server") },
            resetDevice = { error("Reset was not requested") },
            defaultServer = "",
        )

        viewModel.enrollAutomatically()
        runCurrent()
        assertEquals(EnrollmentStatus.Failed(R.string.enrollment_server_missing), viewModel.status.value)
    }
}
