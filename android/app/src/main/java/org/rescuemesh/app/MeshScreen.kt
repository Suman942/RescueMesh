package org.rescuemesh.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import org.rescuemesh.sdk.Peer
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.SessionPhase
import org.rescuemesh.sdk.TransportState

@Composable
internal fun MeshScreen(
    state: TransportState,
    displayName: String,
    feedback: MeshFeedback?,
    delivery: DrillDelivery?,
    receipt: DrillReceipt?,
    onSendDemo: (String, SosCategory) -> Unit,
    onRetryDemo: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenPermissions: () -> Unit,
    onConnect: (String) -> Unit,
    onConfirm: (String, Boolean) -> Unit,
    onDisconnect: (String) -> Unit,
    enrollmentContent: @Composable () -> Unit,
    incidentContent: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var drillCategory by rememberSaveable { mutableStateOf<SosCategory?>(null) }
    var drillPeerId by rememberSaveable { mutableStateOf<String?>(null) }
    val drillPeer = state.peers.firstOrNull { it.id == drillPeerId && it.phase == PeerPhase.CONNECTED }
    LaunchedEffect(drillPeer) {
        if (drillPeer == null) drillPeerId = null
    }
    if (drillPeer != null) {
        AlertDialog(
            onDismissRequest = { drillPeerId = null },
            title = { Text(stringResource(R.string.mesh_drill_category)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CategoryPicker(drillCategory) { drillCategory = it }
                }
            },
            confirmButton = {
                val category = drillCategory
                if (category != null) {
                    TextButton(onClick = {
                        drillPeerId = null
                        onSendDemo(drillPeer.id, category)
                    }) {
                        Text(stringResource(R.string.mesh_send_demo, drillPeer.displayName))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { drillPeerId = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { BrandHeader() }
        item {
            Text(
                stringResource(R.string.mesh_title),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() },
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(when (state.session) {
                            SessionPhase.IDLE -> R.string.mesh_stopped
                            SessionPhase.STARTING -> R.string.mesh_starting
                            SessionPhase.ACTIVE -> R.string.mesh_active
                        }),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Text(stringResource(R.string.mesh_alias_caption, displayName))
                    Text(stringResource(R.string.mesh_foreground_help), style = MaterialTheme.typography.bodySmall)
                    if (state.session == SessionPhase.IDLE) {
                        Button(onClick = onStart, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.mesh_start))
                        }
                    } else {
                        OutlinedButton(onClick = onStop, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.mesh_stop))
                        }
                    }
                }
            }
        }
        val message = state.error ?: (feedback as? MeshFeedback.TransportError)?.message
        if (feedback == MeshFeedback.PermissionDenied || message != null) {
            item {
                Surface(
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            if (feedback == MeshFeedback.PermissionDenied) {
                                stringResource(R.string.mesh_permission_required)
                            } else message.orEmpty(),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        if (feedback == MeshFeedback.PermissionDenied) {
                            TextButton(onClick = onStart) {
                                Text(stringResource(R.string.mesh_retry_permissions))
                            }
                            TextButton(onClick = onOpenPermissions) {
                                Text(stringResource(R.string.location_app_settings))
                            }
                        }
                    }
                }
            }
        }
        if (delivery != null || receipt != null) item {
            DrillDeliveryStatus(delivery, receipt, state, onConnect, onRetryDemo)
        }
        item {
            Text(
                stringResource(R.string.mesh_peers_heading),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (state.peers.isEmpty()) {
            item {
                Text(stringResource(
                    if (state.session == SessionPhase.IDLE) R.string.mesh_empty_stopped else R.string.mesh_empty_active,
                ), color = colors.onSurfaceVariant)
            }
        } else {
            items(state.peers, key = { it.id }) { peer ->
                PeerCard(peer, onConnect, onConfirm, onDisconnect) { drillPeerId = it }
            }
        }
        item {
            Text(
                stringResource(R.string.mesh_demo_help),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        item { enrollmentContent() }
        item { incidentContent() }
    }
}

@Composable
private fun DrillDeliveryStatus(
    delivery: DrillDelivery?,
    receipt: DrillReceipt?,
    state: TransportState,
    onConnect: (String) -> Unit,
    onSendDemo: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                stringResource(R.string.mesh_delivery_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (delivery != null) {
                Text(
                    stringResource(R.string.mesh_drill_outgoing, stringResource(delivery.category.label), delivery.peerName),
                    style = MaterialTheme.typography.titleSmall,
                )
                val peer = state.peers.firstOrNull { it.id == delivery.peerId }
                val connected = peer?.phase == PeerPhase.CONNECTED
                val label = when {
                    delivery.phase == DrillSendPhase.SAVED_BY_PEER -> R.string.mesh_demo_saved_peer
                    connected -> R.string.mesh_demo_waiting
                    else -> R.string.mesh_demo_waiting_disconnected
                }
                Text(stringResource(label, delivery.peerName))
                if (delivery.phase == DrillSendPhase.WAITING) {
                    if (connected) {
                        TextButton(onClick = { onSendDemo(delivery.peerId) }) {
                            Text(stringResource(R.string.mesh_retry_drill, delivery.peerName))
                        }
                    } else if (peer?.phase == PeerPhase.DISCOVERED) {
                        TextButton(onClick = { onConnect(delivery.peerId) }) {
                            Text(stringResource(R.string.mesh_reconnect, delivery.peerName))
                        }
                    }
                }
            }
            if (receipt != null) {
                Text(
                    stringResource(R.string.mesh_drill_incoming, stringResource(receipt.category.label), receipt.peerName),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(stringResource(if (receipt.saved) R.string.mesh_demo_saved_local else R.string.mesh_demo_save_failed))
            }
            Text(
                stringResource(R.string.mesh_demo_server_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PeerCard(
    peer: Peer,
    onConnect: (String) -> Unit,
    onConfirm: (String, Boolean) -> Unit,
    onDisconnect: (String) -> Unit,
    onSendDemo: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(peer.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(when (peer.phase) {
                    PeerPhase.DISCOVERED -> R.string.mesh_peer_nearby
                    PeerPhase.CONNECTING -> R.string.mesh_peer_connecting
                    PeerPhase.VERIFYING -> R.string.mesh_peer_verifying
                    PeerPhase.CONNECTED -> R.string.mesh_peer_connected
                }),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            when (peer.phase) {
                PeerPhase.DISCOVERED -> TextButton(onClick = { onConnect(peer.id) }) {
                    Text(stringResource(R.string.mesh_connect, peer.displayName))
                }
                PeerPhase.CONNECTING -> Unit
                PeerPhase.VERIFYING -> {
                    val code = peer.verificationCode?.takeIf(String::isNotBlank)
                    if (code != null) {
                        Text(stringResource(R.string.mesh_compare_code, code), style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { onConfirm(peer.id, true) }) {
                            Text(stringResource(R.string.mesh_codes_match))
                        }
                    } else {
                        Text(stringResource(R.string.mesh_missing_code))
                    }
                    TextButton(onClick = { onConfirm(peer.id, false) }) {
                        Text(stringResource(R.string.mesh_reject))
                    }
                }
                PeerPhase.CONNECTED -> {
                    OutlinedButton(onClick = { onSendDemo(peer.id) }) {
                        Text(stringResource(R.string.mesh_send_demo, peer.displayName))
                    }
                    TextButton(onClick = { onDisconnect(peer.id) }) {
                        Text(stringResource(R.string.mesh_disconnect, peer.displayName))
                    }
                }
            }
        }
    }
}
