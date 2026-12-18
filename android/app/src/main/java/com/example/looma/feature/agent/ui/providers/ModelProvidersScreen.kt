package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.R
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.feature.agent.domain.ProviderConnection

@Composable
internal fun ModelProvidersRoute(
    viewModel: ModelProvidersViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ModelProvidersScreen(
        state = state,
        onAdd = onAdd,
        onEdit = onEdit,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

@Composable
internal fun ModelProvidersScreen(
    state: ModelProvidersUiState,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FeaturePage(
        iconRes = R.drawable.ic_key,
        title = stringResource(R.string.provider_page_hero_title),
        subtitle = stringResource(R.string.provider_page_hero_subtitle),
        modifier = modifier,
        topBar = { scrollBehavior ->
            ProviderTopBar(stringResource(R.string.provider_page_title), onNavigateUp, scrollBehavior)
        },
        actions = {
            FeatureAction(
                text = stringResource(R.string.provider_add),
                onClick = onAdd,
                iconRes = R.drawable.ic_add,
            )
        },
    ) {
        SectionHeader(title = stringResource(R.string.provider_section_connections), first = false)
        when {
            !state.loaded -> Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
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
