@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_selection_close
import com.example.looma.shared.resources.home_selection_count
import com.example.looma.shared.resources.home_selection_delete
import com.example.looma.shared.resources.home_selection_info
import com.example.looma.shared.resources.home_selection_move
import com.example.looma.shared.resources.home_selection_rename
import com.example.looma.shared.resources.ic_close
import com.example.looma.shared.resources.ic_delete
import com.example.looma.shared.resources.ic_editor_edit
import com.example.looma.shared.resources.ic_info
import com.example.looma.shared.resources.ic_move
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.TABULAR_FIGURES
import com.example.looma.feature.home.HomeSelection
import com.example.looma.feature.home.HomeSelectionActions

@Composable
internal fun HomeSelectionBar(
    selection: HomeSelection,
    selectedNoteCount: Int,
    actions: HomeSelectionActions,
) {
    val title = when (selection) {
        is HomeSelection.Folder -> selection.folder.name
        is HomeSelection.Notes -> stringResource(Res.string.home_selection_count, selectedNoteCount)
        HomeSelection.None -> ""
    }
    val showRename = when (selection) {
        is HomeSelection.Folder -> true
        is HomeSelection.Notes -> selectedNoteCount == 1
        HomeSelection.None -> false
    }
    val showInfo = selection is HomeSelection.Notes && selectedNoteCount == 1
    val onRenameClick = if (selection is HomeSelection.Folder) actions.onRenameFolderClick else actions.onRenameClick
    val onDeleteClick = if (selection is HomeSelection.Folder) actions.onDeleteFolderClick else actions.onDeleteClick

    TopAppBar(
        title = {
            Text(
                text = title,
                style = if (selection is HomeSelection.Notes) {
                    MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = TABULAR_FIGURES)
                } else {
                    MaterialTheme.typography.titleLargeEmphasized
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = actions.onClearSelection, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_close),
                    contentDescription = stringResource(Res.string.home_selection_close),
                )
            }
        },
        actions = {
            IconButton(onClick = onRenameClick, enabled = showRename, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_editor_edit),
                    contentDescription = stringResource(Res.string.home_selection_rename),
                )
            }
            IconButton(onClick = actions.onMoveClick, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_move),
                    contentDescription = stringResource(Res.string.home_selection_move),
                )
            }
            if (showInfo) {
                IconButton(onClick = actions.onInfoClick, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_info),
                        contentDescription = stringResource(Res.string.home_selection_info),
                    )
                }
            }
            IconButton(onClick = onDeleteClick, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_delete),
                    contentDescription = stringResource(Res.string.home_selection_delete),
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = LoomaTokens.colors.page,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}
