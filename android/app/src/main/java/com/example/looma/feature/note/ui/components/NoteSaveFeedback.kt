package com.example.looma.feature.note.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_conflict
import com.example.looma.shared.resources.editor_conflict_conflict_copy
import com.example.looma.shared.resources.editor_discard_leave
import com.example.looma.shared.resources.editor_export
import com.example.looma.shared.resources.editor_leave_message
import com.example.looma.shared.resources.editor_leave_title
import com.example.looma.shared.resources.editor_overwrite
import com.example.looma.shared.resources.editor_reload_from_disk
import com.example.looma.shared.resources.editor_retry_save
import com.example.looma.shared.resources.editor_save_failed
import com.example.looma.shared.resources.editor_save_failed_conflict_copy
import com.example.looma.shared.resources.editor_too_large
import com.example.looma.shared.resources.editor_too_large_recovered
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.ErrorBannerAction
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.feature.note.ui.NoteUiState

@Composable
internal fun NoteSaveBanner(
    state: NoteUiState,
    onRetry: () -> Unit,
    onExport: () -> Unit,
    onReload: () -> Unit,
    onOverwrite: () -> Unit,
) {
    val lastShown = remember { LastShownHolder(state) }
    if (state.showSaveBanner) lastShown.value = state
    val shown = lastShown.value
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = state.showSaveBanner,
        enter = expandVertically(motion.defaultSpatialSpec<IntSize>()) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkVertically(motion.fastSpatialSpec<IntSize>()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        SaveBannerContent(
            state = shown,
            onRetry = onRetry,
            onExport = onExport,
            onReload = onReload,
            onOverwrite = onOverwrite,
        )
    }
}

@Composable
private fun SaveBannerContent(
    state: NoteUiState,
    onRetry: () -> Unit,
    onExport: () -> Unit,
    onReload: () -> Unit,
    onOverwrite: () -> Unit,
) {
    val copy = state.conflictCopy
    val copyName = copy?.relativePath?.substringAfterLast('/')
    val message = when {
        state.exceedsSizeLimit && copyName != null -> stringResource(Res.string.editor_too_large_recovered, copyName)
        state.exceedsSizeLimit -> stringResource(Res.string.editor_too_large)
        state.isConflict && copyName != null -> stringResource(Res.string.editor_conflict_conflict_copy, copyName)
        state.isConflict -> stringResource(Res.string.editor_conflict)
        copyName != null -> stringResource(Res.string.editor_save_failed_conflict_copy, copyName)
        else -> stringResource(Res.string.editor_save_failed)
    }
    ErrorBanner(
        message = message,
        modifier = Modifier.padding(horizontal = pageMargin(), vertical = 4.dp),
    ) {
        if (state.exceedsSizeLimit) {
            ErrorBannerAction(label = stringResource(Res.string.editor_export), onClick = onExport)
        }
        if (state.isConflict) {
            ErrorBannerAction(
                label = stringResource(Res.string.editor_reload_from_disk),
                onClick = onReload,
            )
        }
        ErrorBannerAction(
            label = stringResource(actionLabel(state)),
            onClick = if (state.isConflict) onOverwrite else onRetry,
        )
    }
}

@Composable
internal fun NoteLeaveDialog(
    state: NoteUiState,
    onRetry: () -> Unit,
    onOverwrite: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.editor_leave_title)) },
        text = { Text(stringResource(Res.string.editor_leave_message)) },
        confirmButton = {
            TextButton(onClick = if (state.isConflict) onOverwrite else onRetry, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(actionLabel(state)))
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.editor_discard_leave))
            }
        },
    )
}

private fun actionLabel(state: NoteUiState): StringResource =
    if (state.isConflict) Res.string.editor_overwrite else Res.string.editor_retry_save

private class LastShownHolder(var value: NoteUiState)
