@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_empty_folder
import com.example.looma.shared.resources.home_folder_actions_description
import com.example.looma.shared.resources.home_section_folders
import com.example.looma.shared.resources.home_section_notes
import com.example.looma.shared.resources.home_section_recents
import com.example.looma.shared.resources.home_select_note_label
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.ui.components.LoomaContextMenuItem
import com.example.looma.core.ui.components.PlatformContextMenuArea
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.notecard.FadedMarkdownPreview
import com.example.looma.core.ui.notecard.NoteCard
import com.example.looma.core.ui.notecard.NoteGrid
import com.example.looma.core.ui.notecard.NoteGridDefaults
import com.example.looma.core.ui.notecard.sharedCardBounds
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.home.HomeFilesState
import com.example.looma.feature.home.HomeSelection
import com.example.looma.feature.home.RecentReveal

@Composable
internal fun HomeFilesGrid(
    files: HomeFilesState,
    isGridMode: Boolean,
    selection: HomeSelection,
    recentReveal: RecentReveal?,
    onRecentRevealed: (RecentReveal) -> Unit,
    onFolderClick: (VaultFolder) -> Unit,
    onFolderLongClick: (VaultFolder) -> Unit,
    onNoteClick: (NoteId) -> Unit,
    onNoteLongClick: (NoteId) -> Unit,
    onNoteCtrlClick: (NoteId) -> Unit = onNoteLongClick,
    onNoteShiftClick: (NoteId) -> Unit = onNoteLongClick,
    modifier: Modifier = Modifier,
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val selectedFolder = (selection as? HomeSelection.Folder)?.folder?.path
    val recentState = rememberLazyListState()
    val acknowledge = rememberUpdatedState(onRecentRevealed)
    val targetIndex = recentReveal?.let { request -> files.recents.indexOfFirst { it.id == request.noteId } } ?: -1
    if (recentReveal != null && files.isAtRoot && targetIndex >= 0) {
        LaunchedEffect(recentReveal, targetIndex, files.path) {
            gridState.animateScrollToItem(0)
            recentState.animateScrollToItem(targetIndex)
            acknowledge.value(recentReveal)
        }
    }
    val motion = MaterialTheme.motionScheme
    val notePreviewType = LoomaTokens.type.notePreview
    val folderActionsLabel = stringResource(Res.string.home_folder_actions_description)
    val selectNoteLabel = stringResource(Res.string.home_select_note_label)
    NoteGrid(
        isGridMode = isGridMode,
        modifier = modifier.consumeWindowInsets(contentPadding).testTag("home_files_grid"),
        state = gridState,
        contentPadding = NoteGridDefaults.contentPadding(extra = contentPadding),
    ) {
        if (files.isAtRoot) {
            if (files.recents.isNotEmpty()) {
                item(
                    key = "recents-header",
                    span = StaggeredGridItemSpan.FullLine,
                    contentType = "section-header",
                ) {
                    SectionHeader(
                        title = stringResource(Res.string.home_section_recents),
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.defaultEffectsSpec(),
                            placementSpec = motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        ),
                        parentSpacing = NoteGridDefaults.Gap,
                    )
                }
                item(
                    key = "recents-row",
                    span = StaggeredGridItemSpan.FullLine,
                    contentType = "recents-row",
                ) {
                    HomeRecentRow(
                        items = files.recents,
                        selection = selection.noteIds,
                        listState = recentState,
                        onNoteClick = onNoteClick,
                        onNoteLongClick = onNoteLongClick,
                    )
                }
            }
            if (files.folders.isNotEmpty()) {
                item(
                    key = "folders-header",
                    span = StaggeredGridItemSpan.FullLine,
                    contentType = "section-header",
                ) {
                    SectionHeader(
                        title = stringResource(Res.string.home_section_folders),
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.defaultEffectsSpec(),
                            placementSpec = motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        ),
                        first = files.recents.isEmpty(),
                        parentSpacing = NoteGridDefaults.Gap,
                    )
                }
                folderSection(
                    folders = files.folders,
                    isGridMode = isGridMode,
                    selectedFolder = selectedFolder,
                    actionsLabel = folderActionsLabel,
                    motion = motion,
                    onFolderClick = onFolderClick,
                    onFolderLongClick = onFolderLongClick,
                )
            }
            if (files.notes.isNotEmpty()) {
                item(
                    key = "notes-header",
                    span = StaggeredGridItemSpan.FullLine,
                    contentType = "section-header",
                ) {
                    SectionHeader(
                        title = stringResource(Res.string.home_section_notes),
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.defaultEffectsSpec(),
                            placementSpec = motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        ),
                        first = files.recents.isEmpty() && files.folders.isEmpty(),
                        parentSpacing = NoteGridDefaults.Gap,
                    )
                }
            }
        } else {
            if (files.isEmpty) {
                item(
                    key = "empty-folder",
                    span = StaggeredGridItemSpan.FullLine,
                    contentType = "empty-folder",
                ) {
                    Text(
                        text = stringResource(Res.string.home_empty_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
            }
            folderSection(
                folders = files.folders,
                isGridMode = isGridMode,
                selectedFolder = selectedFolder,
                actionsLabel = folderActionsLabel,
                motion = motion,
                onFolderClick = onFolderClick,
                onFolderLongClick = onFolderLongClick,
            )
        }

        items(
            items = files.notes,
            key = { "note:${it.id.vaultId.value}/${it.id.path.relativePath}" },
            contentType = { "note-card" },
        ) { note ->
            val isSelected = note.id in selection.noteIds
            val tags = remember(note.tags) { note.tags.take(2).map { AnnotatedString("#$it") } }
            PlatformContextMenuArea(
                items = {
                    listOf(
                        LoomaContextMenuItem(
                            label = note.title,
                            onClick = { onNoteClick(note.id) },
                        ),
                        LoomaContextMenuItem(
                            label = selectNoteLabel,
                            onClick = { onNoteCtrlClick(note.id) },
                        ),
                    )
                },
            ) {
                NoteCard(
                    title = AnnotatedString(note.title),
                    isSelected = isSelected,
                    onClick = { onNoteClick(note.id) },
                    onLongClick = { onNoteLongClick(note.id) },
                    onCtrlClick = { onNoteCtrlClick(note.id) },
                    onShiftClick = { onNoteShiftClick(note.id) },
                    coverPath = note.coverPath,
                    tags = tags,
                    modifier = Modifier
                        .testTag("home_note_card")
                        .animateItem(
                            fadeInSpec = motion.defaultEffectsSpec(),
                            placementSpec = motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        )
                        .sharedCardBounds(key = note.id),
                ) { colors ->
                    FadedMarkdownPreview(
                        markdown = note.markdownSnippet,
                        bodyColor = colors.body,
                        containerColor = colors.container,
                        emptyTextStyle = notePreviewType.body,
                        previewTypography = notePreviewType,
                        onSelectedContainer = isSelected,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp),
                    )
                }
            }
        }
    }
}

private fun LazyStaggeredGridScope.folderSection(
    folders: List<VaultFolder>,
    isGridMode: Boolean,
    selectedFolder: FolderPath?,
    actionsLabel: String,
    motion: MotionScheme,
    onFolderClick: (VaultFolder) -> Unit,
    onFolderLongClick: (VaultFolder) -> Unit,
) {
    if (folders.isEmpty()) return
    if (isGridMode) {
        items(
            items = folders,
            key = { "folder:${it.path.relativePath}" },
            contentType = { "folder-card" },
        ) { folder ->
            PlatformContextMenuArea(
                items = {
                    listOf(
                        LoomaContextMenuItem(
                            label = folder.name,
                            onClick = { onFolderClick(folder) },
                        ),
                        LoomaContextMenuItem(
                            label = actionsLabel,
                            onClick = { onFolderLongClick(folder) },
                        ),
                    )
                },
            ) {
                HomeFolderCard(
                    item = folder,
                    isSelected = folder.path == selectedFolder,
                    onClick = { onFolderClick(folder) },
                    onLongClick = { onFolderLongClick(folder) },
                    actionsLabel = actionsLabel,
                    modifier = Modifier.animateItem(
                        fadeInSpec = motion.defaultEffectsSpec(),
                        placementSpec = motion.defaultSpatialSpec(),
                        fadeOutSpec = motion.fastEffectsSpec(),
                    ),
                )
            }
        }
    } else {
        item(
            key = "folders-group",
            span = StaggeredGridItemSpan.FullLine,
            contentType = "folder-group",
        ) {
            HomeFolderGroup(
                folders = folders,
                selected = selectedFolder,
                onFolderClick = onFolderClick,
                onFolderLongClick = onFolderLongClick,
                actionsLabel = actionsLabel,
                modifier = Modifier.animateItem(
                    fadeInSpec = motion.defaultEffectsSpec(),
                    placementSpec = motion.defaultSpatialSpec(),
                    fadeOutSpec = motion.fastEffectsSpec(),
                ),
            )
        }
    }
}
