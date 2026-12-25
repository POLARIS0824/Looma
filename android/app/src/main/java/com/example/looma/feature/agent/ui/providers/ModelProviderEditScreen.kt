package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.dialog_save
import com.example.looma.shared.resources.ic_add
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_more_vert
import com.example.looma.shared.resources.ic_retry
import com.example.looma.shared.resources.nav_back
import com.example.looma.shared.resources.provider_add_title
import com.example.looma.shared.resources.provider_edit_add_model
import com.example.looma.shared.resources.provider_edit_add_model_hint
import com.example.looma.shared.resources.provider_edit_api_key
import com.example.looma.shared.resources.provider_edit_base_url
import com.example.looma.shared.resources.provider_edit_copy_name
import com.example.looma.shared.resources.provider_edit_delete
import com.example.looma.shared.resources.provider_edit_delete_message
import com.example.looma.shared.resources.provider_edit_delete_title
import com.example.looma.shared.resources.provider_edit_duplicate
import com.example.looma.shared.resources.provider_edit_fetch
import com.example.looma.shared.resources.provider_edit_models
import com.example.looma.shared.resources.provider_edit_models_empty
import com.example.looma.shared.resources.provider_edit_more
import com.example.looma.shared.resources.provider_edit_name
import com.example.looma.shared.resources.provider_edit_preset
import com.example.looma.shared.resources.provider_edit_protocol
import com.example.looma.shared.resources.provider_edit_test
import com.example.looma.shared.resources.provider_edit_title
import com.example.looma.shared.resources.provider_key_unavailable
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.components.SectionHeaderDefaults
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol

@Composable
internal fun ModelProviderEditRoute(
    viewModel: ModelProviderEditViewModel,
    onDuplicated: (String) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val copyName = stringResource(Res.string.provider_edit_copy_name, viewModel.name.text.toString().trim())
    ModelProviderEditScreen(
        state = state,
        name = viewModel.name,
        baseUrl = viewModel.baseUrl,
        apiKey = viewModel.apiKey,
        manualModel = viewModel.manualModel,
        onSelectPreset = viewModel::selectPreset,
        onSelectProtocol = viewModel::selectProtocol,
        onToggleModel = viewModel::setModelEnabled,
        onAddModel = viewModel::addManualModel,
        onFetchModels = viewModel::fetchModels,
        onTest = viewModel::test,
        onSave = { viewModel.save(onNavigateUp) },
        onDuplicate = { viewModel.duplicate(copyName, onDuplicated) },
        onDelete = { viewModel.delete(onNavigateUp) },
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

@Composable
internal fun ModelProviderEditScreen(
    state: ModelProviderEditUiState,
    name: TextFieldState,
    baseUrl: TextFieldState,
    apiKey: TextFieldState,
    manualModel: TextFieldState,
    onSelectPreset: (ProviderPreset) -> Unit,
    onSelectProtocol: (ProviderProtocol) -> Unit,
    onToggleModel: (String, Boolean) -> Unit,
    onAddModel: () -> Unit,
    onFetchModels: () -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        DeleteConnectionDialog(
            name = name.text.toString(),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    val checking = state.status == ConnectionStatus.CHECKING
    val scrollState = rememberScrollState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(scrollState)
    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.saved) Res.string.provider_edit_title else Res.string.provider_add_title,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_arrow_back),
                            contentDescription = stringResource(Res.string.nav_back),
                        )
                    }
                },
                actions = {
                    if (state.saved) {
                        OverflowMenu(onDuplicate = onDuplicate, onDelete = { confirmDelete = true })
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = PageMaxWidth)
                .fillMaxWidth()
                .padding(start = pageMargin(), end = pageMargin(), bottom = 24.dp),
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(top = 8.dp),
            ) {
                ProviderTextField(state = name, label = stringResource(Res.string.provider_edit_name))
                SectionHeader(title = stringResource(Res.string.provider_edit_preset), first = false)
                PresetChips(selected = state.preset, onSelect = onSelectPreset)
                if (state.preset.selectableProtocol) {
                    SectionHeader(title = stringResource(Res.string.provider_edit_protocol), first = false)
                    ProtocolChips(selected = state.protocol, onSelect = onSelectProtocol)
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProviderTextField(
                        state = baseUrl,
                        label = stringResource(Res.string.provider_edit_base_url),
                        placeholder = state.preset.defaultBaseUrl.takeIf { it.isNotEmpty() },
                    )
                    ProviderSecureField(
                        state = apiKey,
                        label = stringResource(Res.string.provider_edit_api_key),
                    )
                }
                if (state.keyUnavailable) {
                    Spacer(Modifier.height(8.dp))
                    ErrorBanner(message = stringResource(Res.string.provider_key_unavailable))
                }
                ModelsHeader(enabled = !checking, onFetch = onFetchModels)
                ModelList(models = state.models, onToggle = onToggleModel)
                AddModelRow(
                    state = manualModel,
                    enabled = !checking,
                    onAdd = onAddModel,
                )
                state.error?.let { error ->
                    Spacer(Modifier.height(12.dp))
                    ErrorBanner(message = providerConfigErrorText(error))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(state.status.statusTextRes()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.status == ConnectionStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().heightIn(min = ButtonDefaults.MediumContainerHeight),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.saved) {
                    FeatureAction(
                        text = stringResource(Res.string.provider_edit_test),
                        onClick = onTest,
                        style = FeatureActionStyle.Tonal,
                        enabled = !checking,
                    )
                } else {
                    FeatureAction(
                        text = stringResource(Res.string.dialog_cancel),
                        onClick = onNavigateUp,
                        style = FeatureActionStyle.Tonal,
                    )
                }
                FeatureAction(
                    text = stringResource(Res.string.dialog_save),
                    onClick = onSave,
                    enabled = !checking,
                )
            }
        }
    }
}

@Composable
private fun ProviderSecureField(state: TextFieldState, label: String) {
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        labelPosition = TextFieldLabelPosition.Inside(),
        shape = OutlinedTextFieldDefaults.roundedShape,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun OverflowMenu(onDuplicate: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }, shapes = IconButtonDefaults.shapes()) {
        Icon(
            painter = painterResource(Res.drawable.ic_more_vert),
            contentDescription = stringResource(Res.string.provider_edit_more),
        )
    }
    DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.provider_edit_duplicate)) },
                shape = MenuDefaults.itemShape(0, 2).shape,
                onClick = {
                    expanded = false
                    onDuplicate()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.provider_edit_delete)) },
                shape = MenuDefaults.itemShape(1, 2).shape,
                onClick = {
                    expanded = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun PresetChips(selected: ProviderPreset, onSelect: (ProviderPreset) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProviderPreset.entries.forEach { preset ->
            val isSelected = preset == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(preset) },
                label = { Text(stringResource(preset.labelRes())) },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun ProtocolChips(selected: ProviderProtocol, onSelect: (ProviderProtocol) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProviderProtocol.entries.forEach { protocol ->
            val isSelected = protocol == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(protocol) },
                label = { Text(stringResource(protocol.labelRes())) },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun ModelsHeader(enabled: Boolean, onFetch: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = SectionHeaderDefaults.GroupGap,
                bottom = SectionHeaderDefaults.ContentGap,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionHeader(
            title = stringResource(Res.string.provider_edit_models),
            modifier = Modifier.weight(1f),
            parentSpacing = SectionHeaderDefaults.ContentGap,
        )
        val height = ButtonDefaults.ExtraSmallContainerHeight
        FilledTonalButton(
            onClick = onFetch,
            enabled = enabled,
            modifier = Modifier.heightIn(min = height),
            shapes = ButtonDefaults.shapesFor(height),
            contentPadding = ButtonDefaults.contentPaddingFor(height),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_retry),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
            )
            Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(height)))
            Text(stringResource(Res.string.provider_edit_fetch), style = ButtonDefaults.textStyleFor(height))
        }
    }
}

@Composable
private fun ModelList(models: List<ProviderModel>, onToggle: (String, Boolean) -> Unit) {
    if (models.isEmpty()) {
        Text(
            text = stringResource(Res.string.provider_edit_models_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        models.forEachIndexed { index, model ->
            SegmentedListItem(
                onClick = { onToggle(model.id, !model.enabled) },
                shapes = ListItemDefaults.segmentedShapes(index, models.size),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(model.enabled)
                    },
                trailingContent = { Switch(checked = model.enabled, onCheckedChange = null) },
            ) {
                Text(model.id)
            }
        }
    }
}

@Composable
private fun AddModelRow(
    state: TextFieldState,
    enabled: Boolean,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            state = state,
            enabled = enabled,
            placeholder = { Text(stringResource(Res.string.provider_edit_add_model_hint)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = OutlinedTextFieldDefaults.roundedShape,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onAdd,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_add),
                contentDescription = stringResource(Res.string.provider_edit_add_model),
            )
        }
    }
}

@Composable
private fun DeleteConnectionDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.provider_edit_delete_title)) },
        text = { Text(stringResource(Res.string.provider_edit_delete_message, name)) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(
                    text = stringResource(Res.string.provider_edit_delete),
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
