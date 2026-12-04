package org.rescuemesh.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.net.URISyntaxException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface EnrollmentStatus {
    data object Ready : EnrollmentStatus
    data object Working : EnrollmentStatus
    data class Enrolled(val baseUrl: String, val certificateExpiry: String) : EnrollmentStatus
    data class Failed(val message: Int) : EnrollmentStatus
}

internal class EnrollmentViewModel(private val enrollment: DeviceEnrollment) : ViewModel() {
    private val mutableStatus = MutableStateFlow<EnrollmentStatus>(enrollment.saved() ?: EnrollmentStatus.Ready)
    val status = mutableStatus.asStateFlow()

    fun enrollAutomatically(baseUrl: String) = enroll(baseUrl, null)

    fun enroll(baseUrl: String, invitation: String?) {
        if (mutableStatus.value == EnrollmentStatus.Working || mutableStatus.value is EnrollmentStatus.Enrolled) return
        mutableStatus.value = EnrollmentStatus.Working
        viewModelScope.launch {
            mutableStatus.value = try {
                enrollment.enroll(baseUrl.trim(), invitation?.trim())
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
