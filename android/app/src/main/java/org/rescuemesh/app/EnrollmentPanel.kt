package org.rescuemesh.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun EnrollmentPanel(
    status: EnrollmentStatus,
    onEnroll: (String, String) -> Unit,
    onEnrollAutomatically: (String) -> Unit,
    configuredServer: String?,
    canReset: Boolean,
    onReset: () -> Unit,
) {
    val defaultServer = stringResource(R.string.default_staging_url)
    val preferredServer = configuredServer ?: defaultServer
    var server by rememberSaveable(defaultServer) { mutableStateOf(preferredServer) }
    LaunchedEffect(preferredServer) {
        if (configuredServer != null || server.isBlank()) server = preferredServer
    }
    var invitation by remember { mutableStateOf("") }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    if (confirmReset && canReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.enrollment_reset_title)) },
            text = { Text(stringResource(R.string.enrollment_reset_confirmation)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    invitation = ""
                    onReset()
                }) { Text(stringResource(R.string.enrollment_reset_title)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.enrollment_title), style = MaterialTheme.typography.titleLarge)
        if (status is EnrollmentStatus.Enrolled) {
            Text(stringResource(R.string.enrollment_registered, status.baseUrl, status.certificateExpiry))
        } else if (status == EnrollmentStatus.Resetting) {
            Text(stringResource(R.string.enrollment_reset_working),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } else {
            val working = status == EnrollmentStatus.Working
            val enrollmentEnabled = !working && status != EnrollmentStatus.Failed(R.string.enrollment_reset_failed)
            if (status == EnrollmentStatus.NotEnrolled) {
                Text(stringResource(R.string.enrollment_not_enrolled),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { Text(stringResource(R.string.enrollment_url)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                enabled = enrollmentEnabled,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onEnrollAutomatically(server) }, enabled = enrollmentEnabled && server.isNotBlank()) {
                Text(stringResource(if (working) R.string.enrollment_working else R.string.enrollment_auto_submit))
            }
            OutlinedTextField(
                value = invitation,
                onValueChange = { if (it.length <= 128) invitation = it },
                label = { Text(stringResource(R.string.enrollment_invite)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = enrollmentEnabled,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = {
                    onEnroll(server, invitation)
                    invitation = ""
                },
                enabled = enrollmentEnabled && server.isNotBlank() && invitation.isNotBlank(),
            ) {
                Text(stringResource(R.string.enrollment_submit))
            }
            if (status is EnrollmentStatus.Failed) {
                Text(
                    stringResource(status.message),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (canReset && status != EnrollmentStatus.Working && status != EnrollmentStatus.Resetting) {
            OutlinedButton(onClick = { confirmReset = true }) {
                Text(stringResource(R.string.enrollment_reset_title))
            }
        }
    }
}

@Composable
internal fun RelayStatusPanel(preparation: RelayPreparation, received: Int, accepted: Int, onPrepare: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.relay_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(when (preparation) {
                RelayPreparation.NEEDS_SETUP -> R.string.relay_setup_help
                RelayPreparation.PREPARING -> R.string.relay_preparing
                RelayPreparation.READY -> R.string.relay_ready
                RelayPreparation.FAILED -> R.string.relay_setup_failed
            }),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (preparation != RelayPreparation.READY) {
            Button(onClick = onPrepare, enabled = preparation != RelayPreparation.PREPARING) {
                Text(stringResource(R.string.relay_prepare))
            }
        }
        Text(androidx.compose.ui.res.pluralStringResource(R.plurals.relay_received_count, received, received))
        if (accepted > 0) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.relay_accepted_count, accepted, accepted))
        }
    }
}
