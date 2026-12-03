package org.rescuemesh.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun OriginStatusPanel(state: OriginStatusState, onRefresh: (String) -> Unit) {
    var messageId by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.incident_status_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.incident_status_help))
        OutlinedTextField(
            value = messageId,
            onValueChange = { if (it.length <= 64) messageId = it },
            label = { Text(stringResource(R.string.incident_message_id)) },
            enabled = !state.refreshing,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { onRefresh(messageId) }, enabled = !state.refreshing && messageId.isNotBlank()) {
            Text(stringResource(if (state.refreshing) R.string.incident_refreshing else R.string.incident_refresh))
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            state.latest?.let { result ->
                Text(stringResource(R.string.incident_last_status, stringResource(result.phase.label), result.id.toString()))
            }
            state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
    }
}
