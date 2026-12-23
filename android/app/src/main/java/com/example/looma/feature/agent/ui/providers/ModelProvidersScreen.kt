package com.example.looma.feature.agent.ui.providers

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.R
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureProgress
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.FeatureStatusTone
import com.example.looma.core.ui.components.SectionHeader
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
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(viewModel::importLocal)
    }
    ModelProvidersScreen(
        state = state,
        onAdd = onAdd,
        onEdit = onEdit,
        onSelectLocal = viewModel::selectLocalModel,
        onDownloadLocal = viewModel::downloadLocal,
        onCancelDownloadLocal = viewModel::cancelDownloadLocal,
        onDeleteLocal = viewModel::deleteLocal,
        onImportLocal = { picker.launch(arrayOf("*/*")) },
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
        iconRes = R.drawable.ic_neurology,
        title = stringResource(R.string.models_hero_title),
        subtitle = stringResource(R.string.models_hero_subtitle),
        modifier = modifier,
        topBar = { scrollBehavior ->
            ProviderTopBar(stringResource(R.string.models_page_title), onNavigateUp, scrollBehavior)
        },
        actions = {
            FeatureAction(
                text = stringResource(R.string.models_local_import),
                onClick = onImportLocal,
                style = FeatureActionStyle.Tonal,
                enabled = !importing,
                iconRes = R.drawable.ic_upload_file,
            )
            FeatureAction(
                text = stringResource(R.string.provider_add),
                onClick = onAdd,
                iconRes = R.drawable.ic_add,
            )
        },
    ) {
        SectionHeader(title = stringResource(R.string.models_section_on_device), first = true)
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

        SectionHeader(title = stringResource(R.string.provider_section_connections), first = false)
        when {
            !state.loaded -> Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DelayedLoadingIndicator(loading = true, size = 32.dp)
            }
            state.connections.isEmpty() -> Text(
                text = stringResource(R.string.provider_empty),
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
            text = stringResource(R.string.provider_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun LocalModelEntry.displayName(): String =
    name.ifBlank { stringResource(R.string.models_imported_name) }

@Composable
private fun localModelStatus(state: ModelProvidersUiState): FeatureStatus {
    val context = LocalContext.current
    val downloading = state.localModels.firstOrNull { it.state is LocalModelState.Downloading }
    val selected = state.localModels.firstOrNull {
        it.id == state.selectedLocalModelId && it.state == LocalModelState.Ready
    }
    val ready = state.localModels.firstOrNull { it.state == LocalModelState.Ready }
    val failed = state.localModels.firstOrNull { it.state == LocalModelState.Failed }
    return when {
        state.localImport == LocalImportState.Running -> FeatureStatus(
            label = stringResource(R.string.models_local_status_importing),
            title = stringResource(R.string.models_imported_name),
            detail = stringResource(R.string.models_local_import_detail),
            progress = FeatureProgress.Indeterminate,
        )
        state.localImport == LocalImportState.Failed -> FeatureStatus(
            label = stringResource(R.string.models_local_status_failed),
            title = stringResource(R.string.models_imported_name),
            detail = stringResource(R.string.models_local_import_failed),
            tone = FeatureStatusTone.Error,
        )
        downloading != null -> {
            val fraction = (downloading.state as LocalModelState.Downloading).fraction
            FeatureStatus(
                label = stringResource(R.string.models_local_status_downloading),
                title = downloading.displayName(),
                detail = stringResource(R.string.models_local_downloaded_percent, (fraction * 100).roundToInt()),
                progress = FeatureProgress.Determinate(fraction),
            )
        }
        failed != null -> FeatureStatus(
            label = stringResource(R.string.models_local_status_download_failed),
            title = failed.displayName(),
            detail = stringResource(R.string.models_local_status_download_failed_detail),
            tone = FeatureStatusTone.Error,
        )
        selected != null -> FeatureStatus(
            label = stringResource(R.string.models_local_status_default),
            title = selected.displayName(),
            detail = stringResource(
                R.string.models_on_device_size,
                Formatter.formatShortFileSize(context, selected.sizeBytes),
            ),
        )
        ready != null -> FeatureStatus(
            label = stringResource(R.string.models_local_status_ready),
            title = ready.displayName(),
            detail = stringResource(R.string.models_local_status_ready_detail),
        )
        else -> FeatureStatus(
            label = stringResource(R.string.models_local_status_none),
            title = stringResource(R.string.models_local_status_none_title),
            detail = stringResource(R.string.models_local_status_none_detail),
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
    val context = LocalContext.current
    val ready = entry.state == LocalModelState.Ready
    val name = entry.displayName()
    val size = Formatter.formatShortFileSize(context, entry.sizeBytes)
    val baseDescription = entry.description?.let { stringResource(R.string.provider_pair, size, it) } ?: size
    val supportingText = if (!entry.fitsDevice) {
        stringResource(R.string.provider_pair, baseDescription, stringResource(R.string.models_local_low_ram_hint))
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
            Icon(painter = painterResource(R.drawable.ic_memory), contentDescription = null)
        },
        supportingContent = { Text(supportingText) },
        trailingContent = {
            when (val modelState = entry.state) {
                LocalModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.models_local_delete, name),
                        )
                    }
                    RadioButton(selected = selected, onClick = null)
                }
                LocalModelState.NotDownloaded, LocalModelState.Failed -> IconButton(
                    onClick = onDownload,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = stringResource(R.string.models_local_download, name),
                    )
                }
                is LocalModelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularWavyProgressIndicator(
                        progress = { modelState.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.size(24.dp),
                    )
                    IconButton(onClick = onCancelDownload, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.models_local_cancel, name),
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
                    text = stringResource(R.string.models_local_recommended),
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
            Icon(painter = painterResource(R.drawable.ic_cloud), contentDescription = null)
        },
        supportingContent = {
            Text(
                stringResource(
                    R.string.provider_pair,
                    stringResource(connection.preset.labelRes()),
                    pluralStringResource(R.plurals.provider_model_count, models, models),
                ),
            )
        },
        trailingContent = { ConnectionStatusBadge(connection.status) },
    ) {
        Text(connection.name)
    }
}
