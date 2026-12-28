package com.example.looma.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.example.looma.LoomaGraph
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.locale.LocalAppLanguage
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.ui.components.LazyListScrollbar
import com.example.looma.core.ui.components.LoomaContextMenuItem
import com.example.looma.core.ui.components.PlatformContextMenuArea
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.ui.input.rememberPlainTextClipboard
import com.example.looma.core.ui.navigation.ListDetailSceneStrategy
import com.example.looma.core.ui.navigation.rememberListDetailSceneStrategy
import com.example.looma.core.ui.picker.rememberImagePicker
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultWatcher
import com.example.looma.core.work.ActiveBackgroundWork
import com.example.looma.core.work.BackgroundWorkStatus
import com.example.looma.feature.home.HomeSelection
import com.example.looma.feature.home.ctrlClickNote
import com.example.looma.feature.home.longPressNote
import com.example.looma.feature.home.shiftClickNote
import com.example.looma.feature.home.tapNote
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.imagebed.data.MAX_IMAGE_BYTES
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.NoteWikiPort
import com.example.looma.feature.note.asStoragePort
import com.example.looma.feature.note.asWikiPort
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.domain.FenceIndex
import com.example.looma.feature.note.domain.MarkdownEditing
import com.example.looma.feature.note.domain.MarkdownFormatState
import com.example.looma.feature.note.domain.TextSelection
import com.example.looma.feature.note.domain.WikiLinkMatcher
import com.example.looma.feature.note.ui.NoteLeave
import com.example.looma.feature.note.ui.NoteLoad
import com.example.looma.feature.note.ui.NoteNotice
import com.example.looma.feature.note.ui.NoteSession
import com.example.looma.feature.note.ui.NoteTitleError
import com.example.looma.feature.note.ui.components.NoteLeaveDialog
import com.example.looma.feature.note.ui.components.NoteSaveBanner
import com.example.looma.feature.note.ui.editor.DesktopEditorFocusHost
import com.example.looma.feature.note.ui.editor.LocalDesktopEditorFocusHost
import com.example.looma.feature.note.ui.editor.NoteBodyEditor
import com.example.looma.feature.note.ui.editor.NoteEditorController
import com.example.looma.feature.note.ui.editor.NoteFormatBar
import com.example.looma.feature.note.ui.editor.NoteTitleField
import com.example.looma.feature.note.ui.editor.WikiLinkPanel
import com.example.looma.feature.search.api.NoteSearchHit
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.desktop_action_browse
import com.example.looma.shared.resources.desktop_action_clear
import com.example.looma.shared.resources.desktop_action_close
import com.example.looma.shared.resources.desktop_action_copy_path
import com.example.looma.shared.resources.desktop_action_deselect
import com.example.looma.shared.resources.desktop_action_edit
import com.example.looma.shared.resources.desktop_action_move_to_trash
import com.example.looma.shared.resources.desktop_action_open
import com.example.looma.shared.resources.desktop_action_read
import com.example.looma.shared.resources.desktop_action_select
import com.example.looma.shared.resources.desktop_error_create_note
import com.example.looma.shared.resources.desktop_error_delete_notes
import com.example.looma.shared.resources.desktop_error_import_files
import com.example.looma.shared.resources.desktop_error_load_note
import com.example.looma.shared.resources.desktop_error_refresh_vault
import com.example.looma.shared.resources.desktop_error_save_note
import com.example.looma.shared.resources.desktop_filter_notes_label
import com.example.looma.shared.resources.desktop_menu_keyboard_shortcuts
import com.example.looma.shared.resources.desktop_menu_new_note
import com.example.looma.shared.resources.desktop_notes_count
import com.example.looma.shared.resources.desktop_selected_count
import com.example.looma.shared.resources.desktop_shortcut_back
import com.example.looma.shared.resources.desktop_shortcut_filter_notes
import com.example.looma.shared.resources.desktop_shortcut_multi_select
import com.example.looma.shared.resources.desktop_shortcut_new_note
import com.example.looma.shared.resources.desktop_shortcut_open_vault
import com.example.looma.shared.resources.desktop_shortcut_refresh
import com.example.looma.shared.resources.desktop_shortcut_save_note
import com.example.looma.shared.resources.desktop_shortcut_select_all
import com.example.looma.shared.resources.desktop_shortcut_toggle_mode
import com.example.looma.shared.resources.desktop_shortcut_zoom
import com.example.looma.shared.resources.desktop_status_copied
import com.example.looma.shared.resources.desktop_status_created
import com.example.looma.shared.resources.desktop_status_imported_files
import com.example.looma.shared.resources.desktop_status_moved_to_trash
import com.example.looma.shared.resources.desktop_status_opened_vault
import com.example.looma.shared.resources.desktop_status_saved_note
import com.example.looma.shared.resources.desktop_status_vault_refreshed
import com.example.looma.shared.resources.desktop_untitled_note
import com.example.looma.shared.resources.desktop_vault_directory_label
import com.example.looma.shared.resources.desktop_work_queued
import com.example.looma.shared.resources.desktop_work_running
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.dialog_save
import com.example.looma.shared.resources.drawer_trash
import com.example.looma.shared.resources.editor_encoding_readonly
import com.example.looma.shared.resources.editor_load_failed
import com.example.looma.shared.resources.editor_reload
import com.example.looma.shared.resources.editor_rename_blocked
import com.example.looma.shared.resources.editor_rename_failed
import com.example.looma.shared.resources.editor_rename_invalid
import com.example.looma.shared.resources.editor_rename_links
import com.example.looma.shared.resources.editor_rename_links_failed
import com.example.looma.shared.resources.editor_rename_stalled
import com.example.looma.shared.resources.editor_rename_taken
import com.example.looma.shared.resources.editor_too_large
import com.example.looma.shared.resources.nav_back
import java.awt.Window
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

sealed interface DesktopRoute : NavKey {
    data object Notes : DesktopRoute

    data class NoteDetail(
        val vaultId: String,
        val relativePath: String,
    ) : DesktopRoute {
        fun noteId(): NoteId = NoteId(VaultId(vaultId), NotePath(relativePath))
    }

    data object Agent : DesktopRoute

    data object Sync : DesktopRoute

    data object ImageBed : DesktopRoute
}

class DesktopShellActions(
    val onNewNote: () -> Unit,
    val onOpenVault: () -> Unit,
    val onRefresh: () -> Unit,
    val onSaveNote: () -> Unit,
    val onToggleEditMode: () -> Unit,
    val onFocusSearch: () -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val onNavigateBack: () -> Unit,
    val onShowShortcuts: () -> Unit,
    val onImportFiles: (List<File>) -> Unit,
    val onWindowFocusGained: () -> Unit = {},
)

@Composable
fun DesktopShell(
    graph: LoomaGraph,
    vaultProvider: DesktopVaultProvider,
    vaultWatcher: VaultWatcher? = null,
    localAiPreferences: DesktopLocalAiPreferences? = null,
    noteEditorPrefs: Flow<NoteEditorPrefs> = remember { flowOf(NoteEditorPrefs()) },
    activeWorkFlow: StateFlow<List<ActiveBackgroundWork>> = remember { MutableStateFlow(emptyList()) },
    zoomScale: Float = DefaultZoomScale,
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomReset: () -> Unit = {},
    onQuit: () -> Unit = {},
    onBindActions: (DesktopShellActions) -> Unit = {},
    ownerWindow: Window? = null,
) {
    val scope = rememberCoroutineScope()
    val editorFocusHost = remember { DesktopEditorFocusHost() }
    var activeLeaveGuard by remember { mutableStateOf<((() -> Unit) -> Unit)?>(null) }
    var newlyCreatedNoteId by remember { mutableStateOf<NoteId?>(null) }
    val vaultStatus by vaultProvider.status.collectAsState()
    val listing by graph.noteIndex.listing.collectAsState()
    val activeWork by activeWorkFlow.collectAsState()
    val semanticIndexState by (graph.semanticSearch?.indexState?.collectAsState(initial = SemanticWorkState.Idle)
        ?: remember { mutableStateOf<SemanticWorkState>(SemanticWorkState.Unavailable) })
    val copyToClipboard = rememberPlainTextClipboard()

    val backStack = remember { mutableStateListOf<DesktopRoute>(DesktopRoute.Notes) }
    var pathInput by remember {
        mutableStateOf(
            when (val status = vaultStatus) {
                is VaultStatus.Ready -> status.vault.rootPath
                is VaultStatus.Unavailable -> status.vault.rootPath
                else -> ""
            },
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var semanticMode by remember { mutableStateOf(false) }
    var searchHits by remember { mutableStateOf<List<NoteSearchHit>?>(null) }
    var searchNotice by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<HomeSelection>(HomeSelection.None) }
    var isEditing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var showShortcutsDialog by remember { mutableStateOf(false) }
    var saveTrigger by remember { mutableStateOf(0) }
    var noteReloadTrigger by remember { mutableStateOf(0) }
    val searchFocusRequester = remember { FocusRequester() }
    val latestVaultStatus by rememberUpdatedState(vaultStatus)
    val syncController = remember(graph, vaultWatcher) {
        DesktopVaultSyncController(
            graph = graph,
            vaultWatcher = vaultWatcher,
            onNotifyActiveNote = { noteReloadTrigger++ },
            onError = { message ->
                if (message != null) {
                    errorMessage = message
                }
            },
        )
    }

    LaunchedEffect(vaultStatus, syncController) {
        val resolved = when (val status = vaultStatus) {
            is VaultStatus.Ready -> status.vault.rootPath
            is VaultStatus.Unavailable -> status.vault.rootPath
            else -> null
        }
        if (resolved != null && (pathInput.isEmpty() || vaultStatus is VaultStatus.Ready)) {
            pathInput = resolved
        }
        syncController.onVaultStatusChanged(vaultStatus)
    }

    LaunchedEffect(vaultWatcher, syncController) {
        val watcher = vaultWatcher ?: return@LaunchedEffect
        watcher.events.collect { event ->
            syncController.onWatcherEvent(event, latestVaultStatus)
        }
    }

    val allNotes = listing?.items.orEmpty()
    val notesById = remember(allNotes) { allNotes.associateBy { it.id } }

    LaunchedEffect(searchQuery, semanticMode, allNotes) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchHits = null
            searchNotice = null
            return@LaunchedEffect
        }
        delay(120L)
        val outcome = if (semanticMode) {
            graph.noteSearch.semantic(q, limit = 20)
        } else {
            graph.noteSearch.keyword(q, limit = 50)
        }
        when (outcome) {
            is NoteSearchOutcome.Found -> {
                searchHits = outcome.hits
                searchNotice = null
            }
            is NoteSearchOutcome.Unavailable -> {
                searchHits = emptyList()
                searchNotice = "Search unavailable: ${outcome.reason.name}"
            }
        }
    }

    val visibleNotes = remember(allNotes, searchQuery, searchHits, notesById) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            allNotes
        } else {
            val hits = searchHits
            if (hits != null) {
                hits.mapNotNull { hit -> notesById[hit.id] }.distinctBy { it.id }
            } else {
                allNotes.filter { note ->
                    note.title.contains(q, ignoreCase = true) ||
                        note.id.path.relativePath.contains(q, ignoreCase = true) ||
                        note.tags.any { it.contains(q, ignoreCase = true) }
                }
            }
        }
    }
    val snippetsById = remember(searchHits) {
        searchHits.orEmpty()
            .filter { it.snippet.isNotBlank() }
            .associate { it.id to it.snippet }
    }

    val runWithLeaveGuard: (() -> Unit) -> Unit = { action ->
        val guard = activeLeaveGuard
        if (guard != null && backStack.lastOrNull() is DesktopRoute.NoteDetail) {
            guard(action)
        } else {
            action()
        }
    }

    val openDetailRoute: (DesktopRoute) -> Unit = { route ->
        if (backStack.lastOrNull() != route) {
            runWithLeaveGuard {
                if (backStack.size > 1) {
                    backStack[backStack.lastIndex] = route
                } else {
                    backStack.add(route)
                }
            }
        }
    }

    val openNote: (NoteId) -> Unit = { noteId ->
        openDetailRoute(DesktopRoute.NoteDetail(noteId.vaultId.value, noteId.path.relativePath))
    }

    val navigateBack: () -> Boolean = {
        when {
            selection != HomeSelection.None -> {
                selection = HomeSelection.None
                true
            }
            backStack.size > 1 -> {
                runWithLeaveGuard {
                    if (backStack.size > 1) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                }
                true
            }
            else -> false
        }
    }

    val createNewNote: () -> Unit = {
        scope.launch {
            errorMessage = null
            runCatching {
                val untitled = getString(Res.string.desktop_untitled_note)
                val created = graph.notes.create(title = untitled, content = "")
                graph.noteIndex.refresh(force = true)
                newlyCreatedNoteId = created.id
                isEditing = true
                openNote(created.id)
                statusNotice = getString(Res.string.desktop_status_created, created.title)
            }.onFailure { err ->
                errorMessage = err.message ?: getString(Res.string.desktop_error_create_note)
            }
        }
    }

    val openVaultPicker: () -> Unit = {
        scope.launch {
            val initial = pathInput.takeIf { it.isNotBlank() }?.let(::File)
            val selected = withContext(Dispatchers.IO) {
                vaultProvider.pickDirectory(initialDirectory = initial, ownerWindow = ownerWindow)
            } ?: return@launch
            pathInput = selected.path
            connectVault(
                scope = scope,
                vaultProvider = vaultProvider,
                graph = graph,
                directory = selected,
                onError = { errorMessage = it },
                onConnected = {
                    backStack.clear()
                    backStack.add(DesktopRoute.Notes)
                    selection = HomeSelection.None
                    scope.launch {
                        statusNotice = getString(Res.string.desktop_status_opened_vault, selected.name)
                    }
                },
            )
        }
    }

    val refreshVault: () -> Unit = {
        scope.launch {
            errorMessage = null
            if (syncController.onManualRefresh()) {
                statusNotice = getString(Res.string.desktop_status_vault_refreshed)
            } else if (errorMessage == null) {
                errorMessage = getString(Res.string.desktop_error_refresh_vault)
            }
        }
    }

    val handleWindowFocusGained: () -> Unit = {
        scope.launch {
            syncController.onWindowFocusGained(latestVaultStatus)
        }
    }

    val importFiles: (List<File>) -> Unit = { files ->
        scope.launch {
            errorMessage = null
            runCatching {
                val imported = importMarkdownFiles(files, graph.notes)
                if (imported.isNotEmpty()) {
                    graph.noteIndex.refresh(force = true)
                    openNote(imported.last())
                    statusNotice = getString(Res.string.desktop_status_imported_files, imported.size)
                }
            }.onFailure { err ->
                errorMessage = err.message ?: getString(Res.string.desktop_error_import_files)
            }
        }
    }

    val deleteSelectedNotes: () -> Unit = {
        val ids = selection.noteIds.toList()
        if (ids.isNotEmpty()) {
            scope.launch {
                errorMessage = null
                runCatching {
                    for (id in ids) {
                        graph.notes.trash(id)
                    }
                    val active = (backStack.lastOrNull() as? DesktopRoute.NoteDetail)?.noteId()
                    if (active != null && active in ids && backStack.size > 1) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                    selection = HomeSelection.None
                    graph.noteIndex.refresh(force = true)
                    statusNotice = getString(Res.string.desktop_status_moved_to_trash, ids.size)
                }.onFailure { err ->
                    errorMessage = err.message ?: getString(Res.string.desktop_error_delete_notes)
                }
            }
        }
    }

    val shellActions = remember(
        visibleNotes,
        selection,
        isEditing,
        backStack.size,
    ) {
        DesktopShellActions(
            onNewNote = createNewNote,
            onOpenVault = openVaultPicker,
            onRefresh = refreshVault,
            onSaveNote = { saveTrigger++ },
            onToggleEditMode = { isEditing = !isEditing },
            onFocusSearch = { runCatching { searchFocusRequester.requestFocus() } },
            onSelectAll = {
                if (!editorFocusHost.selectAll()) {
                    val allIds = visibleNotes.map { it.id }.toSet()
                    selection = HomeSelection.Notes.of(allIds)
                }
            },
            onClearSelection = {
                if (!editorFocusHost.escape()) {
                    selection = HomeSelection.None
                }
            },
            onNavigateBack = { navigateBack() },
            onShowShortcuts = { showShortcutsDialog = true },
            onImportFiles = importFiles,
            onWindowFocusGained = handleWindowFocusGained,
        )
    }

    LaunchedEffect(shellActions) {
        onBindActions(shellActions)
    }

    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryProvider = entryProvider {
            entry<DesktopRoute.Notes>(
                metadata = ListDetailSceneStrategy.listPane(),
            ) {
                DesktopNotesListPane(
                    pathInput = pathInput,
                    onPathInputChange = { pathInput = it },
                    onBrowseVault = openVaultPicker,
                    onOpenPath = {
                        connectVault(
                            scope = scope,
                            vaultProvider = vaultProvider,
                            graph = graph,
                            directory = File(pathInput),
                            onError = { errorMessage = it },
                            onConnected = {
                                backStack.clear()
                                backStack.add(DesktopRoute.Notes)
                                selection = HomeSelection.None
                            },
                        )
                    },
                    onNewNote = createNewNote,
                    onOpenAgent = { openDetailRoute(DesktopRoute.Agent) },
                    onOpenSync = { openDetailRoute(DesktopRoute.Sync) },
                    onOpenImageBed = { openDetailRoute(DesktopRoute.ImageBed) },
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    semanticMode = semanticMode,
                    onToggleSemanticMode = { semanticMode = !semanticMode },
                    semanticIndexState = semanticIndexState,
                    onToggleSemanticIndex = {
                        val semantic = graph.semanticSearch ?: return@DesktopNotesListPane
                        scope.launch {
                            errorMessage = null
                            runCatching {
                                if (semanticIndexState is SemanticWorkState.Running || semanticIndexState is SemanticWorkState.Queued) {
                                    semantic.cancelIndex()
                                    statusNotice = "Cancelled semantic indexing"
                                } else {
                                    semantic.enqueueIndex()
                                    statusNotice = "Started semantic indexing"
                                }
                            }.onFailure { err ->
                                errorMessage = err.message ?: "Semantic indexing unavailable"
                            }
                        }
                    },
                    searchNotice = searchNotice,
                    searchFocusRequester = searchFocusRequester,
                    notes = visibleNotes,
                    snippetsById = snippetsById,
                    selection = selection,
                    activeNoteId = (backStack.lastOrNull() as? DesktopRoute.NoteDetail)?.noteId(),
                    zoomScale = zoomScale,
                    errorMessage = errorMessage,
                    statusNotice = statusNotice,
                    activeWork = activeWork,
                    onNoteClick = { noteId ->
                        val next = selection.tapNote(noteId)
                        if (next == null) {
                            openNote(noteId)
                        } else {
                            selection = next
                        }
                    },
                    onNoteLongClick = { noteId -> selection = selection.longPressNote(noteId) },
                    onNoteCtrlClick = { noteId -> selection = selection.ctrlClickNote(noteId) },
                    onNoteShiftClick = { noteId ->
                        selection = selection.shiftClickNote(noteId, visibleNotes.map { it.id })
                    },
                    onEditNote = { noteId ->
                        isEditing = true
                        openNote(noteId)
                    },
                    onCopyNotePath = { noteId ->
                        copyToClipboard("path", noteId.path.relativePath)
                        scope.launch {
                            statusNotice = getString(Res.string.desktop_status_copied, noteId.path.relativePath)
                        }
                    },
                    onDeleteSingleNote = { noteId ->
                        selection = HomeSelection.Notes.of(setOf(noteId))
                        deleteSelectedNotes()
                    },
                    onDeleteSelected = deleteSelectedNotes,
                    onClearSelection = { selection = HomeSelection.None },
                    onCancelWork = { item -> scope.launch { item.cancel() } },
                )
            }
            entry<DesktopRoute.NoteDetail>(
                metadata = ListDetailSceneStrategy.detailPane(),
            ) { route ->
                val routeNoteId = route.noteId()
                DesktopNoteDetailPane(
                    graph = graph,
                    noteId = routeNoteId,
                    isNewNote = newlyCreatedNoteId == routeNoteId,
                    noteEditorPrefs = noteEditorPrefs,
                    isEditing = isEditing,
                    saveTrigger = saveTrigger,
                    reloadTrigger = noteReloadTrigger,
                    onToggleEdit = { isEditing = !isEditing },
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                    },
                    onNoteMoved = { oldId, newId ->
                        if (newlyCreatedNoteId == oldId) {
                            newlyCreatedNoteId = null
                        }
                        val lastIndex = backStack.lastIndex
                        if (lastIndex >= 0 && (backStack[lastIndex] as? DesktopRoute.NoteDetail)?.noteId() == oldId) {
                            backStack[lastIndex] = DesktopRoute.NoteDetail(
                                vaultId = newId.vaultId.value,
                                relativePath = newId.path.relativePath,
                            )
                        }
                    },
                    onRegisterLeaveGuard = { guard -> activeLeaveGuard = guard },
                    onStatus = { statusNotice = it },
                    onError = { errorMessage = it },
                )
            }
            entry<DesktopRoute.Agent>(
                metadata = ListDetailSceneStrategy.detailPane(),
            ) {
                DesktopAgentPane(
                    graph = graph,
                    vaultProvider = vaultProvider,
                    localAiPreferences = localAiPreferences,
                    onBack = { navigateBack() },
                    onStatus = { statusNotice = it },
                    onError = { errorMessage = it },
                )
            }
            entry<DesktopRoute.Sync>(
                metadata = ListDetailSceneStrategy.detailPane(),
            ) {
                DesktopSyncPane(
                    graph = graph,
                    onBack = { navigateBack() },
                    onStatus = { statusNotice = it },
                    onError = { errorMessage = it },
                )
            }
            entry<DesktopRoute.ImageBed>(
                metadata = ListDetailSceneStrategy.detailPane(),
            ) {
                DesktopImageBedPane(
                    graph = graph,
                    onBack = { navigateBack() },
                    onStatus = { statusNotice = it },
                    onError = { errorMessage = it },
                )
            }
        },
    )

    val listDetailStrategy = rememberListDetailSceneStrategy<DesktopRoute>()
    val sceneStrategies = remember(listDetailStrategy) {
        listOf(listDetailStrategy, SinglePaneSceneStrategy<DesktopRoute>())
    }

    CompositionLocalProvider(LocalDesktopEditorFocusHost provides editorFocusHost) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .desktopShortcuts { shortcut ->
                    when (shortcut) {
                        DesktopShortcut.NewNote -> {
                            createNewNote()
                            true
                        }
                        DesktopShortcut.Search -> {
                            runCatching { searchFocusRequester.requestFocus() }
                            true
                        }
                        DesktopShortcut.Save -> {
                            saveTrigger++
                            true
                        }
                        DesktopShortcut.ToggleEditMode -> {
                            isEditing = !isEditing
                            true
                        }
                        DesktopShortcut.ZoomIn -> {
                            onZoomIn()
                            true
                        }
                        DesktopShortcut.ZoomOut -> {
                            onZoomOut()
                            true
                        }
                        DesktopShortcut.ZoomReset -> {
                            onZoomReset()
                            true
                        }
                        DesktopShortcut.NavigateBack -> navigateBack()
                        DesktopShortcut.Refresh -> {
                            refreshVault()
                            true
                        }
                        DesktopShortcut.SelectAll -> {
                            val allIds = visibleNotes.map { it.id }.toSet()
                            if (allIds.isNotEmpty()) {
                                selection = HomeSelection.Notes.of(allIds)
                                true
                            } else {
                                false
                            }
                        }
                        DesktopShortcut.OpenVault -> {
                            openVaultPicker()
                            true
                        }
                        DesktopShortcut.ToggleLayout -> false
                        DesktopShortcut.Quit -> {
                            onQuit()
                            true
                        }
                    }
                },
        ) {
            NavDisplay(
                entries = entries,
                modifier = Modifier.fillMaxSize(),
                sceneStrategies = sceneStrategies,
                onBack = { navigateBack() },
            )
        }
    }

    if (showShortcutsDialog) {
        DesktopShortcutsDialog(onDismiss = { showShortcutsDialog = false })
    }
}

private fun connectVault(
    scope: CoroutineScope,
    vaultProvider: DesktopVaultProvider,
    graph: LoomaGraph,
    directory: File,
    onError: (String?) -> Unit,
    onConnected: () -> Unit,
) {
    scope.launch {
        onError(null)
        val problem = vaultProvider.connectValidated(directory)
        if (problem != null) {
            onError(problem.toString())
        } else {
            onConnected()
        }
    }
}

@Composable
private fun DesktopNotesListPane(
    pathInput: String,
    onPathInputChange: (String) -> Unit,
    onBrowseVault: () -> Unit,
    onOpenPath: () -> Unit,
    onNewNote: () -> Unit,
    onOpenAgent: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenImageBed: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    semanticMode: Boolean,
    onToggleSemanticMode: () -> Unit,
    semanticIndexState: SemanticWorkState,
    onToggleSemanticIndex: () -> Unit,
    searchNotice: String?,
    searchFocusRequester: FocusRequester,
    notes: List<NoteEntry>,
    snippetsById: Map<NoteId, String>,
    selection: HomeSelection,
    activeNoteId: NoteId?,
    zoomScale: Float,
    errorMessage: String?,
    statusNotice: String?,
    activeWork: List<ActiveBackgroundWork>,
    onNoteClick: (NoteId) -> Unit,
    onNoteLongClick: (NoteId) -> Unit,
    onNoteCtrlClick: (NoteId) -> Unit,
    onNoteShiftClick: (NoteId) -> Unit,
    onEditNote: (NoteId) -> Unit,
    onCopyNotePath: (NoteId) -> Unit,
    onDeleteSingleNote: (NoteId) -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
    onCancelWork: (ActiveBackgroundWork) -> Unit,
) {
    LocalAppLanguage.current
    val listState = rememberLazyListState()
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${(zoomScale * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onNewNote) {
                    Text(stringResource(Res.string.desktop_menu_new_note))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = pathInput,
                onValueChange = onPathInputChange,
                label = { Text(stringResource(Res.string.desktop_vault_directory_label)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onBrowseVault) {
                Text(stringResource(Res.string.desktop_action_browse))
            }
            OutlinedButton(onClick = onOpenPath) {
                Text(stringResource(Res.string.desktop_action_open))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onOpenAgent) { Text("AI Agent") }
            OutlinedButton(onClick = onOpenSync) { Text("Sync") }
            OutlinedButton(onClick = onOpenImageBed) { Text("Image Bed") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                label = {
                    Text(
                        if (semanticMode) {
                            "Semantic search (Ctrl+K)"
                        } else {
                            stringResource(Res.string.desktop_filter_notes_label)
                        },
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester),
            )
            if (semanticMode) {
                Button(onClick = onToggleSemanticMode) { Text("Semantic") }
            } else {
                OutlinedButton(onClick = onToggleSemanticMode) { Text("Semantic") }
            }
            if (semanticMode) {
                val indexing = semanticIndexState is SemanticWorkState.Running ||
                    semanticIndexState is SemanticWorkState.Queued
                OutlinedButton(onClick = onToggleSemanticIndex) {
                    Text(if (indexing) "Cancel Index" else "Build Index")
                }
            }
        }

        searchNotice?.let { notice ->
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (selection != HomeSelection.None) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.desktop_selected_count, selection.noteIds.size),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDeleteSelected) {
                            Text(stringResource(Res.string.drawer_trash))
                        }
                        TextButton(onClick = onClearSelection) {
                            Text(stringResource(Res.string.desktop_action_clear))
                        }
                    }
                }
            }
        }

        errorMessage?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        statusNotice?.let { notice ->
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Text(
            text = stringResource(Res.string.desktop_notes_count, notes.size),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val openLabel = stringResource(Res.string.desktop_action_open)
        val editLabel = stringResource(Res.string.desktop_action_edit)
        val selectLabel = stringResource(Res.string.desktop_action_select)
        val deselectLabel = stringResource(Res.string.desktop_action_deselect)
        val copyPathLabel = stringResource(Res.string.desktop_action_copy_path)
        val moveToTrashLabel = stringResource(Res.string.desktop_action_move_to_trash)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(notes, key = { it.id.path.relativePath }) { note ->
                    val isSelected = note.id in selection.noteIds
                    val isActive = note.id == activeNoteId
                    PlatformContextMenuArea(
                        items = {
                            listOf(
                                LoomaContextMenuItem(openLabel) { onNoteClick(note.id) },
                                LoomaContextMenuItem(editLabel) { onEditNote(note.id) },
                                LoomaContextMenuItem(if (isSelected) deselectLabel else selectLabel) {
                                    onNoteCtrlClick(note.id)
                                },
                                LoomaContextMenuItem(copyPathLabel) { onCopyNotePath(note.id) },
                                LoomaContextMenuItem(moveToTrashLabel) { onDeleteSingleNote(note.id) },
                            )
                        },
                    ) {
                        DesktopNoteListItem(
                            note = note,
                            snippet = snippetsById[note.id],
                            isSelected = isSelected,
                            isActive = isActive,
                            onClick = { onNoteClick(note.id) },
                            onLongClick = { onNoteLongClick(note.id) },
                            onCtrlClick = { onNoteCtrlClick(note.id) },
                            onShiftClick = { onNoteShiftClick(note.id) },
                        )
                    }
                }
            }
            LazyListScrollbar(
                state = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(),
            )
        }

        if (activeWork.isNotEmpty()) {
            DesktopWorkStatusBar(
                items = activeWork,
                onCancel = onCancelWork,
            )
        }
    }
}

@Composable
private fun DesktopNoteListItem(
    note: NoteEntry,
    snippet: String?,
    isSelected: Boolean,
    isActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCtrlClick: () -> Unit,
    onShiftClick: () -> Unit,
) {
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        isActive -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(onCtrlClick, onShiftClick) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val mods = currentEvent.keyboardModifiers
                    val handled = when {
                        mods.isShiftPressed -> {
                            onShiftClick()
                            true
                        }
                        mods.isCtrlPressed || mods.isMetaPressed -> {
                            onCtrlClick()
                            true
                        }
                        else -> false
                    }
                    if (handled) {
                        down.consume()
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = note.title,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = note.id.path.relativePath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!snippet.isNullOrBlank()) {
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun DesktopNoteDetailPane(
    graph: LoomaGraph,
    noteId: NoteId,
    isNewNote: Boolean = false,
    noteEditorPrefs: Flow<NoteEditorPrefs> = remember { flowOf(NoteEditorPrefs()) },
    isEditing: Boolean,
    saveTrigger: Int,
    reloadTrigger: Int = 0,
    onToggleEdit: () -> Unit,
    onBack: () -> Unit,
    onNoteMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
    onRegisterLeaveGuard: (((() -> Unit) -> Unit)?) -> Unit = {},
    onStatus: (String) -> Unit,
    onError: (String?) -> Unit,
) {
    val storagePort = remember(graph) { graph.notes.asStoragePort() }
    val wikiPort = remember(graph) { graph.noteIndex.asWikiPort() }
    DesktopNoteDetailPaneContent(
        storage = storagePort,
        wiki = wikiPort,
        noteEditorPrefs = noteEditorPrefs,
        noteId = noteId,
        isNewNote = isNewNote,
        isEditing = isEditing,
        saveTrigger = saveTrigger,
        reloadTrigger = reloadTrigger,
        onToggleEdit = onToggleEdit,
        onBack = onBack,
        onNoteMoved = onNoteMoved,
        onRegisterLeaveGuard = onRegisterLeaveGuard,
        onInsertImage = graph.imageInserter?.let { inserter ->
            { picked, id ->
                inserter.insert(media = picked, note = id)
            }
        },
        onStatus = onStatus,
        onError = onError,
    )
}

@Composable
internal fun DesktopNoteDetailPaneContent(
    storage: NoteStoragePort,
    wiki: NoteWikiPort,
    noteEditorPrefs: Flow<NoteEditorPrefs>,
    noteId: NoteId,
    isNewNote: Boolean = false,
    isEditing: Boolean,
    saveTrigger: Int,
    reloadTrigger: Int = 0,
    onToggleEdit: () -> Unit,
    onBack: () -> Unit,
    onNoteMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
    onRegisterLeaveGuard: (((() -> Unit) -> Unit)?) -> Unit = {},
    onInsertImage: (suspend (PickedMedia, NoteId) -> ImageInsertResult)? = null,
    onStatus: (String) -> Unit,
    onError: (String?) -> Unit,
) {
    LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val latestOnNoteMoved by rememberUpdatedState(onNoteMoved)
    val session = remember(storage, wiki, noteId) {
        NoteSession(
            scope = scope,
            notes = storage,
            index = wiki,
            prefs = noteEditorPrefs,
            initialId = noteId,
            isNewNote = isNewNote,
            onMoved = { oldId, newId -> latestOnNoteMoved(oldId, newId) },
        )
    }
    val state by session.uiState.collectAsState()
    val buffer = session.buffer
    val controller = remember(buffer) { NoteEditorController(buffer) }
    val titleBuffer = remember(session) { TextFieldState(state.fileName) }
    val titleFocus = remember { FocusRequester() }
    val formatState = remember(buffer) { mutableStateOf(MarkdownFormatState()) }
    val fences = remember(buffer) { FenceIndex() }
    var linkPanelOpen by remember(session) { mutableStateOf(false) }
    var titleError by remember(session) { mutableStateOf<NoteTitleError?>(null) }
    var pendingLeaveAction by remember(session) { mutableStateOf<(() -> Unit)?>(null) }
    val readListState = rememberLazyListState()

    val clearFocusForLeave: () -> Unit = {
        focusManager.clearFocus(force = true)
        controller.clearFocus()
    }

    val requestLeaveWith: (() -> Unit) -> Unit = { onLeft ->
        pendingLeaveAction = onLeft
        session.requestLeave(
            clearFocus = clearFocusForLeave,
            onLeft = {
                pendingLeaveAction = null
                onLeft()
            },
        )
    }

    DisposableEffect(session) {
        onRegisterLeaveGuard(requestLeaveWith)
        onDispose {
            onRegisterLeaveGuard(null)
            session.onBackground()
        }
    }

    if (isEditing && state.load == NoteLoad.Ready) {
        LaunchedEffect(buffer) {
            snapshotFlow { buffer.version to buffer.selection }.collectLatest { (_, selection) ->
                delay(48)
                val text = buffer.snapshot()
                formatState.value = withContext(Dispatchers.Default) {
                    MarkdownEditing.formatState(text, TextSelection(selection.start, selection.end), fences)
                }
            }
        }
    }

    var lastHandledReloadTrigger by remember(session) { mutableStateOf(reloadTrigger) }
    LaunchedEffect(session, reloadTrigger) {
        if (reloadTrigger != lastHandledReloadTrigger) {
            lastHandledReloadTrigger = reloadTrigger
            session.onStart()
        }
    }

    LaunchedEffect(saveTrigger) {
        if (saveTrigger > 0) {
            clearFocusForLeave()
            session.retrySave()
        }
    }

    LaunchedEffect(state.notices) {
        for (notice in state.notices) {
            when (notice) {
                is NoteNotice.Renamed -> {
                    titleError = null
                    val message = when {
                        notice.linksFailed > 0 -> getString(Res.string.editor_rename_links_failed, notice.linksFailed)
                        notice.linksUpdated > 0 -> getString(Res.string.editor_rename_links, notice.linksUpdated)
                        else -> null
                    }
                    if (message != null) {
                        onStatus(message)
                    }
                }
                is NoteNotice.TitleFailed -> {
                    titleError = notice.error
                    val msg = when (notice.error) {
                        NoteTitleError.InvalidName -> getString(Res.string.editor_rename_invalid)
                        NoteTitleError.NameTaken -> getString(Res.string.editor_rename_taken)
                        NoteTitleError.Stalled -> getString(Res.string.editor_rename_stalled)
                        NoteTitleError.Blocked -> getString(Res.string.editor_rename_blocked)
                        NoteTitleError.Failed -> getString(Res.string.editor_rename_failed)
                    }
                    onError(msg)
                }
                is NoteNotice.ImageFailed -> {
                    onError(notice.detail ?: "Image insert failed (${notice.failure})")
                }
                NoteNotice.PassageChanged -> Unit
            }
            session.onNoticeShown(notice)
        }
    }

    val pickImage = rememberImagePicker(
        maxBytes = MAX_IMAGE_BYTES,
        onPicked = { picked ->
            val inserter = onInsertImage ?: return@rememberImagePicker
            onError(null)
            session.insertImageWith(
                insert = { id ->
                    inserter(
                        PickedMedia(
                            bytes = picked.bytes,
                            displayName = picked.displayName,
                            mimeType = picked.mimeType,
                        ),
                        id,
                    )
                },
                onInserted = {
                    onStatus("Inserted image")
                    controller.requestFocus()
                },
            )
        },
        onTooLarge = { onError("Selected image exceeds maximum size (${ImageInsertFailure.ImageTooLarge})") },
        onError = { onError(it ?: "Failed to read image") },
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { requestLeaveWith(onBack) }) {
                    Text(stringResource(Res.string.nav_back))
                }
                if (state.load == NoteLoad.Ready) {
                    NoteTitleField(
                        buffer = titleBuffer,
                        fileName = state.fileName,
                        isNewNote = state.isNewNote,
                        textStyle = MaterialTheme.typography.titleLarge,
                        focusRequester = titleFocus,
                        onCommit = session::commitTitle,
                        onFocusChange = {},
                        isRenaming = state.isRenaming,
                        error = titleError,
                        onDone = { controller.requestFocus() },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = state.fileName,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.hasEdits && state.load == NoteLoad.Ready) {
                    Button(
                        onClick = {
                            clearFocusForLeave()
                            session.retrySave()
                        },
                        enabled = !state.isSaving,
                    ) {
                        Text(stringResource(Res.string.dialog_save))
                    }
                }
                if (state.load == NoteLoad.Ready) {
                    OutlinedButton(onClick = onToggleEdit) {
                        Text(
                            stringResource(
                                if (isEditing) Res.string.desktop_action_read else Res.string.desktop_action_edit,
                            ),
                        )
                    }
                }
            }
        }

        if (state.load == NoteLoad.Ready) {
            NoteSaveBanner(
                state = state,
                onRetry = session::retrySave,
                onExport = {},
                onReload = session::reloadFromDisk,
                onOverwrite = session::overwrite,
            )
        }

        HorizontalDivider()

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (val load = state.load) {
                NoteLoad.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                is NoteLoad.ReadOnly -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(Res.string.editor_encoding_readonly),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        SelectionContainer {
                            Text(load.preview)
                        }
                    }
                }
                NoteLoad.TooLarge -> {
                    Text(
                        text = stringResource(Res.string.editor_too_large),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                NoteLoad.Missing, NoteLoad.Failed -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.editor_load_failed),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        OutlinedButton(onClick = session::load) {
                            Text(stringResource(Res.string.editor_reload))
                        }
                    }
                }
                NoteLoad.Ready -> {
                    if (isEditing) {
                        NoteBodyEditor(
                            controller = controller,
                            active = true,
                            onScrollChanged = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val readBody = remember(buffer.version) { buffer.snapshot() }
                        SelectionContainer {
                            LazyColumn(
                                state = readListState,
                                modifier = Modifier.fillMaxSize().padding(end = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val paragraphs = readBody.split("\n\n").ifEmpty { listOf("") }
                                items(paragraphs.size) { index ->
                                    Text(
                                        text = paragraphs[index],
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                        LazyListScrollbar(
                            state = readListState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }

        if (isEditing && state.load == NoteLoad.Ready) {
            if (linkPanelOpen) {
                WikiLinkPanel(
                    candidates = state.wiki.linkables,
                    onPick = { picked ->
                        val ref = WikiLinkMatcher.referenceFor(picked, state.wiki.linkables)
                        buffer.insertAtSelection("[[$ref]]", isolateUndo = true)
                        linkPanelOpen = false
                        controller.requestFocus()
                    },
                    onDismiss = {
                        linkPanelOpen = false
                        controller.requestFocus()
                    },
                )
            }
            NoteFormatBar(
                formatState = formatState.value,
                canUndo = buffer.canUndo,
                canRedo = buffer.canRedo,
                onCommand = { command -> buffer.apply(command) },
                onUndo = { buffer.undo() },
                onRedo = { buffer.redo() },
                onWikiLink = { linkPanelOpen = !linkPanelOpen },
                wikiLinkOpen = linkPanelOpen,
                toolbarOrder = state.toolbarOrder,
                isUploadingImage = state.isInsertingImage,
                onInsertImage = pickImage,
            )
        }
    }

    if (state.leave == NoteLeave.Blocked) {
        NoteLeaveDialog(
            state = state,
            onRetry = {
                session.saveThenLeave(force = false) {
                    val action = pendingLeaveAction
                    pendingLeaveAction = null
                    action?.invoke()
                }
            },
            onOverwrite = {
                session.saveThenLeave(force = true) {
                    val action = pendingLeaveAction
                    pendingLeaveAction = null
                    action?.invoke()
                }
            },
            onDiscard = {
                session.discardAndLeave {
                    val action = pendingLeaveAction
                    pendingLeaveAction = null
                    action?.invoke()
                }
            },
            onDismiss = {
                pendingLeaveAction = null
                session.dismissLeaveBlocked()
            },
        )
    }
}

@Composable
private fun DesktopShortcutsDialog(onDismiss: () -> Unit) {
    LocalAppLanguage.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.desktop_menu_keyboard_shortcuts)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.desktop_shortcut_new_note), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_open_vault), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_filter_notes), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_save_note), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_toggle_mode), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_select_all), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_multi_select), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_zoom), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_back), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_refresh), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.desktop_action_close))
            }
        },
    )
}

@Composable
private fun DesktopWorkStatusBar(
    items: List<ActiveBackgroundWork>,
    onCancel: (ActiveBackgroundWork) -> Unit,
) {
    LocalAppLanguage.current
    val queuedLabel = stringResource(Res.string.desktop_work_queued)
    val runningLabel = stringResource(Res.string.desktop_work_running)
    val cancelLabel = stringResource(Res.string.dialog_cancel)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (item in items) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val detail = when (val status = item.status) {
                                BackgroundWorkStatus.Queued -> queuedLabel
                                is BackgroundWorkStatus.Running -> {
                                    val label = status.label
                                    when {
                                        status.total > 0 && label != null ->
                                            "$label (${status.completed}/${status.total})"
                                        status.total > 0 -> "${status.completed}/${status.total}"
                                        label != null -> label
                                        else -> runningLabel
                                    }
                                }
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { onCancel(item) }) {
                            Text(cancelLabel)
                        }
                    }
                    when (val status = item.status) {
                        is BackgroundWorkStatus.Running if status.total > 0 -> {
                            LinearProgressIndicator(
                                progress = { (status.completed.toFloat() / status.total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
