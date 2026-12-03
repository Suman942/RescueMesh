package org.rescuemesh.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
internal fun EnrollmentPanel(status: EnrollmentStatus, onEnroll: (String, String) -> Unit) {
    val defaultServer = stringResource(R.string.default_staging_url)
    var server by rememberSaveable { mutableStateOf(defaultServer) }
    var invitation by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.enrollment_title), style = MaterialTheme.typography.titleLarge)
        if (status is EnrollmentStatus.Enrolled) {
            Text(stringResource(R.string.enrollment_registered, status.baseUrl, status.certificateExpiry))
        } else {
            val working = status == EnrollmentStatus.Working
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { Text(stringResource(R.string.enrollment_url)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = invitation,
                onValueChange = { if (it.length <= 128) invitation = it },
                label = { Text(stringResource(R.string.enrollment_invite)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onEnroll(server, invitation)
                    invitation = ""
                },
                enabled = !working && server.isNotBlank() && invitation.isNotBlank(),
            ) {
                Text(stringResource(if (working) R.string.enrollment_working else R.string.enrollment_submit))
            }
            if (status is EnrollmentStatus.Failed) {
                Text(
                    stringResource(status.message),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
