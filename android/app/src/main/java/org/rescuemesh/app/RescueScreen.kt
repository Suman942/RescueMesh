package org.rescuemesh.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

private val PanelShape = RoundedCornerShape(20.dp)
private val TileShape = RoundedCornerShape(14.dp)
private val RadarBackground = Color(0xFF103A33)
private val RadarInk = Color(0xFF9DE0C9)
private val RadarText = Color(0xFFF1FFF7)

@Composable
internal fun RescueScreen(
    state: RescueUiState,
    onTab: (RescueTab) -> Unit,
    onCategory: (SosCategory) -> Unit,
    onNote: (String) -> Unit,
    onReview: () -> Unit,
    onDismissReview: () -> Unit,
    onSave: () -> Unit,
    onRetryHistory: () -> Unit,
    onAttachLocation: () -> Unit,
    onRemoveLocation: () -> Unit,
    onOpenLocationPermissions: () -> Unit,
    onOpenDeviceLocation: () -> Unit,
    stagingUpload: StagingUploadState = StagingUploadState(),
    onStagingUpload: (UUID) -> Unit = {},
    onReviewMobileDrill: () -> Unit = {},
    meshContent: @Composable () -> Unit = {},
) {
    BackHandler(enabled = state.tab != RescueTab.SOS && !state.reviewOpen) { onTab(RescueTab.SOS) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!keyboardVisible) Column {
                if (state.tab == RescueTab.SOS) {
                    Box(
                        Modifier.fillMaxWidth(), contentAlignment = Alignment.Center,
                    ) {
                        Button(
                            onClick = onReview,
                            enabled = state.category != null,
                            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 54.dp),
                            shape = TileShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) { Text(stringResource(R.string.review_sos)) }
                    }
                    TextButton(
                        onClick = onReviewMobileDrill,
                        enabled = state.category != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.review_mobile_drill)) }
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = state.tab == RescueTab.SOS,
                        onClick = { onTab(RescueTab.SOS) },
                        icon = { GlyphMark(Glyph.SIGNAL, MaterialTheme.colorScheme.onSurface) },
                        label = { Text(stringResource(R.string.nav_sos)) },
                    )
                    NavigationBarItem(
                        selected = state.tab == RescueTab.HISTORY,
                        onClick = { onTab(RescueTab.HISTORY) },
                        icon = { GlyphMark(Glyph.HISTORY, MaterialTheme.colorScheme.onSurface) },
                        label = { Text(stringResource(R.string.nav_history)) },
                    )
                    NavigationBarItem(
                        selected = state.tab == RescueTab.MESH,
                        onClick = { onTab(RescueTab.MESH) },
                        icon = { GlyphMark(Glyph.MESH, MaterialTheme.colorScheme.onSurface) },
                        label = { Text(stringResource(R.string.nav_mesh)) },
                    )
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            when (state.tab) {
                RescueTab.SOS ->
                    SosContent(
                        state, onCategory, onNote, onAttachLocation, onRemoveLocation,
                        onOpenLocationPermissions, onOpenDeviceLocation,
                    )
                RescueTab.HISTORY ->
                    HistoryContent(
                        state.history, onRetryHistory, onCreate = { onTab(RescueTab.SOS) },
                        stagingUpload, onStagingUpload, state.savedLocallyForExpiredEnrollment,
                    )
                RescueTab.MESH -> meshContent()
            }
        }
    }

    val reviewCategory = state.category
    if (state.reviewOpen && reviewCategory != null) {
        AlertDialog(
            onDismissRequest = onDismissReview,
            title = { Text(stringResource(if (state.mobileDrill) R.string.review_mobile_drill else R.string.review_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(reviewCategory.label), style = MaterialTheme.typography.titleMedium)
                    if (state.note.isNotBlank()) Text(state.note.trim())
                    val fix = (state.location as? LocationAttachment.Attached)?.fix
                    if (fix == null) Text(stringResource(R.string.location_not_attached))
                    else LocationDetails(fix)
                    Text(stringResource(R.string.review_description))
                    if (state.saveFailed) {
                        Text(
                            stringResource(R.string.save_failed),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = onSave, enabled = !state.saving) {
                    val label = when {
                        state.saving -> R.string.saving_sos
                        state.mobileDrill && state.saveFailed -> R.string.retry_save_mobile_drill
                        state.mobileDrill -> R.string.save_mobile_drill
                        state.saveFailed -> R.string.retry_save_sos
                        else -> R.string.save_sos
                    }
                    Text(
                        stringResource(label),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissReview, enabled = !state.saving) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SosContent(
    state: RescueUiState,
    onCategory: (SosCategory) -> Unit,
    onNote: (String) -> Unit,
    onAttachLocation: () -> Unit,
    onRemoveLocation: () -> Unit,
    onOpenLocationPermissions: () -> Unit,
    onOpenDeviceLocation: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { BrandHeader() }
        item { SosHero() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.category_heading),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                CategoryPicker(state.category, onCategory)
                if (state.category == null) {
                    Text(
                        stringResource(R.string.choose_category),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = state.note,
                onValueChange = onNote,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.note_label)) },
                placeholder = { Text(stringResource(R.string.note_placeholder)) },
                supportingText = { Text(stringResource(R.string.note_count, state.note.length, MAX_NOTE_LENGTH)) },
                shape = TileShape,
                minLines = 2,
                maxLines = 5,
            )
        }
        item {
            LocationCard(
                state.location, onAttachLocation, onRemoveLocation, onOpenLocationPermissions,
                onOpenDeviceLocation,
            )
        }
    }
}

@Composable
private fun LocationCard(
    state: LocationAttachment,
    onAttach: () -> Unit,
    onRemove: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenDeviceLocation: () -> Unit,
) {
    Surface(
        shape = TileShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlyphMark(Glyph.LOCATION, MaterialTheme.colorScheme.onSecondaryContainer)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.location_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    when (state) {
                        is LocationAttachment.Attached -> LocationDetails(state.fix)
                        else -> Text(
                            stringResource(when (state) {
                                LocationAttachment.Finding -> R.string.location_finding
                                LocationAttachment.PrecisePermissionRequired -> R.string.location_permission_needed
                                LocationAttachment.GpsDisabled -> R.string.location_disabled
                                LocationAttachment.FixUnavailable -> R.string.location_fix_unavailable
                                else -> R.string.location_optional_help
                            }),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                when (state) {
                    is LocationAttachment.Attached ->
                        TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_location)) }
                    LocationAttachment.PrecisePermissionRequired -> {
                        TextButton(onClick = onAttach) { Text(stringResource(R.string.retry_location)) }
                        TextButton(onClick = onOpenPermissions) { Text(stringResource(R.string.location_app_settings)) }
                    }
                    LocationAttachment.GpsDisabled -> {
                        TextButton(onClick = onOpenDeviceLocation) { Text(stringResource(R.string.open_location_settings)) }
                        TextButton(onClick = onAttach) { Text(stringResource(R.string.retry_location)) }
                    }
                    LocationAttachment.FixUnavailable ->
                        TextButton(onClick = onAttach) { Text(stringResource(R.string.retry_location)) }
                    else -> TextButton(onClick = onAttach, enabled = state != LocationAttachment.Finding) {
                        Text(stringResource(R.string.attach_location))
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDetails(fix: SosLocation) {
    Text(
        stringResource(R.string.location_coordinates, fix.latitude, fix.longitude),
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.location_accuracy, fix.accuracyMeters),
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.location_captured_at, localTime(fix.capturedAt)),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun BrandHeader() {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(11.dp), color = MaterialTheme.colorScheme.primary) {
            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                GlyphMark(Glyph.SIGNAL, MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(
            stringResource(R.string.app_name), Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Text(
                stringResource(R.string.demo_mode),
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SosHero() {
    Surface(shape = PanelShape, color = RadarBackground, contentColor = RadarText) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp)) {
            val showRadar = maxWidth >= 300.dp && LocalDensity.current.fontScale <= 1.2f
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.sos_title),
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.sos_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = RadarText.copy(alpha = 0.88f),
                    )
                }
                if (showRadar) RadarGraphic(Modifier.size(76.dp))
            }
        }
    }
}

@Composable
internal fun CategoryPicker(selected: SosCategory?, onSelect: (SosCategory) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth >= 308.dp && LocalDensity.current.fontScale < 1.35f) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SosCategory.entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { category ->
                        CategoryTile(category, selected == category, { onSelect(category) }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryTile(category: SosCategory, selected: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onPrimaryContainer else colors.onSurface
    Surface(
        modifier = modifier.clip(TileShape).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        shape = TileShape,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = content,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphMark(category.glyph(), if (selected) content else colors.primary)
            Text(stringResource(category.label), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun HistoryContent(
    history: SosHistory,
    onRetry: () -> Unit,
    onCreate: () -> Unit,
    stagingUpload: StagingUploadState,
    onStagingUpload: (UUID) -> Unit,
    savedLocallyForExpiredEnrollment: Boolean,
) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { BrandHeader() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.history_title), style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.history_description), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (savedLocallyForExpiredEnrollment) {
            item {
                Text(
                    stringResource(R.string.sos_saved_locally_expired_enrollment),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (history == SosHistory.Loading) {
            item { CircularProgressIndicator(Modifier.size(28.dp)) }
        } else if (history == SosHistory.Unavailable) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.history_unavailable),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry_history)) }
                }
            }
        } else if (history is SosHistory.Ready && history.items.isEmpty() && history.relayed.isEmpty()) {
            item {
                Surface(
                    shape = PanelShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlyphMark(Glyph.HISTORY, MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.history_empty_body), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onCreate) { Text(stringResource(R.string.create_sos)) }
                    }
                }
            }
        } else if (history is SosHistory.Ready) {
            items(history.relayed, key = { "relayed-${it.id}" }) { entry -> RelayedSosCard(entry) }
            items(history.items, key = { it.id }) { entry -> HistoryEntry(entry, stagingUpload, onStagingUpload) }
        }
    }
}

@Composable
private fun RelayedSosCard(entry: RelayedSosSummary) {
    Surface(shape = TileShape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.relay_history_title), style = MaterialTheme.typography.titleMedium)
            Text(entry.senderName?.let { stringResource(R.string.mesh_demo_received_from, it) }
                ?: stringResource(R.string.relay_history_unknown_sender))
            SelectionContainer {
                Text(stringResource(R.string.staging_upload_message_id, entry.id))
            }
            Text(
                stringResource(when {
                    entry.acceptedByStaging -> R.string.staging_upload_accepted
                    entry.expiresAtMillis <= Instant.now().toEpochMilli() -> R.string.relay_history_expired
                    else -> R.string.relay_history_waiting
                }),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HistoryEntry(
    entry: TestSos,
    stagingUpload: StagingUploadState,
    onStagingUpload: (UUID) -> Unit,
) {
    Surface(shape = TileShape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphMark(entry.category.glyph(), MaterialTheme.colorScheme.primary)
                Text(stringResource(entry.category.label), style = MaterialTheme.typography.titleMedium)
            }
            Text(localTime(entry.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (entry.note.isNotEmpty()) Text(entry.note, style = MaterialTheme.typography.bodyMedium)
            if (entry.isMobileDrill) Text(stringResource(R.string.mobile_drill))
            entry.location?.let { LocationDetails(it) }
            val status = when {
                entry.drillSavedBy != null -> stringResource(R.string.mesh_demo_saved_peer, entry.drillSavedBy)
                entry.drillReceivedFrom != null -> stringResource(R.string.mesh_demo_received_from, entry.drillReceivedFrom)
                entry.acceptedByStaging -> stringResource(R.string.staging_upload_accepted)
                entry.queuedForMesh -> stringResource(R.string.sos_queued_for_mesh)
                else -> stringResource(R.string.saved_in_demo)
            }
            Text(
                status,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (entry.acceptedByStaging || entry.receivedByPeer) {
                SelectionContainer {
                    Text(stringResource(R.string.staging_upload_message_id, entry.id.toString()))
                }
            }
            if (entry.receivedByPeer) {
                Text(stringResource(R.string.sos_received_by_peer), style = MaterialTheme.typography.labelLarge)
            }
            if (entry.queuedForMesh) {
                val current = stagingUpload.requestId == entry.id
                TextButton(onClick = { onStagingUpload(entry.id) }, enabled = !stagingUpload.uploading) {
                    Text(stringResource(
                        if (current && stagingUpload.uploading) R.string.staging_upload_working
                        else R.string.staging_upload_start,
                    ))
                }
                if (current) stagingUpload.error?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

private fun localTime(instant: java.time.Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault()).format(instant)

private enum class Glyph { SIGNAL, HISTORY, MESH, MEDICAL, EVACUATION, SUPPLIES, OTHER, LOCATION }

private fun SosCategory.glyph() = when (this) {
    SosCategory.MEDICAL -> Glyph.MEDICAL
    SosCategory.EVACUATION -> Glyph.EVACUATION
    SosCategory.SUPPLIES -> Glyph.SUPPLIES
    SosCategory.OTHER -> Glyph.OTHER
}

@Composable
private fun GlyphMark(glyph: Glyph, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        fun point(x: Float, y: Float) = Offset(x * size.width, y * size.height)
        val stroke = Stroke(width = 1.8.dp.toPx())
        fun line(x: Float, y: Float, endX: Float, endY: Float) {
            drawLine(tint, point(x, y), point(endX, endY), stroke.width, StrokeCap.Round)
        }

        when (glyph) {
            Glyph.SIGNAL -> {
                drawCircle(tint, size.width * .38f, style = stroke)
                drawCircle(tint, size.width * .23f, style = stroke)
                drawCircle(tint, size.width * .07f)
            }
            Glyph.HISTORY -> {
                drawCircle(tint, size.width * .36f, style = stroke)
                line(.5f, .31f, .5f, .51f)
                line(.5f, .51f, .65f, .60f)
            }
            Glyph.MESH -> {
                line(.25f, .70f, .50f, .32f)
                line(.50f, .32f, .75f, .70f)
                line(.25f, .70f, .75f, .70f)
                listOf(point(.25f, .70f), point(.50f, .32f), point(.75f, .70f)).forEach {
                    drawCircle(tint, size.width * .095f, it)
                }
            }
            Glyph.MEDICAL -> {
                line(.19f, .5f, .81f, .5f)
                line(.5f, .19f, .5f, .81f)
            }
            Glyph.EVACUATION -> {
                line(.18f, .79f, .79f, .19f)
                line(.49f, .19f, .79f, .19f)
                line(.79f, .19f, .79f, .49f)
            }
            Glyph.SUPPLIES -> {
                drawRect(tint, point(.16f, .22f), Size(size.width * .68f, size.height * .57f), style = stroke)
                line(.36f, .23f, .36f, .43f)
                line(.64f, .23f, .64f, .43f)
                line(.36f, .43f, .64f, .43f)
            }
            Glyph.OTHER -> listOf(.23f, .5f, .77f).forEach { drawCircle(tint, size.width * .065f, point(it, .5f)) }
            Glyph.LOCATION -> {
                val pin = Path().apply {
                    moveTo(point(.5f, .88f).x, point(.5f, .88f).y)
                    cubicTo(size.width * -.23f, size.height * .23f, size.width * .36f, size.height * -.04f, size.width * .5f, size.height * .16f)
                    cubicTo(size.width * .64f, size.height * -.04f, size.width * 1.23f, size.height * .23f, size.width * .5f, size.height * .88f)
                    close()
                }
                drawPath(pin, tint, style = stroke)
                drawCircle(tint, size.width * .10f, point(.5f, .40f))
            }
        }
    }
}

@Composable
private fun RadarGraphic(modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension
        listOf(.46f, .32f, .18f).forEach { radius ->
            drawCircle(RadarInk.copy(alpha = .48f), unit * radius, style = Stroke(1.dp.toPx()))
        }
        drawLine(RadarInk.copy(alpha = .34f), Offset(center.x, unit * .04f), Offset(center.x, unit * .96f))
        drawLine(RadarInk.copy(alpha = .34f), Offset(unit * .04f, center.y), Offset(unit * .96f, center.y))
        drawLine(RadarInk, center, Offset(unit * .83f, unit * .17f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(RadarInk, unit * .044f)
        drawCircle(RadarInk, unit * .034f, Offset(unit * .74f, unit * .28f))
        drawCircle(RadarInk.copy(alpha = .68f), unit * .035f, Offset(unit * .25f, unit * .71f))
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 850)
@Composable
private fun SosPreview() {
    RescueMeshTheme(dark = false) {
        RescueScreen(RescueUiState(category = SosCategory.MEDICAL), {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 850)
@Composable
private fun HistoryPreview() {
    RescueMeshTheme(dark = true) {
        RescueScreen(
            RescueUiState(tab = RescueTab.HISTORY, history = SosHistory.Ready(emptyList())),
            {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
        )
    }
}
