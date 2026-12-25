@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.looma.feature.search.ui.weave

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_more_vert
import com.example.looma.shared.resources.ic_retry
import com.example.looma.shared.resources.ic_sparkle
import com.example.looma.shared.resources.weave_action_failed
import com.example.looma.shared.resources.weave_back
import com.example.looma.shared.resources.weave_changed
import com.example.looma.shared.resources.weave_collapse_all
import com.example.looma.shared.resources.weave_confirm
import com.example.looma.shared.resources.weave_copied_links
import com.example.looma.shared.resources.weave_copy_links
import com.example.looma.shared.resources.weave_empty
import com.example.looma.shared.resources.weave_expand_all
import com.example.looma.shared.resources.weave_hide_linked
import com.example.looma.shared.resources.weave_more_actions
import com.example.looma.shared.resources.weave_retry
import com.example.looma.shared.resources.weave_title
import com.example.looma.shared.resources.weave_unhide_all
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.ErrorBannerAction
import com.example.looma.core.ui.components.rememberExpandedSheetState
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore

@Composable
internal fun WeaveAction(
    host: NoteWeaveHost,
    semantic: SemanticSearchPort,
    feedback: WeaveFeedbackStore,
    noteIndex: NoteIndex,
    onOpenNote: (NoteId, PassageAnchor?) -> Unit,
    onOpenSemanticSettings: () -> Unit,
) {
    val noteId = host.currentNoteId
    val factory = remember(noteId, semantic, feedback, noteIndex) {
        WeaveViewModel.factory(
            noteId = noteId,
            semantic = semantic,
            feedback = feedback,
            noteIndex = noteIndex,
        )
    }
    val viewModel: WeaveViewModel = viewModel(
        key = "weave:${noteId.vaultId.value}:${noteId.path.relativePath}",
        factory = factory,
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    IconButton(onClick = { viewModel.open(host) }, shapes = IconButtonDefaults.shapes()) {
        Icon(
            painter = painterResource(Res.drawable.ic_sparkle),
            contentDescription = stringResource(Res.string.weave_title),
        )
    }
    if (!uiState.visible) return

    val context = LocalContext.current
    val sheetState = rememberExpandedSheetState()
    val expandedOverridesState = rememberUpdatedState(uiState.expandedOverrides)
    val allExpandedState = rememberUpdatedState(uiState.allExpanded)

    ModalBottomSheet(
        onDismissRequest = viewModel::dismiss,
        sheetState = sheetState,
        containerColor = LoomaTokens.colors.sheet,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header", contentType = "header") {
                WeaveSheetHeader(
                    sheet = uiState.sheet,
                    allExpanded = uiState.allExpanded,
                    onBack = viewModel::closePreview,
                    onRefresh = { viewModel.refresh(host) },
                    onToggleAllExpanded = viewModel::toggleAllExpanded,
                    onCopyLinks = {
                        val ready = uiState.sheet as? WeaveSheetState.Ready
                        val items = ready?.suggestions?.items.orEmpty()
                        if (items.isNotEmpty()) {
                            val payload = items.joinToString("\n") { "- [[${it.reference}]]" }
                            context.getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText("links", payload))
                            viewModel.markCopied()
                        }
                    },
                    onUnhideAll = viewModel::unhideAll,
                )
            }

            if (uiState.sheet !is WeaveSheetState.Preview) {
                item(key = "filters", contentType = "filters") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = uiState.excludeLinked,
                            onClick = viewModel::toggleExcludeLinked,
                            label = { Text(stringResource(Res.string.weave_hide_linked)) },
                            shapes = FilterChipDefaults.shapes(),
                        )
                    }
                }
            }

            when (val current = uiState.sheet) {
                WeaveSheetState.Loading -> item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        DelayedLoadingIndicator(loading = true)
                    }
                }

                WeaveSheetState.Failed -> item(key = "failed", contentType = "failed") {
                    ErrorBanner(message = stringResource(Res.string.weave_changed)) {
                        ErrorBannerAction(
                            label = stringResource(Res.string.weave_retry),
                            onClick = { viewModel.refresh(host) },
                        )
                    }
                }

                is WeaveSheetState.Ready -> {
                    item(key = "semantic-status", contentType = "semantic-status") {
                        SemanticStatusBanner(
                            status = current.suggestions.semanticStatus,
                            onAction = {
                                viewModel.dismiss()
                                onOpenSemanticSettings()
                            },
                        )
                    }
                    if (uiState.copiedNotice) {
                        item(key = "copied-notice", contentType = "copied-notice") {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(Res.string.weave_copied_links),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    if (current.actionError) {
                        item(key = "action-error", contentType = "action-error") {
                            ErrorBanner(message = stringResource(Res.string.weave_action_failed)) {
                                ErrorBannerAction(
                                    label = stringResource(Res.string.weave_retry),
                                    onClick = { viewModel.refresh(host) },
                                )
                            }
                        }
                    }
                    if (current.suggestions.items.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            Text(
                                text = stringResource(Res.string.weave_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(
                            items = current.suggestions.items,
                            key = { "suggestion:${it.targetId.path.relativePath}" },
                            contentType = { "suggestion" },
                        ) { item ->
                            val isExpandedProvider = remember(item.targetId) {
                                { expandedOverridesState.value[item.targetId] ?: allExpandedState.value }
                            }
                            WeaveSuggestionCard(
                                item = item,
                                isExpandedProvider = isExpandedProvider,
                                onToggleExpand = { viewModel.toggleItemExpanded(item.targetId) },
                                onTogglePin = { viewModel.togglePin(item.targetId) },
                                onHide = { viewModel.hide(item.targetId) },
                                onOpenNote = {
                                    viewModel.dismiss()
                                    onOpenNote(item.targetId, item.anchor)
                                },
                                onPreviewInsert = { viewModel.openPreview(item) },
                            )
                        }
                    }
                }

                is WeaveSheetState.Preview -> {
                    if (current.actionError) {
                        item(key = "preview-error", contentType = "preview-error") {
                            ErrorBanner(message = stringResource(Res.string.weave_action_failed)) {
                                ErrorBannerAction(
                                    label = stringResource(Res.string.weave_retry),
                                    onClick = { viewModel.refresh(host) },
                                )
                            }
                        }
                    }
                    item(key = "preview", contentType = "preview") {
                        WeaveInsertPreview(
                            proposal = current.proposal,
                            applying = current.applying,
                            onBack = viewModel::closePreview,
                            onConfirm = { viewModel.confirmInsert(host) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeaveSheetHeader(
    sheet: WeaveSheetState,
    allExpanded: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAllExpanded: () -> Unit,
    onCopyLinks: () -> Unit,
    onUnhideAll: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (sheet is WeaveSheetState.Preview) {
            IconButton(
                onClick = onBack,
                enabled = !sheet.applying,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_back),
                    contentDescription = stringResource(Res.string.weave_back),
                )
            }
            Text(
                text = stringResource(Res.string.weave_confirm),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            return
        }

        val ready = sheet as? WeaveSheetState.Ready
        var sheetMenuOpen by remember { mutableStateOf(false) }

        Text(
            text = stringResource(Res.string.weave_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onRefresh,
            enabled = sheet !is WeaveSheetState.Loading,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_retry),
                contentDescription = stringResource(Res.string.weave_retry),
            )
        }
        Box {
            IconButton(
                onClick = { sheetMenuOpen = true },
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_more_vert),
                    contentDescription = stringResource(Res.string.weave_more_actions),
                )
            }
            val hasUnhide = ready != null && ready.suggestions.hiddenCount > 0
            val itemCount = if (hasUnhide) 3 else 2
            DropdownMenuPopup(
                expanded = sheetMenuOpen,
                onDismissRequest = { sheetMenuOpen = false },
            ) {
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                    DropdownMenuItem(
                        shape = MenuDefaults.itemShape(0, itemCount).shape,
                        text = {
                            Text(
                                stringResource(
                                    if (allExpanded) {
                                        Res.string.weave_collapse_all
                                    } else {
                                        Res.string.weave_expand_all
                                    },
                                ),
                            )
                        },
                        onClick = {
                            onToggleAllExpanded()
                            sheetMenuOpen = false
                        },
                    )
                    DropdownMenuItem(
                        shape = MenuDefaults.itemShape(1, itemCount).shape,
                        text = { Text(stringResource(Res.string.weave_copy_links)) },
                        enabled = ready != null && ready.suggestions.items.isNotEmpty(),
                        onClick = {
                            onCopyLinks()
                            sheetMenuOpen = false
                        },
                    )
                    if (hasUnhide) {
                        DropdownMenuItem(
                            shape = MenuDefaults.itemShape(2, itemCount).shape,
                            text = {
                                Text(
                                    stringResource(
                                        Res.string.weave_unhide_all,
                                        ready.suggestions.hiddenCount,
                                    ),
                                )
                            },
                            onClick = {
                                sheetMenuOpen = false
                                onUnhideAll()
                            },
                        )
                    }
                }
            }
        }
    }
}
