package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_add
import com.example.looma.shared.resources.ic_close
import com.example.looma.shared.resources.ic_cloud
import com.example.looma.shared.resources.ic_delete
import com.example.looma.shared.resources.ic_download
import com.example.looma.shared.resources.ic_memory
import com.example.looma.shared.resources.ic_neurology
import com.example.looma.shared.resources.ic_upload_file
import com.example.looma.shared.resources.models_hero_subtitle
import com.example.looma.shared.resources.models_hero_title
import com.example.looma.shared.resources.models_imported_name
import com.example.looma.shared.resources.models_local_cancel
import com.example.looma.shared.resources.models_local_delete
import com.example.looma.shared.resources.models_local_download
import com.example.looma.shared.resources.models_local_downloaded_percent
import com.example.looma.shared.resources.models_local_import
import com.example.looma.shared.resources.models_local_import_detail
import com.example.looma.shared.resources.models_local_import_failed
import com.example.looma.shared.resources.models_local_low_ram_hint
import com.example.looma.shared.resources.models_local_recommended
import com.example.looma.shared.resources.models_local_status_default
import com.example.looma.shared.resources.models_local_status_download_failed
import com.example.looma.shared.resources.models_local_status_download_failed_detail
import com.example.looma.shared.resources.models_local_status_downloading
import com.example.looma.shared.resources.models_local_status_failed
import com.example.looma.shared.resources.models_local_status_importing
import com.example.looma.shared.resources.models_local_status_none
import com.example.looma.shared.resources.models_local_status_none_detail
import com.example.looma.shared.resources.models_local_status_none_title
import com.example.looma.shared.resources.models_local_status_ready
import com.example.looma.shared.resources.models_local_status_ready_detail
import com.example.looma.shared.resources.models_on_device_size
import com.example.looma.shared.resources.models_page_title
import com.example.looma.shared.resources.models_section_on_device
import com.example.looma.shared.resources.provider_add
import com.example.looma.shared.resources.provider_empty
import com.example.looma.shared.resources.provider_model_count
import com.example.looma.shared.resources.provider_note
import com.example.looma.shared.resources.provider_pair
import com.example.looma.shared.resources.provider_section_connections
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureProgress
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.FeatureStatusTone
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.format.formatShortFileSize
import com.example.looma.core.ui.picker.rememberDocumentPicker
import com.example.looma.feature.agent.domain.LocalImportState
import com.example.looma.feature.agent.domain.LocalModelEntry
import com.example.looma.feature.agent.domain.LocalModelState
import com.example.looma.feature.agent.domain.ProviderConnection
import kotlin.math.roundToInt

@Composable
internal fun ModelProvidersRoute(
    viewModel: ModelProvidersViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pickLocalModel = rememberDocumentPicker(
        mimeTypes = listOf("*/*"),
        onPicked = viewModel::importLocal,
    )
    ModelProvidersScreen(
        state = state,
        onAdd = onAdd,
        onEdit = onEdit,
        onSelectLocal = viewModel::selectLocalModel,
        onDownloadLocal = viewModel::downloadLocal,
        onCancelDownloadLocal = viewModel::cancelDownloadLocal,
        onDeleteLocal = viewModel::deleteLocal,
        onImportLocal = pickLocalModel,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

@Composable
internal fun ModelProvidersScreen(
    state: ModelProvidersUiState,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onSelectLocal: (String) -> Unit,
    onDownloadLocal: (String) -> Unit,
    onCancelDownloadLocal: (String) -> Unit,
    onDeleteLocal: (String) -> Unit,
    onImportLocal: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val importing = state.localImport == LocalImportState.Running
    FeaturePage(
        iconRes = Res.drawable.ic_neurology,
        title = stringResource(Res.string.models_hero_title),
        subtitle = stringResource(Res.string.models_hero_subtitle),
        modifier = modifier,
        topBar = { scrollBehavior ->
            ProviderTopBar(stringResource(Res.string.models_page_title), onNavigateUp, scrollBehavior)
        },
        actions = {
            if (state.localModelsSupported) {
                FeatureAction(
                    text = stringResource(Res.string.models_local_import),
                    onClick = onImportLocal,
                    style = FeatureActionStyle.Tonal,
                    enabled = !importing,
                    iconRes = Res.drawable.ic_upload_file,
                )
            }
            FeatureAction(
                text = stringResource(Res.string.provider_add),
                onClick = onAdd,
                iconRes = Res.drawable.ic_add,
            )
        },
    ) {
        if (state.localModelsSupported) {
            SectionHeader(title = stringResource(Res.string.models_section_on_device), first = true)
            FeatureStatusCard(status = localModelStatus(state))
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                state.localModels.forEachIndexed { index, entry ->
                    LocalModelItem(
                        entry = entry,
                        index = index,
                        count = state.localModels.size,
                        selected = entry.id == state.selectedLocalModelId,
                        onSelect = { onSelectLocal(entry.id) },
                        onDownload = { onDownloadLocal(entry.id) },
                        onCancelDownload = { onCancelDownloadLocal(entry.id) },
                        onDelete = { onDeleteLocal(entry.id) },
                    )
                }
            }
        }

        SectionHeader(
            title = stringResource(Res.string.provider_section_connections),
            first = !state.localModelsSupported,
        )
        when {
            !state.loaded -> Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DelayedLoadingIndicator(loading = true, size = 32.dp)
            }
            state.connections.isEmpty() -> Text(
                text = stringResource(Res.string.provider_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                state.connections.forEachIndexed { index, connection ->
                    ConnectionItem(
                        connection = connection,
                        index = index,
                        count = state.connections.size,
                        onClick = { onEdit(connection.id) },
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(Res.string.provider_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun LocalModelEntry.displayName(): String =
    name.ifBlank { stringResource(Res.string.models_imported_name) }

@Composable
private fun localModelStatus(state: ModelProvidersUiState): FeatureStatus {
    val downloading = state.localModels.firstOrNull { it.state is LocalModelState.Downloading }
    val selected = state.localModels.firstOrNull {
        it.id == state.selectedLocalModelId && it.state == LocalModelState.Ready
    }
    val ready = state.localModels.firstOrNull { it.state == LocalModelState.Ready }
    val failed = state.localModels.firstOrNull { it.state == LocalModelState.Failed }
    return when {
        state.localImport == LocalImportState.Running -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_importing),
            title = stringResource(Res.string.models_imported_name),
            detail = stringResource(Res.string.models_local_import_detail),
            progress = FeatureProgress.Indeterminate,
        )
        state.localImport == LocalImportState.Failed -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_failed),
            title = stringResource(Res.string.models_imported_name),
            detail = stringResource(Res.string.models_local_import_failed),
            tone = FeatureStatusTone.Error,
        )
        downloading != null -> {
            val fraction = (downloading.state as LocalModelState.Downloading).fraction
            FeatureStatus(
                label = stringResource(Res.string.models_local_status_downloading),
                title = downloading.displayName(),
                detail = stringResource(Res.string.models_local_downloaded_percent, (fraction * 100).roundToInt()),
                progress = FeatureProgress.Determinate(fraction),
            )
        }
        failed != null -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_download_failed),
            title = failed.displayName(),
            detail = stringResource(Res.string.models_local_status_download_failed_detail),
            tone = FeatureStatusTone.Error,
        )
        selected != null -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_default),
            title = selected.displayName(),
            detail = stringResource(
                Res.string.models_on_device_size,
                formatShortFileSize(selected.sizeBytes),
            ),
        )
        ready != null -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_ready),
            title = ready.displayName(),
            detail = stringResource(Res.string.models_local_status_ready_detail),
        )
        else -> FeatureStatus(
            label = stringResource(Res.string.models_local_status_none),
            title = stringResource(Res.string.models_local_status_none_title),
            detail = stringResource(Res.string.models_local_status_none_detail),
        )
    }
}

@Composable
private fun LocalModelItem(
    entry: LocalModelEntry,
    index: Int,
    count: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val ready = entry.state == LocalModelState.Ready
    val name = entry.displayName()
    val size = formatShortFileSize(entry.sizeBytes)
    val baseDescription = entry.description?.let { stringResource(Res.string.provider_pair, size, it) } ?: size
    val supportingText = if (!entry.fitsDevice) {
        stringResource(Res.string.provider_pair, baseDescription, stringResource(Res.string.models_local_low_ram_hint))
    } else {
        baseDescription
    }
    SegmentedListItem(
        selected = ready && selected,
        onClick = if (ready) onSelect else onDownload,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        enabled = ready || entry.state == LocalModelState.NotDownloaded || entry.state == LocalModelState.Failed,
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().semantics { if (ready) role = Role.RadioButton },
        leadingContent = {
            Icon(painter = painterResource(Res.drawable.ic_memory), contentDescription = null)
        },
        supportingContent = { Text(supportingText) },
        trailingContent = {
            when (val modelState = entry.state) {
                LocalModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_delete),
                            contentDescription = stringResource(Res.string.models_local_delete, name),
                        )
                    }
                    RadioButton(selected = selected, onClick = null)
                }
                LocalModelState.NotDownloaded, LocalModelState.Failed -> IconButton(
                    onClick = onDownload,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_download),
                        contentDescription = stringResource(Res.string.models_local_download, name),
                    )
                }
                is LocalModelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularWavyProgressIndicator(
                        progress = { modelState.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.size(24.dp),
                    )
                    IconButton(onClick = onCancelDownload, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = stringResource(Res.string.models_local_cancel, name),
                        )
                    }
                }
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.recommended) {
                Spacer(Modifier.size(8.dp))
                Badge(
                    text = stringResource(Res.string.models_local_recommended),
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}

@Composable
private fun ConnectionItem(
    connection: ProviderConnection,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val models = connection.models.count { it.enabled }
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
        leadingContent = {
            Icon(painter = painterResource(Res.drawable.ic_cloud), contentDescription = null)
        },
        supportingContent = {
            Text(
                stringResource(
                    Res.string.provider_pair,
                    stringResource(connection.preset.labelRes()),
                    pluralStringResource(Res.plurals.provider_model_count, models, models),
                ),
            )
        },
        trailingContent = { ConnectionStatusBadge(connection.status) },
    ) {
        Text(connection.name)
    }
}
