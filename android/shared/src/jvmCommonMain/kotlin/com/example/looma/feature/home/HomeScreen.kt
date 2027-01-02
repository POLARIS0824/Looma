@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.action_undo
import com.example.looma.shared.resources.action_undo_failed
import com.example.looma.shared.resources.action_undone
import com.example.looma.shared.resources.editor_rename_links
import com.example.looma.shared.resources.home_close_menu_description
import com.example.looma.shared.resources.home_create_menu_description
import com.example.looma.shared.resources.home_create_note_description
import com.example.looma.shared.resources.home_delete_partial
import com.example.looma.shared.resources.home_empty_vault
import com.example.looma.shared.resources.home_error_action
import com.example.looma.shared.resources.home_error_create
import com.example.looma.shared.resources.home_error_duplicate_name
import com.example.looma.shared.resources.home_error_load
import com.example.looma.shared.resources.home_error_unreadable
import com.example.looma.shared.resources.home_folder_kept_no_notes
import com.example.looma.shared.resources.home_folder_kept_partial
import com.example.looma.shared.resources.home_folder_kept_trashed
import com.example.looma.shared.resources.home_folder_snackbar_deleted
import com.example.looma.shared.resources.home_folder_snackbar_deleted_empty
import com.example.looma.shared.resources.home_folder_snackbar_moved
import com.example.looma.shared.resources.home_folder_snackbar_renamed
import com.example.looma.shared.resources.home_move_invalid_target
import com.example.looma.shared.resources.home_move_partial
import com.example.looma.shared.resources.home_new_folder_description
import com.example.looma.shared.resources.home_retry
import com.example.looma.shared.resources.home_snackbar_deleted
import com.example.looma.shared.resources.home_snackbar_folder_created
import com.example.looma.shared.resources.home_snackbar_moved
import com.example.looma.shared.resources.home_snackbar_renamed
import com.example.looma.shared.resources.home_snackbar_renamed_failed
import com.example.looma.shared.resources.home_sort_last_modified
import com.example.looma.shared.resources.home_sort_sheet_title
import com.example.looma.shared.resources.home_sort_title
import com.example.looma.shared.resources.home_sort_title_descending
import com.example.looma.shared.resources.home_stalled_relocation_abandon
import com.example.looma.shared.resources.home_stalled_relocation_abandoned
import com.example.looma.shared.resources.home_stalled_relocation_banner
import com.example.looma.shared.resources.home_stalled_relocation_completed
import com.example.looma.shared.resources.home_stalled_relocation_unfinished
import com.example.looma.shared.resources.home_undo_partial
import com.example.looma.shared.resources.home_untitled_note
import com.example.looma.shared.resources.ic_add
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_close
import com.example.looma.shared.resources.ic_folder_plus
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.ErrorBannerAction
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.MessagePage
import com.example.looma.core.ui.components.rememberDelayedVisibility
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.DesktopShortcutHandler
import com.example.looma.core.ui.input.LocalDesktopShortcutRegistry
import com.example.looma.core.ui.notecard.NoteGridDefaults
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.home.components.HomeFileDialogs
import com.example.looma.feature.home.components.HomeFilesGrid
import com.example.looma.feature.home.components.HomeListControls
import com.example.looma.feature.home.components.HomeTopBarHost
import kotlinx.coroutines.launch

@Immutable
data class HomeBrowseActions(
    val onToggleLayout: () -> Unit = {},
    val onSortSelect: (NoteSort) -> Unit = {},
    val onNoteClick: (NoteId) -> Unit = {},
    val onNoteLongClick: (NoteId) -> Unit = {},
    val onNoteCtrlClick: (NoteId) -> Unit = {},
    val onNoteShiftClick: (NoteId) -> Unit = {},
    val onFolderClick: (VaultFolder) -> Unit = {},
    val onFolderLongClick: (VaultFolder) -> Unit = {},
    val onBackgroundClick: () -> Unit = {},
    val onNavigateUp: () -> Unit = {},
    val onCreateNoteClick: () -> Unit = {},
    val onCreateFolderClick: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onRecentRevealed: (RecentReveal) -> Unit = {},
    val onMenuClick: () -> Unit = {},
    val onSettingsClick: () -> Unit = {},
    val onRetryClick: () -> Unit = {},
    val onAbandonStalledRelocationClick: () -> Unit = {},
    val onUndo: (HomeUndo) -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Immutable
data class HomeSelectionActions(
    val onClearSelection: () -> Unit = {},
    val onSelectAllNotes: () -> Unit = {},
    val onRenameClick: () -> Unit = {},
    val onRenameFolderClick: () -> Unit = {},
    val onMoveClick: () -> Unit = {},
    val onInfoClick: () -> Unit = {},
    val onDeleteClick: () -> Unit = {},
    val onDeleteFolderClick: () -> Unit = {},
)

@Immutable
data class HomeDialogActions(
    val onConfirmRename: (HomeFileDialog.Rename, String) -> Unit = { _, _ -> },
    val onConfirmNewFolder: (String) -> Unit = {},
    val onConfirmRenameFolder: (String) -> Unit = {},
    val onConfirmDeleteFolder: () -> Unit = {},
    val onConfirmAbandonStalledRelocation: () -> Unit = {},
    val onDialogDismiss: () -> Unit = {},
)

@Immutable
data class HomeActions(
    val browse: HomeBrowseActions = HomeBrowseActions(),
    val selection: HomeSelectionActions = HomeSelectionActions(),
    val dialog: HomeDialogActions = HomeDialogActions(),
)

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    storage: VaultStorageAccess,
    onOpenNote: (NoteId) -> Unit,
    onCreatedNote: (NoteId) -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    searchField: @Composable (bar: SearchBarState, trailing: @Composable () -> Unit) -> Unit,
    searchOverlay: @Composable (bar: SearchBarState, inputField: @Composable () -> Unit, isGridMode: Boolean, sort: NoteSort, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    syncBanner: (@Composable () -> Unit)? = null,
    loadingFeedbackEnabled: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val untitled = stringResource(Res.string.home_untitled_note)

    val pickMoveTarget = rememberMoveTargetPicker(
        storage = storage,
        vaultRoot = state.vault?.rootPath,
        onPicked = viewModel::moveSelectionTo,
    )

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = state.topBarMode != HomeTopBarMode.Root,
        onBackCompleted = {
            if (state.isSelecting) viewModel.clearSelection() else viewModel.navigateUp()
        },
    )

    HomeScreen(
        state = state,
        actions = HomeActions(
            browse = HomeBrowseActions(
                onToggleLayout = viewModel::toggleLayout,
                onSortSelect = viewModel::setSort,
                onNoteClick = { viewModel.onNoteClick(it)?.let(onOpenNote) },
                onNoteLongClick = viewModel::onNoteLongClick,
                onNoteCtrlClick = viewModel::onNoteCtrlClick,
                onNoteShiftClick = viewModel::onNoteShiftClick,
                onFolderClick = viewModel::onFolderClick,
                onFolderLongClick = viewModel::onFolderLongClick,
                onBackgroundClick = viewModel::clearSelection,
                onNavigateUp = viewModel::navigateUp,
                onCreateNoteClick = { scope.launch { viewModel.createNote(untitled)?.let(onCreatedNote) } },
                onCreateFolderClick = viewModel::startNewFolder,
                onRefresh = viewModel::refreshFromUser,
                onRecentRevealed = viewModel::onRecentRevealed,
                onMenuClick = onMenuClick,
                onSettingsClick = onSettingsClick,
                onRetryClick = { viewModel.refresh() },
                onAbandonStalledRelocationClick = viewModel::startAbandonStalledRelocation,
                onUndo = viewModel::undo,
                onMessageShown = viewModel::onMessageShown,
            ),
            selection = HomeSelectionActions(
                onClearSelection = viewModel::clearSelection,
                onSelectAllNotes = viewModel::selectAllVisibleNotes,
                onRenameClick = viewModel::startRename,
                onRenameFolderClick = viewModel::startFolderRename,
                onMoveClick = pickMoveTarget,
                onInfoClick = viewModel::startProperties,
                onDeleteClick = viewModel::deleteSelected,
                onDeleteFolderClick = viewModel::startFolderDelete,
            ),
            dialog = HomeDialogActions(
                onConfirmRename = viewModel::confirmRename,
                onConfirmNewFolder = viewModel::confirmNewFolder,
                onConfirmRenameFolder = viewModel::confirmRenameFolder,
                onConfirmDeleteFolder = viewModel::confirmDeleteFolder,
                onConfirmAbandonStalledRelocation = viewModel::confirmAbandonStalledRelocation,
                onDialogDismiss = viewModel::dismissDialog,
            ),
        ),
        searchField = searchField,
        searchOverlay = searchOverlay,
        modifier = modifier,
        syncBanner = syncBanner,
        loadingFeedbackEnabled = loadingFeedbackEnabled,
        homeVisible = LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.Visible,
    )
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    actions: HomeActions,
    searchField: @Composable (bar: SearchBarState, trailing: @Composable () -> Unit) -> Unit = { _, _ -> },
    searchOverlay: @Composable (bar: SearchBarState, inputField: @Composable () -> Unit, isGridMode: Boolean, sort: NoteSort, visible: Boolean) -> Unit = { _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
    syncBanner: (@Composable () -> Unit)? = null,
    loadingFeedbackEnabled: Boolean = true,
    homeVisible: Boolean = true,
) {
    val topBarMode = state.topBarMode
    val searchBarState = rememberSearchBarState()
    val rootScrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    val gridState = key(state.files.path) { rememberLazyStaggeredGridState() }
    val folderScrollBehavior = key(state.files.path) {
        TopAppBarDefaults.enterAlwaysScrollBehavior(scrollableState = gridState)
    }
    if (state.files.isAtRoot) {
        LaunchedEffect(state.files.path) {
            rootScrollBehavior.scrollState.scrollOffset = 0f
            rootScrollBehavior.scrollState.contentOffset = 0f
        }
    }
    if (topBarMode == HomeTopBarMode.Root) {
        LaunchedEffect(topBarMode) {
            rootScrollBehavior.scrollState.scrollOffset = 0f
        }
    }
    val scrollConnection = when (topBarMode) {
        HomeTopBarMode.Selection -> null
        HomeTopBarMode.Root -> rootScrollBehavior.nestedScrollConnection
        HomeTopBarMode.Folder -> folderScrollBehavior.nestedScrollConnection
    }
    var sortSheetVisible by rememberSaveable { mutableStateOf(false) }
    val inputField: @Composable () -> Unit = {
        searchField(searchBarState) {
            if (topBarMode == HomeTopBarMode.Root) {
                HomeListControls(
                    isGridMode = state.isGridMode,
                    onToggleLayout = actions.browse.onToggleLayout,
                    onSortClick = { sortSheetVisible = true },
                )
            }
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val pullToRefreshState = rememberPullToRefreshState()
    val undoLabel = stringResource(Res.string.action_undo)
    val scope = rememberCoroutineScope()
    val shortcutRegistry = LocalDesktopShortcutRegistry.current
    val currentBrowseActions by rememberUpdatedState(actions.browse)
    val currentSelectionActions by rememberUpdatedState(actions.selection)
    val latestState by rememberUpdatedState(state)
    val latestSortSheetVisible by rememberUpdatedState(sortSheetVisible)
    val shortcutHandler = remember(scope, searchBarState) {
        DesktopShortcutHandler { shortcut ->
            val isSearchOpen =
                searchBarState.currentValue == SearchBarValue.Expanded ||
                    searchBarState.targetValue == SearchBarValue.Expanded
            when (shortcut) {
                DesktopShortcut.Search -> {
                    if (!isSearchOpen) {
                        scope.launch { searchBarState.animateToExpanded() }
                    }
                    true
                }
                DesktopShortcut.SelectAll -> {
                    if (isSearchOpen || latestState.dialog != null || latestSortSheetVisible) {
                        false
                    } else if (latestState.files.notes.isNotEmpty()) {
                        currentSelectionActions.onSelectAllNotes()
                        true
                    } else {
                        false
                    }
                }
                DesktopShortcut.ToggleLayout -> {
                    currentBrowseActions.onToggleLayout()
                    true
                }
                DesktopShortcut.NavigateBack -> when {
                    isSearchOpen -> {
                        scope.launch { searchBarState.animateToCollapsed() }
                        true
                    }
                    latestSortSheetVisible -> {
                        sortSheetVisible = false
                        true
                    }
                    latestState.isSelecting -> {
                        currentSelectionActions.onClearSelection()
                        true
                    }
                    !latestState.files.isAtRoot -> {
                        currentBrowseActions.onNavigateUp()
                        true
                    }
                    else -> false
                }
                else -> false
            }
        }
    }
    DisposableEffect(shortcutRegistry, shortcutHandler, homeVisible) {
        if (shortcutRegistry != null && homeVisible) {
            shortcutRegistry.register(shortcutHandler)
        }
        onDispose {
            shortcutRegistry?.unregister(shortcutHandler)
        }
    }
    state.message?.let { message ->
        val text = homeNoticeText(message.notice)
        LaunchedEffect(message) {
            val undo = message.undo
            val result = snackbarHostState.showSnackbar(
                message = text,
                actionLabel = if (undo != null) undoLabel else null,
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && undo != null) {
                currentBrowseActions.onUndo(undo)
            }
            currentBrowseActions.onMessageShown()
        }
    }
    val onRecentRevealed = remember(rootScrollBehavior, actions.browse.onRecentRevealed) {
        { request: RecentReveal ->
            rootScrollBehavior.scrollState.scrollOffset = 0f
            rootScrollBehavior.scrollState.contentOffset = 0f
            actions.browse.onRecentRevealed(request)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize().then(scrollConnection?.let { Modifier.nestedScroll(it) } ?: Modifier),
        containerColor = LoomaTokens.colors.page,
        topBar = {
            HomeTopBarHost(
                mode = topBarMode,
                selection = state.selection,
                selectedNoteCount = state.selectedNotes.size,
                crumbs = state.files.crumbs,
                vaultName = state.vaultName,
                isGridMode = state.isGridMode,
                searchBarState = searchBarState,
                inputField = inputField,
                rootScrollBehavior = rootScrollBehavior,
                folderScrollBehavior = folderScrollBehavior,
                onMenuClick = actions.browse.onMenuClick,
                onAvatarClick = actions.browse.onSettingsClick,
                onNavigateUp = actions.browse.onNavigateUp,
                onToggleLayout = actions.browse.onToggleLayout,
                onSortClick = { sortSheetVisible = true },
                selectionActions = actions.selection,
            )
        },
        floatingActionButton = {
            if (topBarMode != HomeTopBarMode.Selection) {
                HomeActionMenu(
                    isCreating = state.isCreating,
                    onCreateFolderClick = actions.browse.onCreateFolderClick,
                    onCreateNoteClick = actions.browse.onCreateNoteClick,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = actions.browse.onRefresh,
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullToRefreshState,
                        isRefreshing = state.isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = innerPadding.calculateTopPadding()),
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                HomeContent(
                    state = state,
                    actions = actions.browse,
                    onRecentRevealed = onRecentRevealed,
                    syncBanner = syncBanner,
                    loadingFeedbackEnabled = loadingFeedbackEnabled,
                    gridState = gridState,
                    contentPadding = innerPadding,
                )
            }
            if (topBarMode == HomeTopBarMode.Root) {
                StatusBarProtection()
            }
        }
    }

    searchOverlay(
        searchBarState,
        inputField,
        state.isGridMode,
        state.sort,
        homeVisible,
    )

    if (sortSheetVisible) {
        ModalBottomSheet(
            onDismissRequest = { sortSheetVisible = false },
            sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
            containerColor = LoomaTokens.colors.sheet,
        ) {
            HomeSortSheet(
                current = state.sort,
                onSelect = { sort ->
                    actions.browse.onSortSelect(sort)
                    sortSheetVisible = false
                },
            )
        }
    }

    HomeFileDialogs(
        dialog = state.dialog,
        isActionRunning = state.isActionRunning,
        actions = actions.dialog,
    )
}

@Composable
private fun homeNoticeText(notice: HomeNotice): String = when (notice) {
    is HomeNotice.Deleted -> stringResource(Res.string.home_snackbar_deleted, notice.count)
    is HomeNotice.Moved -> stringResource(Res.string.home_snackbar_moved, notice.count)
    is HomeNotice.MovePartial -> stringResource(Res.string.home_move_partial, notice.succeeded, notice.failed)
    is HomeNotice.DeletePartial -> stringResource(Res.string.home_delete_partial, notice.succeeded, notice.failed)
    is HomeNotice.UndoPartial -> stringResource(Res.string.home_undo_partial, notice.succeeded, notice.failed)
    is HomeNotice.Renamed -> when {
        notice.linksFailed > 0 -> stringResource(Res.string.home_snackbar_renamed_failed, notice.linksFailed)
        notice.linksUpdated > 0 -> stringResource(Res.string.editor_rename_links, notice.linksUpdated)
        else -> stringResource(Res.string.home_snackbar_renamed)
    }
    HomeNotice.FolderCreated -> stringResource(Res.string.home_snackbar_folder_created)
    HomeNotice.FolderRenamed -> stringResource(Res.string.home_folder_snackbar_renamed)
    HomeNotice.FolderMoved -> stringResource(Res.string.home_folder_snackbar_moved)
    is HomeNotice.FolderDeleted -> if (notice.notes > 0) {
        pluralStringResource(Res.plurals.home_folder_snackbar_deleted, notice.notes, notice.notes)
    } else {
        stringResource(Res.string.home_folder_snackbar_deleted_empty)
    }
    is HomeNotice.FolderKept -> when {
        notice.failed > 0 -> stringResource(Res.string.home_folder_kept_partial, notice.trashed, notice.failed)
        notice.trashed > 0 -> pluralStringResource(Res.plurals.home_folder_kept_trashed, notice.trashed, notice.trashed)
        else -> stringResource(Res.string.home_folder_kept_no_notes)
    }
    HomeNotice.CreateFailed -> stringResource(Res.string.home_error_create)
    HomeNotice.NameTaken -> stringResource(Res.string.home_error_duplicate_name)
    HomeNotice.ActionFailed -> stringResource(Res.string.home_error_action)
    HomeNotice.InvalidMoveTarget -> stringResource(Res.string.home_move_invalid_target)
    HomeNotice.Undone -> stringResource(Res.string.action_undone)
    HomeNotice.UndoFailed -> stringResource(Res.string.action_undo_failed)
    HomeNotice.StalledRelocationUnfinished -> stringResource(Res.string.home_stalled_relocation_unfinished)
    HomeNotice.StalledRelocationCompleted -> stringResource(Res.string.home_stalled_relocation_completed)
    HomeNotice.StalledRelocationAbandoned -> stringResource(Res.string.home_stalled_relocation_abandoned)
}

@Composable
private fun HomeSortSheet(current: NoteSort, onSelect: (NoteSort) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            text = stringResource(Res.string.home_sort_sheet_title),
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            HomeSortOption(
                label = stringResource(Res.string.home_sort_last_modified),
                selected = current == NoteSort.LAST_MODIFIED,
                index = 0,
                count = 3,
                onClick = { onSelect(NoteSort.LAST_MODIFIED) },
            )
            HomeSortOption(
                label = stringResource(Res.string.home_sort_title),
                selected = current == NoteSort.TITLE,
                index = 1,
                count = 3,
                onClick = { onSelect(NoteSort.TITLE) },
            )
            HomeSortOption(
                label = stringResource(Res.string.home_sort_title_descending),
                selected = current == NoteSort.TITLE_DESCENDING,
                index = 2,
                count = 3,
                onClick = { onSelect(NoteSort.TITLE_DESCENDING) },
            )
        }
    }
}

@Composable
private fun HomeSortOption(
    label: String,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        checked = selected,
        onCheckedChange = { onClick() },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = LoomaTokens.colors.card,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        leadingContent = if (selected) {
            {
                Icon(
                    painter = painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        } else {
            null
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun StatusBarProtection(
    color: Color = LoomaTokens.colors.page,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    if (statusBarTopPx <= 0) return
    val height = with(density) { (statusBarTopPx * 1.2f).toDp() }
    val brush = remember(color) {
        Brush.verticalGradient(
            colors = listOf(
                color.copy(alpha = 0.92f),
                color.copy(alpha = 0.65f),
                Color.Transparent,
            ),
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(brush),
    )
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    actions: HomeBrowseActions,
    onRecentRevealed: (RecentReveal) -> Unit,
    syncBanner: (@Composable () -> Unit)?,
    loadingFeedbackEnabled: Boolean,
    gridState: LazyStaggeredGridState,
    contentPadding: PaddingValues,
) {
    val layoutDirection = LocalLayoutDirection.current
    Column(Modifier.fillMaxSize()) {
        val stalled = state.stalledRelocation
        val error = state.error
        val hasBanners = stalled != null || error != null || syncBanner != null
        if (hasBanners) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = NoteGridDefaults.margin() + contentPadding.calculateStartPadding(layoutDirection),
                        end = NoteGridDefaults.margin() + contentPadding.calculateEndPadding(layoutDirection),
                        top = contentPadding.calculateTopPadding() + 4.dp,
                        bottom = 4.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                stalled?.let {
                    StalledRelocationBanner(
                        stalled = it,
                        isActionRunning = state.isActionRunning,
                        onAbandonClick = actions.onAbandonStalledRelocationClick,
                    )
                }
                error?.let { HomeErrorBanner(error = it, onRetryClick = actions.onRetryClick) }
                syncBanner?.invoke()
            }
        }
        val contentInsets = if (hasBanners) {
            PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                bottom = contentPadding.calculateBottomPadding(),
            )
        } else {
            contentPadding
        }
        when {
            state.isLoading && state.files.isEmpty -> LoadingPage(
                loading = loadingFeedbackEnabled,
                modifier = Modifier.padding(contentInsets),
            )

            state.files.isAtRoot && state.files.isEmpty -> MessagePage(
                title = stringResource(Res.string.home_empty_vault),
                modifier = Modifier.padding(contentInsets),
            )

            else -> key(state.files.path) {
                val backgroundInteraction = remember { MutableInteractionSource() }
                HomeFilesGrid(
                    files = state.files,
                    isGridMode = state.isGridMode,
                    selection = state.selection,
                    recentReveal = state.recentReveal,
                    onRecentRevealed = onRecentRevealed,
                    onFolderClick = actions.onFolderClick,
                    onFolderLongClick = actions.onFolderLongClick,
                    onNoteClick = actions.onNoteClick,
                    onNoteLongClick = actions.onNoteLongClick,
                    onNoteCtrlClick = actions.onNoteCtrlClick,
                    onNoteShiftClick = actions.onNoteShiftClick,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (state.isSelecting) {
                                Modifier.clickable(
                                    interactionSource = backgroundInteraction,
                                    indication = null,
                                    onClick = actions.onBackgroundClick,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    gridState = gridState,
                    contentPadding = contentInsets,
                )
            }
        }
    }
}

@Composable
private fun StalledRelocationBanner(
    stalled: StalledRelocation,
    isActionRunning: Boolean,
    onAbandonClick: () -> Unit,
) {
    ErrorBanner(
        message = stringResource(
            Res.string.home_stalled_relocation_banner,
            stalled.sourcePath,
            stalled.destinationPath,
        ),
    ) {
        ErrorBannerAction(
            label = stringResource(Res.string.home_stalled_relocation_abandon),
            onClick = onAbandonClick,
            enabled = !isActionRunning,
        )
    }
}

@Composable
private fun HomeErrorBanner(error: HomeError, onRetryClick: () -> Unit) {
    val message = when (error) {
        is HomeError.UnreadableNotes -> stringResource(Res.string.home_error_unreadable, error.count)
        HomeError.LoadFailed -> stringResource(Res.string.home_error_load)
        HomeError.CreateFailed -> stringResource(Res.string.home_error_create)
    }
    ErrorBanner(message = message) {
        ErrorBannerAction(
            label = stringResource(Res.string.home_retry),
            onClick = onRetryClick,
        )
    }
}

@Composable
private fun HomeActionMenu(
    isCreating: Boolean,
    onCreateFolderClick: () -> Unit,
    onCreateNoteClick: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val menuOpen = expanded && !isCreating
    val showProgress = rememberDelayedVisibility(isCreating)
    val layoutDirection = LocalLayoutDirection.current
    val edgeOffset = if (layoutDirection == LayoutDirection.Rtl) (-16).dp else 16.dp

    FloatingActionButtonMenu(
        expanded = menuOpen,
        modifier = Modifier.offset(x = edgeOffset),
        button = {
            ToggleFloatingActionButton(
                checked = menuOpen,
                onCheckedChange = { open -> if (!isCreating) expanded = open },
                containerSize = ToggleFloatingActionButtonDefaults.containerSizeMedium(),
                containerCornerRadius = ToggleFloatingActionButtonDefaults.containerCornerRadiusMedium(),
            ) {
                if (showProgress) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = LocalContentColor.current,
                    )
                } else {
                    val open by remember { derivedStateOf { checkedProgress > 0.5f } }
                    Icon(
                        painter = painterResource(if (open) Res.drawable.ic_close else Res.drawable.ic_add),
                        contentDescription = stringResource(
                            if (open) Res.string.home_close_menu_description
                            else Res.string.home_create_menu_description,
                        ),
                        modifier = with(ToggleFloatingActionButtonDefaults) {
                            Modifier.animateIcon(
                                { checkedProgress },
                                size = iconSize(initialSize = 36.dp, finalSize = 24.dp),
                            )
                        },
                    )
                }
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = {
                expanded = false
                onCreateFolderClick()
            },
            text = { Text(stringResource(Res.string.home_new_folder_description)) },
            icon = { Icon(painterResource(Res.drawable.ic_folder_plus), contentDescription = null) },
        )
        FloatingActionButtonMenuItem(
            onClick = {
                expanded = false
                onCreateNoteClick()
            },
            text = { Text(stringResource(Res.string.home_create_note_description)) },
            icon = { Icon(painterResource(Res.drawable.ic_add), contentDescription = null) },
        )
    }
}
