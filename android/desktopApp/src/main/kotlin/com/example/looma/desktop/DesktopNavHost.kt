package com.example.looma.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.looma.LaunchGate
import com.example.looma.core.ui.components.LocalDesktopNoticeHandler
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.note.ui.editor.DesktopEditorFocusHost
import com.example.looma.feature.note.ui.editor.LocalDesktopEditorFocusHost
import com.example.looma.navigation.LoomaNavController
import com.example.looma.navigation.LoomaNavGraph
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.desktop_action_close
import com.example.looma.shared.resources.desktop_error_create_note
import com.example.looma.shared.resources.desktop_error_import_files
import com.example.looma.shared.resources.desktop_menu_keyboard_shortcuts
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
import com.example.looma.shared.resources.desktop_status_imported_files
import com.example.looma.shared.resources.desktop_status_vault_refreshed
import java.io.File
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
    val onImportFiles: (List<File>) -> Unit,
    val onWindowFocusGained: () -> Unit = {},
)

@Composable
fun DesktopNavHost(
    container: DesktopAppContainer,
    desktopApp: DesktopAppGraph,
    appearanceLoaded: Boolean = true,
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomReset: () -> Unit = {},
    onQuit: () -> Unit = {},
    onBindActions: (DesktopHostActions) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val launchGate = remember { LaunchGate() }
    val navController = remember { LoomaNavController() }
    val snackbarHostState = remember { SnackbarHostState() }
    val editorFocusHost = remember { DesktopEditorFocusHost() }
    var showShortcutsDialog by remember { mutableStateOf(false) }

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

    val importFiles: (List<File>) -> Unit = { files ->
        if (desktopApp.vaultProvider.status.value is VaultStatus.Ready) {
            scope.launch {
                runCatching { importMarkdownFiles(files, desktopApp.graph.notes) }
                    .onSuccess { imported ->
                        if (imported.isNotEmpty()) {
                            desktopApp.graph.noteIndex.refresh(force = false)
                            navController.openNote(imported.first())
                            snackbarHostState.showSnackbar(
                                getString(Res.string.desktop_status_imported_files, imported.size),
                            )
                        }
                    }
                    .onFailure { error ->
                        val fallback = getString(Res.string.desktop_error_import_files)
                        snackbarHostState.showSnackbar(error.message?.takeIf { it.isNotBlank() } ?: fallback)
                    }
            }
        }
    }

    val hostActions = remember(desktopApp, navController, syncController) {
        DesktopHostActions(
            onNewNote = createNote,
            onOpenVault = navController::openVaultSetup,
            onRefresh = refreshVault,
            onNavigateBack = navController::navigateUp,
            onOpenSettings = navController::openSettings,
            onShowShortcuts = { showShortcutsDialog = true },
            onImportFiles = importFiles,
            onWindowFocusGained = {
                scope.launch {
                    syncController.onWindowFocusGained(desktopApp.vaultProvider.status.value)
                }
            },
        )
    }

    DisposableEffect(hostActions) {
        onBindActions(hostActions)
        onDispose {}
    }

    CompositionLocalProvider(
        LocalDesktopNoticeHandler provides { message ->
            scope.launch { snackbarHostState.showSnackbar(message) }
        },
        LocalDesktopEditorFocusHost provides editorFocusHost,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .desktopShortcuts { shortcut ->
                    when (shortcut) {
                        DesktopShortcut.NewNote -> {
                            createNote()
                            true
                        }
                        DesktopShortcut.OpenVault -> {
                            navController.openVaultSetup()
                            true
                        }
                        DesktopShortcut.Refresh -> {
                            refreshVault()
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
                        else -> false
                    }
                },
        ) {
            LoomaNavGraph(
                app = container,
                launchGate = launchGate,
                appearanceLoaded = appearanceLoaded,
                navController = navController,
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
private fun DesktopShortcutsDialog(onDismiss: () -> Unit) {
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
