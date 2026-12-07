@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.trash

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.R
import com.example.looma.core.note.TrashBulkOutcome
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.MessagePage
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.components.rememberDelayedVisibility
import com.example.looma.core.ui.format.formatDateTime
import com.example.looma.core.ui.theme.LoomaTokens

@Composable
fun TrashRoute(
    viewModel: TrashViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    val undoLabel = stringResource(R.string.action_undo)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = formatTrashNotice(message.notice, resources),
            actionLabel = if (message.undo != null) undoLabel else null,
        )
        viewModel.onMessageShown()
        if (result == SnackbarResult.ActionPerformed) {
            message.undo?.let(viewModel::undo)
        }
    }

    TrashScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onNavigateUp = onNavigateUp,
        onRestoreClick = viewModel::restore,
        onAskDelete = viewModel::askDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onRestoreAllClick = viewModel::restoreAll,
        onAskEmpty = viewModel::askEmpty,
        onConfirmEmpty = viewModel::confirmEmpty,
        onDismissConfirm = viewModel::dismissConfirm,
        onRetryClick = viewModel::load,
        modifier = modifier,
    )
}

@Composable
internal fun TrashScreen(
    state: TrashUiState,
    snackbarHostState: SnackbarHostState,
    onNavigateUp: () -> Unit,
    onRestoreClick: (String) -> Unit,
    onAskDelete: (TrashEntry) -> Unit,
    onConfirmDelete: () -> Unit,
    onRestoreAllClick: () -> Unit,
    onAskEmpty: () -> Unit,
    onConfirmEmpty: () -> Unit,
    onDismissConfirm: () -> Unit,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = LoomaTokens.colors.page,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.nav_back),
                        )
                    }
                },
                actions = {
                    if (state.items.isNotEmpty()) {
                        IconButton(
                            onClick = onRestoreAllClick,
                            enabled = state.canBulk,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_restore),
                                contentDescription = stringResource(R.string.trash_restore_all),
                            )
                        }
                        IconButton(
                            onClick = onAskEmpty,
                            enabled = state.canBulk,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = stringResource(R.string.trash_empty_trash),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = LoomaTokens.colors.page,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            when {
                state.isLoading && state.items.isEmpty() -> LoadingPage(Modifier.padding(innerPadding))

                state.loadFailed -> MessagePage(
                    title = stringResource(R.string.trash_load_failed),
                    isError = true,
                    actionLabel = stringResource(R.string.trash_retry),
                    onAction = onRetryClick,
                    modifier = Modifier.padding(innerPadding),
                )

                state.isEmpty -> MessagePage(
                    title = stringResource(R.string.trash_empty),
                    supportingText = stringResource(R.string.trash_empty_hint),
                    modifier = Modifier.padding(innerPadding),
                )

                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding())
                        .consumeWindowInsets(innerPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (state.busy == TrashBusy.Bulk) {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    }
                    val motion = MaterialTheme.motionScheme
                    val restoreLabel = stringResource(R.string.trash_restore)
                    val deleteLabel = stringResource(R.string.trash_delete)
                    LazyColumn(
                        modifier = Modifier.weight(1f).widthIn(max = PageMaxWidth).fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = pageMargin(),
                            end = pageMargin(),
                            top = 8.dp,
                            bottom = innerPadding.calculateBottomPadding() + 8.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = state.items,
                            key = { it.trashId },
                            contentType = { "trash-row" },
                        ) { item ->
                            TrashRow(
                                item = item,
                                isRestoring = state.busy == TrashBusy.Row(item.trashId),
                                actionsEnabled = state.busy == TrashBusy.None,
                                restoreLabel = restoreLabel,
                                deleteLabel = deleteLabel,
                                onRestoreClick = { onRestoreClick(item.trashId) },
                                onDeleteClick = { onAskDelete(item) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = motion.defaultEffectsSpec(),
                                    placementSpec = motion.defaultSpatialSpec(),
                                    fadeOutSpec = motion.fastEffectsSpec(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    when (state.confirm) {
        is TrashConfirm.DeleteOne -> TrashDeleteDialog(
            onConfirm = onConfirmDelete,
            onDismiss = onDismissConfirm,
        )

        TrashConfirm.EmptyTrash -> TrashEmptyDialog(
            noteCount = state.items.size,
            onConfirm = onConfirmEmpty,
            onDismiss = onDismissConfirm,
        )

        null -> Unit
    }
}

@Composable
private fun TrashDeleteDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trash_delete_title)) },
        text = { Text(stringResource(R.string.trash_delete_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(
                    text = stringResource(R.string.trash_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

@Composable
private fun TrashEmptyDialog(
    noteCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trash_empty_confirm_title)) },
        text = {
            Text(pluralStringResource(R.plurals.trash_empty_confirm_message, noteCount, noteCount))
        },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(
                    text = stringResource(R.string.trash_empty_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

@Composable
private fun TrashRow(
    item: TrashEntry,
    isRestoring: Boolean,
    actionsEnabled: Boolean,
    restoreLabel: String,
    deleteLabel: String,
    onRestoreClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formattedDeletedAt = remember(item.deletedAt) { formatDateTime(item.deletedAt) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = LoomaTokens.colors.card),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.trash_original_path, item.originalPath),
                    style = LoomaTokens.type.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.trash_deleted_at, formattedDeletedAt),
                    style = LoomaTokens.type.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier.width(96.dp).height(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (rememberDelayedVisibility(isRestoring)) {
                    LoadingIndicator(Modifier.size(40.dp))
                } else {
                    Row {
                        IconButton(
                            onClick = onRestoreClick,
                            enabled = actionsEnabled,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_restore),
                                contentDescription = restoreLabel,
                            )
                        }
                        IconButton(
                            onClick = onDeleteClick,
                            enabled = actionsEnabled,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = deleteLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTrashNotice(
    notice: TrashNotice,
    resources: Resources,
): String = when (notice) {
    TrashNotice.Restored -> resources.getString(R.string.trash_restored)
    TrashNotice.RestoreFailed -> resources.getString(R.string.trash_restore_failed)
    TrashNotice.Deleted -> resources.getString(R.string.trash_deleted)
    TrashNotice.ActionFailed -> resources.getString(R.string.home_error_action)
    TrashNotice.Undone -> resources.getString(R.string.trash_restore_undone)
    TrashNotice.UndoFailed -> resources.getString(R.string.action_undo_failed)
    is TrashNotice.RestoredAll -> formatRestoreAll(notice.outcome, resources)
    is TrashNotice.Emptied -> emptyTrashFeedback(
        outcome = notice.outcome,
        actionFailedText = resources.getString(R.string.home_error_action),
        fullSuccess = { total ->
            resources.getQuantityString(R.plurals.trash_emptied_count, total, total)
        },
        partial = { succeeded, failed ->
            resources.getString(R.string.trash_empty_partial, succeeded, failed)
        },
    )
}

private fun formatRestoreAll(
    outcome: TrashBulkOutcome,
    resources: Resources,
): String = when {
    outcome.isFullSuccess -> resources.getQuantityString(
        R.plurals.trash_restored_count,
        outcome.total,
        outcome.total,
    )

    else -> resources.getString(
        R.string.trash_bulk_partial,
        outcome.succeeded,
        outcome.failed,
    )
}

internal fun emptyTrashFeedback(
    outcome: TrashBulkOutcome?,
    actionFailedText: String,
    fullSuccess: (Int) -> String,
    partial: (Int, Int) -> String,
): String = when {
    outcome == null || outcome.succeeded == 0 -> actionFailedText
    outcome.isFullSuccess -> fullSuccess(outcome.total)
    else -> partial(outcome.succeeded, outcome.failed)
}
