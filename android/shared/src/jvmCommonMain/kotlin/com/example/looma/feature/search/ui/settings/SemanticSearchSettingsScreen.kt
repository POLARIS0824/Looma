package com.example.looma.feature.search.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_sparkle
import com.example.looma.shared.resources.nav_back
import com.example.looma.shared.resources.semantic_index_partial
import com.example.looma.shared.resources.settings_semantic_action_failed
import com.example.looma.shared.resources.settings_semantic_background_work
import com.example.looma.shared.resources.settings_semantic_build_index
import com.example.looma.shared.resources.settings_semantic_delete_confirm
import com.example.looma.shared.resources.settings_semantic_delete_confirm_message
import com.example.looma.shared.resources.settings_semantic_delete_confirm_title
import com.example.looma.shared.resources.settings_semantic_delete_model
import com.example.looma.shared.resources.settings_semantic_download
import com.example.looma.shared.resources.settings_semantic_download_cancelled
import com.example.looma.shared.resources.settings_semantic_download_failed
import com.example.looma.shared.resources.settings_semantic_download_queued
import com.example.looma.shared.resources.settings_semantic_downloading
import com.example.looma.shared.resources.settings_semantic_http_api_key
import com.example.looma.shared.resources.settings_semantic_http_base_url
import com.example.looma.shared.resources.settings_semantic_http_base_url_hint
import com.example.looma.shared.resources.settings_semantic_http_details
import com.example.looma.shared.resources.settings_semantic_http_dimensions
import com.example.looma.shared.resources.settings_semantic_http_model_id
import com.example.looma.shared.resources.settings_semantic_http_model_id_hint
import com.example.looma.shared.resources.settings_semantic_http_model_ready
import com.example.looma.shared.resources.settings_semantic_http_save
import com.example.looma.shared.resources.settings_semantic_http_save_failed
import com.example.looma.shared.resources.settings_semantic_http_saved
import com.example.looma.shared.resources.settings_semantic_http_section
import com.example.looma.shared.resources.settings_semantic_http_status_unconfigured
import com.example.looma.shared.resources.settings_semantic_http_test
import com.example.looma.shared.resources.settings_semantic_http_test_failed
import com.example.looma.shared.resources.settings_semantic_http_testing
import com.example.looma.shared.resources.settings_semantic_index
import com.example.looma.shared.resources.settings_semantic_index_cancelled
import com.example.looma.shared.resources.settings_semantic_index_checking
import com.example.looma.shared.resources.settings_semantic_index_failed
import com.example.looma.shared.resources.settings_semantic_index_idle
import com.example.looma.shared.resources.settings_semantic_index_not_built
import com.example.looma.shared.resources.settings_semantic_index_preparing
import com.example.looma.shared.resources.settings_semantic_index_queued
import com.example.looma.shared.resources.settings_semantic_index_ready
import com.example.looma.shared.resources.settings_semantic_index_unavailable
import com.example.looma.shared.resources.settings_semantic_indexing
import com.example.looma.shared.resources.settings_semantic_intro
import com.example.looma.shared.resources.settings_semantic_intro_title
import com.example.looma.shared.resources.settings_semantic_model
import com.example.looma.shared.resources.settings_semantic_model_details
import com.example.looma.shared.resources.settings_semantic_model_ready
import com.example.looma.shared.resources.settings_semantic_model_size
import com.example.looma.shared.resources.settings_semantic_retry
import com.example.looma.shared.resources.settings_semantic_status_failed
import com.example.looma.shared.resources.settings_semantic_status_ready
import com.example.looma.shared.resources.settings_semantic_status_unavailable
import com.example.looma.shared.resources.settings_semantic_step
import com.example.looma.shared.resources.settings_semantic_title
import com.example.looma.shared.resources.settings_semantic_unsupported
import com.example.looma.shared.resources.settings_semantic_update_index
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureProgress
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.FeatureStatusTone
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.format.formatFileSize
import com.example.looma.core.ui.platform.rememberNotificationPermissionRequester
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.search.data.semantic.EmbeddingModelCatalog
import com.example.looma.feature.search.data.semantic.SemanticWorkState

@Immutable
internal data class SemanticOperationUiState(
    val status: SemanticWorkState?,
    val action: SemanticSettingsAction,
)

@Immutable
internal data class SemanticSearchSettingsUiState(
    val supported: Boolean,
    val bundledModelDownloads: Boolean = true,
    val httpEmbeddingSupported: Boolean = false,
    val httpEmbedding: LocalHttpEmbeddingUiState = LocalHttpEmbeddingUiState(),
    val vaultName: String,
    val model: SemanticOperationUiState,
    val index: SemanticOperationUiState,
)

private val SemanticWorkState?.active: Boolean
    get() = this == SemanticWorkState.Queued || this is SemanticWorkState.Running

private val SemanticWorkState?.retryable: Boolean
    get() = this == SemanticWorkState.Cancelled || this == SemanticWorkState.Failed

@Composable
fun SemanticSearchSettingsRoute(
    viewModel: SemanticSearchSettingsViewModel,
    vaultName: String,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val modelStatus by viewModel.model.status.collectAsStateWithLifecycle()
    val modelAction by viewModel.model.action.collectAsStateWithLifecycle()
    val indexStatus by viewModel.index.status.collectAsStateWithLifecycle()
    val indexAction by viewModel.index.action.collectAsStateWithLifecycle()
    val httpEmbedding by viewModel.httpEmbedding.collectAsStateWithLifecycle()

    val requestNotifications = rememberNotificationPermissionRequester()

    SemanticSearchSettingsScreen(
        state = SemanticSearchSettingsUiState(
            supported = viewModel.supported,
            bundledModelDownloads = viewModel.bundledModelDownloads,
            httpEmbeddingSupported = viewModel.httpEmbeddingSupported,
            httpEmbedding = httpEmbedding,
            vaultName = vaultName,
            model = SemanticOperationUiState(status = modelStatus, action = modelAction),
            index = SemanticOperationUiState(status = indexStatus, action = indexAction),
        ),
        embeddingBaseUrl = viewModel.embeddingBaseUrl,
        embeddingModelId = viewModel.embeddingModelId,
        embeddingApiKey = viewModel.embeddingApiKey,
        embeddingDimensions = viewModel.embeddingDimensions,
        onStartModel = {
            viewModel.model.enqueue()
            requestNotifications()
        },
        onCancelModel = viewModel.model::cancel,
        onDeleteModel = viewModel.model::delete,
        onStartIndex = {
            viewModel.index.enqueue()
            requestNotifications()
        },
        onCancelIndex = viewModel.index::cancel,
        onTestHttpEmbedding = viewModel::testEmbeddingEndpoint,
        onSaveHttpEmbedding = viewModel::saveEmbeddingEndpoint,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

@Composable
internal fun SemanticSearchSettingsScreen(
    state: SemanticSearchSettingsUiState,
    embeddingBaseUrl: TextFieldState = remember { TextFieldState() },
    embeddingModelId: TextFieldState = remember { TextFieldState() },
    embeddingApiKey: TextFieldState = remember { TextFieldState() },
    embeddingDimensions: TextFieldState = remember { TextFieldState() },
    onStartModel: () -> Unit,
    onCancelModel: () -> Unit,
    onDeleteModel: () -> Unit,
    onStartIndex: () -> Unit,
    onCancelIndex: () -> Unit,
    onTestHttpEmbedding: () -> Unit = {},
    onSaveHttpEmbedding: () -> Unit = {},
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formattedModelSize = formatFileSize(EmbeddingModelCatalog.MODEL.bytes)
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    if (showDeleteConfirm) {
        ConfirmDeleteModelDialog(
            modelSize = formattedModelSize,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteModel()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    val available = state.supported && state.model.status != SemanticWorkState.Unavailable
    val failed = state.model.action == SemanticSettingsAction.Failed ||
        state.index.action == SemanticSettingsAction.Failed

    FeaturePage(
        iconRes = Res.drawable.ic_sparkle,
        title = stringResource(Res.string.settings_semantic_intro_title),
        subtitle = stringResource(Res.string.settings_semantic_intro),
        modifier = modifier,
        topBar = { scrollBehavior ->
            TopAppBar(
                title = { Text(stringResource(Res.string.settings_semantic_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_arrow_back),
                            contentDescription = stringResource(Res.string.nav_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        actions = {
            if (available) {
                SemanticActions(
                    state = state,
                    onStartModel = onStartModel,
                    onCancelModel = onCancelModel,
                    onRequestDeleteModel = { showDeleteConfirm = true },
                    onStartIndex = onStartIndex,
                    onCancelIndex = onCancelIndex,
                )
            }
        },
    ) {
        FeatureStatusCard(
            status = semanticStatus(state, formattedModelSize),
            loading = state.supported && state.model.status == null,
        )
        if (failed) {
            Text(
                text = stringResource(Res.string.settings_semantic_action_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp, start = 4.dp, end = 4.dp),
            )
        }
        if (available && state.httpEmbeddingSupported) {
            SectionHeader(title = stringResource(Res.string.settings_semantic_http_section))
            LocalHttpEmbeddingSection(
                state = state.httpEmbedding,
                baseUrl = embeddingBaseUrl,
                modelId = embeddingModelId,
                apiKey = embeddingApiKey,
                dimensions = embeddingDimensions,
                onTest = onTestHttpEmbedding,
                onSave = onSaveHttpEmbedding,
            )
        }
        if (available) {
            Spacer(Modifier.height(24.dp))
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        if (state.httpEmbeddingSupported) {
                            Res.string.settings_semantic_http_details
                        } else {
                            Res.string.settings_semantic_model_details
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(Res.string.settings_semantic_background_work),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun semanticStatus(
    state: SemanticSearchSettingsUiState,
    formattedModelSize: String,
): FeatureStatus? {
    if (!state.supported) return unavailableSemanticStatus()
    val model = state.model.status ?: return null
    return when (model) {
        SemanticWorkState.Unavailable -> unavailableSemanticStatus()
        SemanticWorkState.Ready -> indexStatus(state.vaultName, state.index.status, state.httpEmbeddingSupported)
        else -> if (state.httpEmbeddingSupported) {
            httpModelStatus()
        } else {
            modelStatus(model, formattedModelSize)
        }
    }
}

@Composable
private fun httpModelStatus(): FeatureStatus = FeatureStatus(
    label = stringResource(Res.string.settings_semantic_step, 1, 2),
    title = stringResource(Res.string.settings_semantic_http_section),
    detail = stringResource(Res.string.settings_semantic_http_status_unconfigured),
)

@Composable
private fun unavailableSemanticStatus(): FeatureStatus = FeatureStatus(
    label = stringResource(Res.string.settings_semantic_status_unavailable),
    title = stringResource(Res.string.settings_semantic_model),
    detail = stringResource(Res.string.settings_semantic_unsupported),
    tone = FeatureStatusTone.Error,
)

@Composable
private fun modelStatus(model: SemanticWorkState, modelSize: String): FeatureStatus {
    val step = stringResource(Res.string.settings_semantic_step, 1, 2)
    val title = stringResource(Res.string.settings_semantic_model)
    return when (model) {
        SemanticWorkState.Failed -> FeatureStatus(
            label = stringResource(Res.string.settings_semantic_status_failed),
            title = title,
            detail = stringResource(Res.string.settings_semantic_download_failed),
            tone = FeatureStatusTone.Error,
        )

        SemanticWorkState.Queued -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_download_queued),
            progress = FeatureProgress.Indeterminate,
        )

        is SemanticWorkState.Running -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_downloading, model.completed),
            progress = progressOf(model),
        )

        SemanticWorkState.Cancelled -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_download_cancelled),
        )

        else -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_model_size, modelSize),
        )
    }
}

@Composable
private fun indexStatus(
    vaultName: String,
    index: SemanticWorkState?,
    httpEmbeddingSupported: Boolean,
): FeatureStatus {
    val step = stringResource(Res.string.settings_semantic_step, 2, 2)
    val title = vaultName.ifBlank { stringResource(Res.string.settings_semantic_index) }
    val modelReadyDetail = stringResource(
        if (httpEmbeddingSupported) {
            Res.string.settings_semantic_http_model_ready
        } else {
            Res.string.settings_semantic_model_ready
        },
    )
    return when (index) {
        null -> FeatureStatus(step, title, stringResource(Res.string.settings_semantic_index_checking))
        SemanticWorkState.Unavailable -> FeatureStatus(
            label = stringResource(Res.string.settings_semantic_status_unavailable),
            title = title,
            detail = stringResource(Res.string.settings_semantic_index_unavailable),
            tone = FeatureStatusTone.Error,
        )

        SemanticWorkState.Idle -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_index_not_built),
            note = stringResource(Res.string.settings_semantic_index_idle),
        )

        SemanticWorkState.Queued -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_index_queued),
            progress = FeatureProgress.Indeterminate,
        )

        is SemanticWorkState.Running -> FeatureStatus(
            label = step,
            title = title,
            detail = if (index.total > 0) {
                stringResource(Res.string.settings_semantic_indexing, index.completed, index.total)
            } else {
                stringResource(Res.string.settings_semantic_index_preparing)
            },
            progress = progressOf(index),
        )

        SemanticWorkState.Cancelled -> FeatureStatus(
            label = step,
            title = title,
            detail = stringResource(Res.string.settings_semantic_index_cancelled),
        )

        SemanticWorkState.Failed -> FeatureStatus(
            label = stringResource(Res.string.settings_semantic_status_failed),
            title = title,
            detail = stringResource(Res.string.settings_semantic_index_failed),
            tone = FeatureStatusTone.Error,
        )

        SemanticWorkState.Partial -> FeatureStatus(
            label = stringResource(Res.string.settings_semantic_status_ready),
            title = title,
            detail = modelReadyDetail,
            note = stringResource(Res.string.semantic_index_partial),
        )

        SemanticWorkState.Ready -> FeatureStatus(
            label = stringResource(Res.string.settings_semantic_status_ready),
            title = title,
            detail = modelReadyDetail,
            note = stringResource(Res.string.settings_semantic_index_ready),
        )
    }
}

private fun progressOf(running: SemanticWorkState.Running): FeatureProgress =
    if (running.total > 0) {
        FeatureProgress.Determinate(running.completed.toFloat() / running.total)
    } else {
        FeatureProgress.Indeterminate
    }

@Composable
private fun FlowRowScope.SemanticActions(
    state: SemanticSearchSettingsUiState,
    onStartModel: () -> Unit,
    onCancelModel: () -> Unit,
    onRequestDeleteModel: () -> Unit,
    onStartIndex: () -> Unit,
    onCancelIndex: () -> Unit,
) {
    val model = state.model.status
    val index = state.index.status
    val modelSubmitting = state.model.action == SemanticSettingsAction.Submitting
    val indexSubmitting = state.index.action == SemanticSettingsAction.Submitting
    when {
        model == null -> Unit
        model.active && state.bundledModelDownloads -> FeatureAction(
            text = stringResource(Res.string.dialog_cancel),
            onClick = onCancelModel,
            style = FeatureActionStyle.Tonal,
            enabled = !modelSubmitting,
        )

        model != SemanticWorkState.Ready -> if (state.bundledModelDownloads) {
            FeatureAction(
                text = stringResource(if (model.retryable) Res.string.settings_semantic_retry else Res.string.settings_semantic_download),
                onClick = onStartModel,
                enabled = !modelSubmitting,
            )
        }

        index.active -> FeatureAction(
            text = stringResource(Res.string.dialog_cancel),
            onClick = onCancelIndex,
            style = FeatureActionStyle.Tonal,
            enabled = !indexSubmitting,
        )

        else -> {
            if (state.bundledModelDownloads) {
                FeatureAction(
                    text = stringResource(Res.string.settings_semantic_delete_model),
                    onClick = onRequestDeleteModel,
                    style = FeatureActionStyle.Tonal,
                    enabled = !modelSubmitting && !indexSubmitting,
                )
            }
            if (index != null && index != SemanticWorkState.Unavailable) {
                FeatureAction(
                    text = stringResource(
                        when {
                            index.retryable -> Res.string.settings_semantic_retry
                            index == SemanticWorkState.Partial || index == SemanticWorkState.Ready -> Res.string.settings_semantic_update_index
                            else -> Res.string.settings_semantic_build_index
                        },
                    ),
                    onClick = onStartIndex,
                    enabled = !indexSubmitting && !modelSubmitting,
                )
            }
        }
    }
}

@Composable
private fun LocalHttpEmbeddingSection(
    state: LocalHttpEmbeddingUiState,
    baseUrl: TextFieldState,
    modelId: TextFieldState,
    apiKey: TextFieldState,
    dimensions: TextFieldState,
    onTest: () -> Unit,
    onSave: () -> Unit,
) {
    val busy = state.testing || state.saving
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            state = baseUrl,
            label = { Text(stringResource(Res.string.settings_semantic_http_base_url)) },
            placeholder = { Text(stringResource(Res.string.settings_semantic_http_base_url_hint)) },
            labelPosition = TextFieldLabelPosition.Inside(),
            shape = OutlinedTextFieldDefaults.roundedShape,
            lineLimits = TextFieldLineLimits.SingleLine,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = modelId,
            label = { Text(stringResource(Res.string.settings_semantic_http_model_id)) },
            placeholder = { Text(stringResource(Res.string.settings_semantic_http_model_id_hint)) },
            labelPosition = TextFieldLabelPosition.Inside(),
            shape = OutlinedTextFieldDefaults.roundedShape,
            lineLimits = TextFieldLineLimits.SingleLine,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedSecureTextField(
            state = apiKey,
            label = { Text(stringResource(Res.string.settings_semantic_http_api_key)) },
            labelPosition = TextFieldLabelPosition.Inside(),
            shape = OutlinedTextFieldDefaults.roundedShape,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = dimensions,
            label = { Text(stringResource(Res.string.settings_semantic_http_dimensions)) },
            labelPosition = TextFieldLabelPosition.Inside(),
            shape = OutlinedTextFieldDefaults.roundedShape,
            lineLimits = TextFieldLineLimits.SingleLine,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onTest,
                enabled = !busy && baseUrl.text.toString().isNotBlank() && modelId.text.toString().isNotBlank(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    stringResource(
                        if (state.testing) {
                            Res.string.settings_semantic_http_testing
                        } else {
                            Res.string.settings_semantic_http_test
                        },
                    ),
                )
            }
            Button(
                onClick = onSave,
                enabled = !busy,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.settings_semantic_http_save))
            }
        }
        state.testStatus?.let { result ->
            Text(
                text = result.message.ifBlank {
                    stringResource(Res.string.settings_semantic_http_test_failed)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (result.ok) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (state.savedNotice) {
            Text(
                text = stringResource(Res.string.settings_semantic_http_saved),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else if (state.saveFailed) {
            Text(
                text = stringResource(Res.string.settings_semantic_http_save_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ConfirmDeleteModelDialog(
    modelSize: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_semantic_delete_confirm_title)) },
        text = { Text(stringResource(Res.string.settings_semantic_delete_confirm_message, modelSize)) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(
                    text = stringResource(Res.string.settings_semantic_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

@Composable
private fun PreviewScreen(
    model: SemanticWorkState,
    index: SemanticWorkState,
) {
    LoomaTheme(dynamicColor = false) {
        SemanticSearchSettingsScreen(
            state = SemanticSearchSettingsUiState(
                supported = true,
                vaultName = "My Notes",
                model = SemanticOperationUiState(model, SemanticSettingsAction.Idle),
                index = SemanticOperationUiState(index, SemanticSettingsAction.Idle),
            ),
            onStartModel = {},
            onCancelModel = {},
            onDeleteModel = {},
            onStartIndex = {},
            onCancelIndex = {},
            onNavigateUp = {},
        )
    }
}

@Preview(name = "未下载", showBackground = true)
@Composable
private fun IdlePreview() = PreviewScreen(SemanticWorkState.Idle, SemanticWorkState.Idle)

@Preview(name = "下载中", showBackground = true)
@Composable
private fun DownloadingPreview() =
    PreviewScreen(SemanticWorkState.Running(completed = 42, total = 100), SemanticWorkState.Idle)

@Preview(name = "待索引", showBackground = true)
@Composable
private fun ModelReadyPreview() = PreviewScreen(SemanticWorkState.Ready, SemanticWorkState.Idle)

@Preview(name = "已就绪", showBackground = true)
@Composable
private fun ReadyPreview() = PreviewScreen(SemanticWorkState.Ready, SemanticWorkState.Ready)
