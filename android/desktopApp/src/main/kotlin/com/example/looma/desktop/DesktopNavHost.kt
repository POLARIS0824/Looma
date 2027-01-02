package com.example.looma.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.looma.LaunchGate
import com.example.looma.core.ui.components.LocalDesktopNoticeHandler
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.DesktopShortcutRegistry
import com.example.looma.core.ui.input.LocalDesktopShortcutRegistry
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.note.ui.editor.DesktopEditorFocusHost
import com.example.looma.feature.note.ui.editor.DesktopNoteMediaDropHost
import com.example.looma.feature.note.ui.editor.LocalDesktopEditorFocusHost
import com.example.looma.feature.note.ui.editor.LocalDesktopNoteMediaDropHost
import com.example.looma.navigation.LoomaNavController
import com.example.looma.navigation.LoomaNavGraph
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.desktop_action_close
import com.example.looma.shared.resources.desktop_drop_overlay_images
import com.example.looma.shared.resources.desktop_drop_overlay_markdown
import com.example.looma.shared.resources.desktop_drop_overlay_mixed
import com.example.looma.shared.resources.desktop_error_create_note
import com.example.looma.shared.resources.desktop_error_drop_image_requires_edit_mode
import com.example.looma.shared.resources.desktop_error_drop_unsupported_files
import com.example.looma.shared.resources.desktop_error_import_files
import com.example.looma.shared.resources.desktop_menu_keyboard_shortcuts
import com.example.looma.shared.resources.desktop_shortcut_back
import com.example.looma.shared.resources.desktop_shortcut_filter_notes
import com.example.looma.shared.resources.desktop_shortcut_multi_select
import com.example.looma.shared.resources.desktop_shortcut_new_note
import com.example.looma.shared.resources.desktop_shortcut_open_vault
import com.example.looma.shared.resources.desktop_shortcut_quit
import com.example.looma.shared.resources.desktop_shortcut_refresh
import com.example.looma.shared.resources.desktop_shortcut_save_note
import com.example.looma.shared.resources.desktop_shortcut_select_all
import com.example.looma.shared.resources.desktop_shortcut_toggle_layout
import com.example.looma.shared.resources.desktop_shortcut_toggle_mode
import com.example.looma.shared.resources.desktop_shortcut_zoom
import com.example.looma.shared.resources.desktop_status_imported_files
import com.example.looma.shared.resources.desktop_status_skipped_existing_files
import com.example.looma.shared.resources.desktop_status_vault_refreshed
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

class DesktopHostActions(
    val onNewNote: () -> Unit,
    val onOpenVault: () -> Unit,
    val onRefresh: () -> Unit,
    val onNavigateBack: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onShowShortcuts: () -> Unit,
    val onDropFiles: (ClassifiedDroppedFiles) -> Unit,
    val onUnsupportedDrop: (List<File>) -> Unit = {},
    val onWindowFocusGained: () -> Unit = {},
    val onWindowFocusLost: () -> Unit = {},
    val onWindowBackground: () -> Unit = {},
    val onRequestQuit: () -> Unit = {},
)

@Composable
fun DesktopNavHost(
    container: DesktopAppContainer,
    desktopApp: DesktopAppGraph,
    appearanceLoaded: Boolean = true,
    dragOverlayState: DesktopDragOverlayState = DesktopDragOverlayState.Hidden,
    fileOpenChannel: ReceiveChannel<File>? = null,
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomReset: () -> Unit = {},
    onRestoreWindow: () -> Unit = {},
    onQuit: () -> Unit = {},
    onBindActions: (DesktopHostActions) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val launchGate = remember { LaunchGate() }
    val navController = remember { LoomaNavController() }
    val snackbarHostState = remember { SnackbarHostState() }
    val editorFocusHost = remember { DesktopEditorFocusHost() }
    val noteMediaDropHost = remember { DesktopNoteMediaDropHost() }
    val shortcutRegistry = remember { DesktopShortcutRegistry() }
    val rootFocusRequester = remember { FocusRequester() }
    var rootHasFocus by remember { mutableStateOf(false) }
    var showShortcutsDialog by remember { mutableStateOf(false) }
    val latestOnQuit by rememberUpdatedState(onQuit)
    val latestOnRestoreWindow by rememberUpdatedState(onRestoreWindow)
    val quitCoordinator = remember(navController) {
        DesktopQuitCoordinator(
            activeNoteGuard = { navController.activeNoteGuard },
            restoreWindow = { latestOnRestoreWindow() },
            completeShutdown = { latestOnQuit() },
        )
    }

    DisposableEffect(navController, quitCoordinator) {
        navController.onActiveNoteLeaveStateChanged = quitCoordinator::onActiveNoteLeaveStateChanged
        navController.onActiveNoteLeft = quitCoordinator::onActiveNoteLeft
        onDispose {
            if (navController.onActiveNoteLeaveStateChanged == quitCoordinator::onActiveNoteLeaveStateChanged) {
                navController.onActiveNoteLeaveStateChanged = null
            }
            if (navController.onActiveNoteLeft == quitCoordinator::onActiveNoteLeft) {
                navController.onActiveNoteLeft = null
            }
        }
    }

    val vaultStatus by desktopApp.vaultProvider.status.collectAsState()
    val syncController = remember(desktopApp, navController) {
        DesktopVaultSyncController(
            graph = desktopApp.graph,
            vaultWatcher = desktopApp.bindings.vaultWatcher,
            onNotifyActiveNote = navController::notifyActiveNoteExternalChange,
            onError = { message ->
                if (!message.isNullOrBlank()) {
                    scope.launch { snackbarHostState.showSnackbar(message) }
                }
            },
        )
    }

    LaunchedEffect(vaultStatus) {
        syncController.onVaultStatusChanged(vaultStatus)
    }

    LaunchedEffect(desktopApp.bindings.vaultWatcher) {
        desktopApp.bindings.vaultWatcher.events.collect { event ->
            syncController.onWatcherEvent(event, desktopApp.vaultProvider.status.value)
        }
    }

    val readyVault = (vaultStatus as? VaultStatus.Ready)?.vault
    LaunchedEffect(fileOpenChannel, readyVault) {
        val vault = readyVault ?: return@LaunchedEffect
        val channel = fileOpenChannel ?: return@LaunchedEffect
        for (file in channel) {
            try {
                when (
                    val outcome = openDesktopMarkdownFile(
                        file = file,
                        vault = vault,
                        noteStore = desktopApp.graph.notes,
                        noteIndex = desktopApp.graph.noteIndex,
                    )
                ) {
                    is DesktopFileOpenOutcome.OpenedExisting -> {
                        navController.openNote(outcome.noteId)
                    }
                    is DesktopFileOpenOutcome.Imported -> {
                        navController.openNote(outcome.noteId)
                        snackbarHostState.showSnackbar(
                            getString(Res.string.desktop_status_imported_files, 1),
                        )
                    }
                    is DesktopFileOpenOutcome.SkippedExisting -> {
                        navController.openNote(outcome.noteId)
                        snackbarHostState.showSnackbar(
                            getString(Res.string.desktop_status_skipped_existing_files, 1),
                        )
                    }
                    DesktopFileOpenOutcome.Ignored -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val fallback = getString(Res.string.desktop_error_import_files)
                snackbarHostState.showSnackbar(error.message?.takeIf { it.isNotBlank() } ?: fallback)
            }
        }
    }

    val createNote: () -> Unit = {
        if (desktopApp.vaultProvider.status.value !is VaultStatus.Ready) {
            navController.openVaultSetup()
        } else {
            scope.launch {
                runCatching { desktopApp.graph.notes.create(title = "", content = "") }
                    .onSuccess { created -> navController.openNote(created.id, isNew = true) }
                    .onFailure { error ->
                        val fallback = getString(Res.string.desktop_error_create_note)
                        snackbarHostState.showSnackbar(error.message?.takeIf { it.isNotBlank() } ?: fallback)
                    }
            }
        }
    }

    val refreshVault: () -> Unit = {
        scope.launch {
            if (syncController.onManualRefresh()) {
                snackbarHostState.showSnackbar(getString(Res.string.desktop_status_vault_refreshed))
            }
        }
    }

    val handleDroppedFiles: (ClassifiedDroppedFiles) -> Unit = { classified ->
        if (classified.markdownFiles.isNotEmpty() && desktopApp.vaultProvider.status.value is VaultStatus.Ready) {
            scope.launch {
                runCatching { importMarkdownFilesDetailed(classified.markdownFiles, desktopApp.graph.notes) }
                    .onSuccess { result ->
                        if (result.imported.isNotEmpty()) {
                            desktopApp.graph.noteIndex.refresh(force = false)
                            navController.openNote(result.imported.first())
                            snackbarHostState.showSnackbar(
                                getString(Res.string.desktop_status_imported_files, result.imported.size),
                            )
                        } else if (result.skippedExisting.isNotEmpty()) {
                            navController.openNote(result.skippedExisting.first())
                            snackbarHostState.showSnackbar(
                                getString(Res.string.desktop_status_skipped_existing_files, result.skippedExisting.size),
                            )
                        }
                    }
                    .onFailure { error ->
                        val fallback = getString(Res.string.desktop_error_import_files)
                        snackbarHostState.showSnackbar(error.message?.takeIf { it.isNotBlank() } ?: fallback)
                    }
            }
        }
        if (classified.imageFiles.isNotEmpty()) {
            if (!noteMediaDropHost.hasActiveEditor) {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        getString(Res.string.desktop_error_drop_image_requires_edit_mode),
                    )
                }
            } else {
                scope.launch {
                    val items = readDroppedImageFiles(classified.imageFiles)
                    if (!noteMediaDropHost.dispatch(items)) {
                        snackbarHostState.showSnackbar(
                            getString(Res.string.desktop_error_drop_image_requires_edit_mode),
                        )
                    }
                }
            }
        }
    }

    val handleUnsupportedDrop: (List<File>) -> Unit = { files ->
        if (files.isNotEmpty()) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    getString(Res.string.desktop_error_drop_unsupported_files),
                )
            }
        }
    }

    val hostActions = remember(
        desktopApp,
        navController,
        syncController,
        editorFocusHost,
        noteMediaDropHost,
        shortcutRegistry,
        quitCoordinator,
    ) {
        DesktopHostActions(
            onNewNote = createNote,
            onOpenVault = navController::openVaultSetup,
            onRefresh = refreshVault,
            onNavigateBack = {
                dispatchDesktopShortcut(
                    shortcut = DesktopShortcut.NavigateBack,
                    editorFocusHost = editorFocusHost,
                    shortcutRegistry = shortcutRegistry,
                    onNavigateBack = navController::tryNavigateUp,
                    onNewNote = createNote,
                    onOpenVault = navController::openVaultSetup,
                    onRefresh = refreshVault,
                    onZoomIn = onZoomIn,
                    onZoomOut = onZoomOut,
                    onZoomReset = onZoomReset,
                    onQuit = quitCoordinator::requestQuit,
                )
            },
            onOpenSettings = navController::openSettings,
            onShowShortcuts = { showShortcutsDialog = true },
            onDropFiles = handleDroppedFiles,
            onUnsupportedDrop = handleUnsupportedDrop,
            onWindowFocusGained = {
                scope.launch {
                    syncController.onWindowFocusGained(desktopApp.vaultProvider.status.value)
                }
            },
            onWindowFocusLost = navController::flushActiveNoteToBackground,
            onWindowBackground = navController::flushActiveNoteToBackground,
            onRequestQuit = quitCoordinator::requestQuit,
        )
    }

    DisposableEffect(hostActions) {
        onBindActions(hostActions)
        onDispose {}
    }

    LaunchedEffect(rootHasFocus) {
        if (!rootHasFocus) {
            withFrameNanos { }
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    CompositionLocalProvider(
        LocalDesktopNoticeHandler provides { message ->
            scope.launch { snackbarHostState.showSnackbar(message) }
        },
        LocalDesktopEditorFocusHost provides editorFocusHost,
        LocalDesktopNoteMediaDropHost provides noteMediaDropHost,
        LocalDesktopShortcutRegistry provides shortcutRegistry,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .focusRequester(rootFocusRequester)
                .onFocusChanged { rootHasFocus = it.hasFocus }
                .focusable()
                .desktopShortcuts { shortcut ->
                    dispatchDesktopShortcut(
                        shortcut = shortcut,
                        editorFocusHost = editorFocusHost,
                        shortcutRegistry = shortcutRegistry,
                        onNavigateBack = navController::tryNavigateUp,
                        onNewNote = createNote,
                        onOpenVault = navController::openVaultSetup,
                        onRefresh = refreshVault,
                        onZoomIn = onZoomIn,
                        onZoomOut = onZoomOut,
                        onZoomReset = onZoomReset,
                        onQuit = quitCoordinator::requestQuit,
                    )
                },
        ) {
            LoomaNavGraph(
                app = container,
                launchGate = launchGate,
                appearanceLoaded = appearanceLoaded,
                navController = navController,
                modifier = Modifier.fillMaxSize(),
            )
            DesktopDropOverlay(
                state = dragOverlayState,
                hasActiveEditor = noteMediaDropHost.hasActiveEditor,
                modifier = Modifier.fillMaxSize(),
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
        if (showShortcutsDialog) {
            DesktopShortcutsDialog(onDismiss = { showShortcutsDialog = false })
        }
    }
}

@Composable
internal fun DesktopDropOverlay(
    state: DesktopDragOverlayState,
    hasActiveEditor: Boolean,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = state is DesktopDragOverlayState.Active,
        enter = fadeIn(motion.fastEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
        modifier = modifier,
    ) {
        val activeState = state as? DesktopDragOverlayState.Active ?: return@AnimatedVisibility
        val isImageWithoutEditor = activeState.kind == DesktopDropKind.Image && !hasActiveEditor
        val message = when (activeState.kind) {
            DesktopDropKind.Image -> if (hasActiveEditor) {
                stringResource(Res.string.desktop_drop_overlay_images)
            } else {
                stringResource(Res.string.desktop_error_drop_image_requires_edit_mode)
            }
            DesktopDropKind.Markdown -> stringResource(Res.string.desktop_drop_overlay_markdown)
            DesktopDropKind.Mixed, DesktopDropKind.Generic -> stringResource(Res.string.desktop_drop_overlay_mixed)
        }
        val borderColor = if (isImageWithoutEditor) {
            MaterialTheme.colorScheme.outline
        } else {
            MaterialTheme.colorScheme.primary
        }
        val containerColor = if (isImageWithoutEditor) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
        val contentColor = if (isImageWithoutEditor) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .border(
                    border = BorderStroke(2.dp, borderColor),
                    shape = MaterialTheme.shapes.extraLarge,
                )
                .testTag("desktop_drop_overlay"),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = containerColor,
                contentColor = contentColor,
                tonalElevation = 6.dp,
                shadowElevation = 4.dp,
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
internal fun DesktopShortcutsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.desktop_menu_keyboard_shortcuts)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.desktop_shortcut_new_note), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_open_vault), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_save_note), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_toggle_mode), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_filter_notes), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_select_all), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_multi_select), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_toggle_layout), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_zoom), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_back), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_refresh), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.desktop_shortcut_quit), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.desktop_action_close))
            }
        },
    )
}

internal fun dispatchDesktopShortcut(
    shortcut: DesktopShortcut,
    editorFocusHost: DesktopEditorFocusHost,
    shortcutRegistry: DesktopShortcutRegistry,
    onNavigateBack: () -> Boolean,
    onNewNote: () -> Unit,
    onOpenVault: () -> Unit,
    onRefresh: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomReset: () -> Unit,
    onQuit: () -> Unit,
): Boolean {
    when (shortcut) {
        DesktopShortcut.SelectAll -> if (editorFocusHost.selectAll()) return true
        DesktopShortcut.NavigateBack -> if (editorFocusHost.escape()) return true
        else -> Unit
    }

    if (shortcutRegistry.dispatch(shortcut)) return true

    if (shortcut == DesktopShortcut.NavigateBack) {
        return onNavigateBack()
    }

    return when (shortcut) {
        DesktopShortcut.NewNote -> {
            onNewNote()
            true
        }
        DesktopShortcut.OpenVault -> {
            onOpenVault()
            true
        }
        DesktopShortcut.Refresh -> {
            onRefresh()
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
        DesktopShortcut.Quit -> {
            onQuit()
            true
        }
        DesktopShortcut.Search,
        DesktopShortcut.Save,
        DesktopShortcut.ToggleEditMode,
        DesktopShortcut.SelectAll,
        DesktopShortcut.ToggleLayout,
        DesktopShortcut.NavigateBack,
        -> false
    }
}
