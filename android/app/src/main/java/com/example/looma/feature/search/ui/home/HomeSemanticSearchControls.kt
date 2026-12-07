package com.example.looma.feature.search.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.core.ui.notecard.NoteGridDefaults

@Composable
internal fun HomeSemanticSearchControls(
    state: SemanticMode,
    onToggle: (Boolean) -> Unit,
    onManage: () -> Unit,
    onRetry: () -> Unit,
) {
    val enabled = state != SemanticMode.Off
    ListItem(
        onClick = { onToggle(!enabled) },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(enabled)
        },
        trailingContent = { Switch(checked = enabled, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) {
        Text(
            text = stringResource(R.string.home_semantic_search),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    val message = when (state) {
        SemanticMode.Off, SemanticMode.Ready -> return
        SemanticMode.Partial -> stringResource(R.string.semantic_index_partial)
        SemanticMode.Updating -> stringResource(R.string.semantic_index_updating)
        SemanticMode.Unsupported -> stringResource(R.string.settings_semantic_unsupported)
        SemanticMode.Checking -> stringResource(R.string.home_semantic_checking)
        SemanticMode.NeedsModel -> stringResource(R.string.home_semantic_model_required)
        SemanticMode.NeedsIndex -> stringResource(R.string.home_semantic_index_required)
        SemanticMode.SearchFailed -> stringResource(R.string.home_semantic_search_failed)
    }
    SearchDelayedContent {
        Column(Modifier.padding(horizontal = NoteGridDefaults.margin(), vertical = 8.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (state) {
                SemanticMode.NeedsModel, SemanticMode.NeedsIndex -> TextButton(
                    onClick = onManage,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.home_semantic_manage))
                }

                SemanticMode.SearchFailed -> TextButton(
                    onClick = onRetry,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.home_semantic_retry))
                }

                else -> Unit
            }
        }
    }
}
