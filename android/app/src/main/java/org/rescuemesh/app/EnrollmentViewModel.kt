package org.rescuemesh.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.net.URISyntaxException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface EnrollmentStatus {
    data object NotEnrolled : EnrollmentStatus
    data object Working : EnrollmentStatus
    data object Resetting : EnrollmentStatus
    data class Enrolled(val baseUrl: String, val certificateExpiry: String) : EnrollmentStatus
    data class Failed(val message: Int) : EnrollmentStatus
}

internal class EnrollmentViewModel(
    saved: EnrollmentStatus.Enrolled?,
    val configuredServer: () -> String?,
    val canReset: () -> Boolean,
    private val enrollDevice: suspend (String, String?) -> EnrollmentStatus.Enrolled,
    private val resetDevice: suspend () -> Unit,
) : ViewModel() {
    constructor(enrollment: DeviceEnrollment) : this(
        enrollment.saved(), enrollment::configuredServer, enrollment::canReset,
        enrollment::enroll, enrollment::reset,
    )

    private val mutableStatus = MutableStateFlow<EnrollmentStatus>(saved ?: EnrollmentStatus.NotEnrolled)
    val status = mutableStatus.asStateFlow()

    fun reset(prepare: suspend () -> Unit, finish: () -> Unit) {
        if (isBusy() || !canReset()) return
        mutableStatus.value = EnrollmentStatus.Resetting
        viewModelScope.launch {
            val result = try {
                prepare()
                resetDevice()
                EnrollmentStatus.NotEnrolled
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                EnrollmentStatus.Failed(R.string.enrollment_reset_failed)
            } finally {
                finish()
            }
            mutableStatus.value = result
        }
    }

    private fun isBusy() =
        status.value == EnrollmentStatus.Working || status.value == EnrollmentStatus.Resetting

    fun enrollAutomatically(baseUrl: String) = enroll(baseUrl, null)

    fun enroll(baseUrl: String, invitation: String?) {
        if (isBusy() || status.value is EnrollmentStatus.Enrolled ||
            status.value == EnrollmentStatus.Failed(R.string.enrollment_reset_failed)) return
        mutableStatus.value = EnrollmentStatus.Working
        viewModelScope.launch {
            mutableStatus.value = try {
                enrollDevice(baseUrl.trim(), invitation?.trim())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                EnrollmentStatus.Failed(when (error) {
                    is URISyntaxException, is IllegalArgumentException -> R.string.enrollment_invalid
                    is EnrollmentServerMismatch -> R.string.enrollment_server_mismatch
                    is EnrollmentHttpException -> when (error.status) {
                        403, 404 -> if (invitation == null) R.string.enrollment_auto_closed else R.string.enrollment_invite_failed
                        409 -> R.string.enrollment_conflict
                        429 -> if (invitation == null) R.string.enrollment_auto_full else R.string.enrollment_failed
                        else -> R.string.enrollment_failed
                    }
                    else -> R.string.enrollment_failed
                })
            }
        }
    }
}
