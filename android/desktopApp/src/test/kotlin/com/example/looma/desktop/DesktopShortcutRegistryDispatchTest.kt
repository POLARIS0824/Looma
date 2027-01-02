@file:OptIn(ExperimentalTestApi::class)

package com.example.looma.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.model.FolderPath
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.DesktopShortcutRegistry
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.home.HomeViewModel
import com.example.looma.feature.note.ui.editor.DesktopEditorFocusCallbacks
import com.example.looma.feature.note.ui.editor.DesktopEditorFocusHost
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopShortcutRegistryDispatchTest {

    @Test
    fun dispatchRespectsStrictPriorityOrderAndCoversAll13Shortcuts() {
        val log = mutableListOf<String>()
        val editorFocusHost = DesktopEditorFocusHost()
        val shortcutRegistry = DesktopShortcutRegistry()
        var editorSelectAllConsumes = true
        var editorEscapeConsumes = true
        var screenConsumesBack = true
        var navBackConsumes = true

        editorFocusHost.register(
            DesktopEditorFocusCallbacks(
                onSelectAll = {
                    log += "editor:SelectAll"
                    editorSelectAllConsumes
                },
                onEscape = {
                    log += "editor:NavigateBack"
                    editorEscapeConsumes
                },
            ),
        )

        shortcutRegistry.register { shortcut ->
            log += "home:$shortcut"
            when (shortcut) {
                DesktopShortcut.Search,
                DesktopShortcut.SelectAll,
                DesktopShortcut.ToggleLayout,
                -> true
                DesktopShortcut.NavigateBack -> screenConsumesBack
                else -> false
            }
        }
        shortcutRegistry.register { shortcut ->
            log += "note:$shortcut"
            when (shortcut) {
                DesktopShortcut.Save,
                DesktopShortcut.ToggleEditMode,
                -> true
                else -> false
            }
        }

        fun dispatch(shortcut: DesktopShortcut): Boolean = dispatchDesktopShortcut(
            shortcut = shortcut,
            editorFocusHost = editorFocusHost,
            shortcutRegistry = shortcutRegistry,
            onNavigateBack = {
                log += "nav:NavigateBack"
                navBackConsumes
            },
            onNewNote = { log += "global:NewNote" },
            onOpenVault = { log += "global:OpenVault" },
            onRefresh = { log += "global:Refresh" },
            onZoomIn = { log += "global:ZoomIn" },
            onZoomOut = { log += "global:ZoomOut" },
            onZoomReset = { log += "global:ZoomReset" },
            onQuit = { log += "global:Quit" },
        )

        // Priority 1: Focused editor wins for SelectAll and NavigateBack
        assertTrue(dispatch(DesktopShortcut.SelectAll))
        assertEquals(listOf("editor:SelectAll"), log)

        log.clear()
        assertTrue(dispatch(DesktopShortcut.NavigateBack))
        assertEquals(listOf("editor:NavigateBack"), log)

        // Priority 2: Editor declines -> top-of-stack Note handler -> Home handler
        log.clear()
        editorSelectAllConsumes = false
        assertTrue(dispatch(DesktopShortcut.SelectAll))
        assertEquals(listOf("editor:SelectAll", "note:SelectAll", "home:SelectAll"), log)

        log.clear()
        editorEscapeConsumes = false
        assertTrue(dispatch(DesktopShortcut.NavigateBack))
        assertEquals(listOf("editor:NavigateBack", "note:NavigateBack", "home:NavigateBack"), log)

        // Priority 3: Editor & screen handlers decline NavigateBack -> LoomaNavGraph back navigation
        log.clear()
        screenConsumesBack = false
        assertTrue(dispatch(DesktopShortcut.NavigateBack))
        assertEquals(
            listOf("editor:NavigateBack", "note:NavigateBack", "home:NavigateBack", "nav:NavigateBack"),
            log,
        )

        log.clear()
        navBackConsumes = false
        assertFalse(dispatch(DesktopShortcut.NavigateBack))
        assertEquals(
            listOf("editor:NavigateBack", "note:NavigateBack", "home:NavigateBack", "nav:NavigateBack"),
            log,
        )

        // Verify all 13 DesktopShortcut enum values are actively handled
        val handledShortcuts = mutableSetOf<DesktopShortcut>()
        editorSelectAllConsumes = true
        editorEscapeConsumes = true
        for (shortcut in DesktopShortcut.entries) {
            log.clear()
            if (dispatch(shortcut)) {
                handledShortcuts += shortcut
            }
        }
        assertEquals(DesktopShortcut.entries.toSet(), handledShortcuts)
    }

    @Test
    fun homeViewModelSelectAllVisibleNotesRespectsCurrentFolderAndEmptyFolder() {
        withDesktopHarness(
            notes = listOf(
                Triple(FolderPath.Root, "Root One", "Body 1"),
                Triple(FolderPath.Root, "Root Two", "Body 2"),
                Triple(FolderPath("Work"), "Work One", "Work Body"),
            ),
            extraFolders = listOf(FolderPath("EmptyDir")),
        ) { harness ->
            runBlocking {
                val vm = HomeViewModel(harness.desktopApp.graph.notes, harness.desktopApp.graph.noteIndex)
                vm.refresh().join()
                val loaded = vm.uiState.first { !it.isLoading && it.files.notes.size == 2 }
                assertEquals(2, loaded.files.notes.size)

                vm.selectAllVisibleNotes()
                val selectedRoot = vm.uiState.first { it.selectedIds.size == 2 }
                assertEquals(
                    loaded.files.notes.map { it.id }.toSet(),
                    selectedRoot.selectedIds,
                )

                vm.openFolder(FolderPath("Work"))
                val workState = vm.uiState.first { it.files.path == FolderPath("Work") }
                assertTrue(workState.selectedIds.isEmpty())

                vm.selectAllVisibleNotes()
                val selectedWork = vm.uiState.first { it.selectedIds.size == 1 }
                assertEquals(setOf(workState.files.notes.single().id), selectedWork.selectedIds)

                vm.openFolder(FolderPath("EmptyDir"))
                vm.uiState.first { it.files.path == FolderPath("EmptyDir") }
                vm.selectAllVisibleNotes()
                assertTrue(vm.uiState.value.selectedIds.isEmpty())
            }
        }
    }

    @Test
    fun homeShortcutsSearchSelectAllToggleLayoutAndEscapeWorkEndToEnd() {
        withDesktopHarness(
            notes = listOf(
                Triple(FolderPath.Root, "Alpha Note", "Alpha body"),
                Triple(FolderPath.Root, "Beta Note", "Beta body"),
                Triple(FolderPath("Projects"), "Project Note", "Project body"),
            ),
        ) { harness ->
            runDesktopComposeUiTest(width = 1200, height = 800, testTimeout = 15.seconds) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            DesktopNavHost(
                                container = harness.container,
                                desktopApp = harness.desktopApp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("desktop_nav_host"),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Alpha Note").fetchSemanticsNodes().isNotEmpty()
                }

                // Ctrl+Shift+L toggles between grid and list layout
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        withKeyDown(Key.ShiftLeft) {
                            pressKey(Key.L)
                        }
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithContentDescription("Show as grid").fetchSemanticsNodes().isNotEmpty()
                }

                // Ctrl+A selects all visible notes in root folder
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.A)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithText("2").fetchSemanticsNodes().isNotEmpty()
                }

                // Esc clears selection
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    pressKey(Key.Escape)
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithText("2").fetchSemanticsNodes().isEmpty()
                }

                // Enter subfolder, then Esc navigates back up to root
                onAllNodesWithText("Projects").onFirst().performClick()
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithText("Project Note").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    pressKey(Key.Escape)
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithText("Alpha Note").fetchSemanticsNodes().isNotEmpty()
                }

                // Ctrl+K opens and focuses search bar; Esc collapses it
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.K)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("home_search_close").fetchSemanticsNodes().isNotEmpty()
                }
                val expandedSearchFields = onAllNodesWithTag("home_search_field")
                val expandedSearchField = expandedSearchFields[expandedSearchFields.fetchSemanticsNodes().lastIndex]
                expandedSearchField.performKeyInput {
                    pressKey(Key.Escape)
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("home_search_close").fetchSemanticsNodes().isEmpty()
                }

                // Ctrl+F also opens search bar
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.F)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("home_search_close").fetchSemanticsNodes().isNotEmpty()
                }
            }
        }
    }

    @Test
    fun noteShortcutsSaveToggleModeEditorSelectAllAndEscapeWorkEndToEnd() {
        withDesktopHarness(
            notes = listOf(
                Triple(FolderPath.Root, "Editor Note", "Hello desktop shortcuts"),
            ),
        ) { harness ->
            runDesktopComposeUiTest(width = 1200, height = 800, testTimeout = 15.seconds) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            DesktopNavHost(
                                container = harness.container,
                                desktopApp = harness.desktopApp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("desktop_nav_host"),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Editor Note").fetchSemanticsNodes().isNotEmpty()
                }
                onAllNodesWithText("Editor Note").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithTag("desktop_editor_surface").fetchSemanticsNodes().isNotEmpty()
                }

                // Focus editor body and press Ctrl+A -> selects all note body text
                onNodeWithTag("desktop_editor_surface").performClick()
                onNodeWithTag("desktop_editor_surface").requestFocus()
                waitForIdle()

                onNodeWithTag("desktop_editor_surface").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.A)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    val range = onNodeWithTag("desktop_editor_surface")
                        .fetchSemanticsNode()
                        .config[SemanticsProperties.TextSelectionRange]
                    range == TextRange(0, "Hello desktop shortcuts".length)
                }

                // First Esc collapses selection without leaving the note
                onNodeWithTag("desktop_editor_surface").performKeyInput {
                    pressKey(Key.Escape)
                }
                waitUntil(timeoutMillis = 3_000L) {
                    val range = onNodeWithTag("desktop_editor_surface")
                        .fetchSemanticsNode()
                        .config[SemanticsProperties.TextSelectionRange]
                    range.collapsed
                }
                onNodeWithTag("desktop_editor_surface").assertIsDisplayed()

                // Ctrl+S saves and displays confirmation snackbar
                onNodeWithTag("desktop_editor_surface").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.S)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithText("Saved Editor Note").fetchSemanticsNodes().isNotEmpty()
                }

                // Ctrl+E toggles from Edit mode to Read mode and back to Edit mode
                onNodeWithTag("desktop_editor_surface").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.E)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("desktop_editor_surface").fetchSemanticsNodes().isEmpty()
                }
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.E)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("desktop_editor_surface").fetchSemanticsNodes().isNotEmpty()
                }

                // Esc with no selection leaves the note
                onNodeWithTag("desktop_nav_host").performKeyInput {
                    pressKey(Key.Escape)
                }
                waitUntil(timeoutMillis = 3_000L) {
                    onAllNodesWithTag("desktop_editor_surface").fetchSemanticsNodes().isEmpty()
                }
            }
        }
    }

    @Test
    fun noteTitleFieldCtrlASelectsTitleTextNativelyWithoutSelectingHomeNotes() {
        withDesktopHarness(
            notes = listOf(
                Triple(FolderPath.Root, "Title Target", "Body content"),
                Triple(FolderPath.Root, "Other Note", "Other body"),
            ),
        ) { harness ->
            runDesktopComposeUiTest(width = 1200, height = 800, testTimeout = 15.seconds) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            DesktopNavHost(
                                container = harness.container,
                                desktopApp = harness.desktopApp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("desktop_nav_host"),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Title Target").fetchSemanticsNodes().isNotEmpty()
                }
                onAllNodesWithText("Title Target").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithTag("desktop_editor_surface").fetchSemanticsNodes().isNotEmpty() &&
                        onAllNodesWithText("Title Target").fetchSemanticsNodes().size >= 2
                }

                // Click and focus the editable NoteTitleField (last node with "Title Target")
                val titleNodes = onAllNodesWithText("Title Target")
                val titleNode = titleNodes[titleNodes.fetchSemanticsNodes().lastIndex]
                titleNode.performClick()
                titleNode.requestFocus()
                waitForIdle()

                titleNode.performKeyInput {
                    withKeyDown(Key.CtrlLeft) {
                        pressKey(Key.A)
                    }
                }
                waitUntil(timeoutMillis = 3_000L) {
                    val range = titleNode
                        .fetchSemanticsNode()
                        .config[SemanticsProperties.TextSelectionRange]
                    range == TextRange(0, "Title Target".length)
                }
                // Home notes must NOT be selected
                assertTrue(onAllNodesWithText("2").fetchSemanticsNodes().isEmpty())
            }
        }
    }

    @Test
    fun desktopShortcutsDialogDisplaysWiredShortcutLabelsIncludingToggleLayout() {
        runDesktopComposeUiTest(width = 800, height = 600, testTimeout = 10.seconds) {
            setContent {
                ProvideAppLocale(language = AppLanguage.English) {
                    LoomaTheme {
                        DesktopShortcutsDialog(onDismiss = {})
                    }
                }
            }

            onNodeWithText("Ctrl+Shift+L: Toggle grid / list layout").assertIsDisplayed()
            onNodeWithText("Ctrl+S: Save active note").assertIsDisplayed()
            onNodeWithText("Ctrl+E: Toggle Edit / Read mode").assertIsDisplayed()
            onNodeWithText("Ctrl+K / Ctrl+F: Filter notes").assertIsDisplayed()
            onNodeWithText("Ctrl+A: Select all notes").assertIsDisplayed()
            onNodeWithText("Ctrl+Q: Quit").assertIsDisplayed()
        }
    }

    private class DesktopHarness(
        val desktopApp: DesktopAppGraph,
        val container: DesktopAppContainer,
    )

    private fun withDesktopHarness(
        notes: List<Triple<FolderPath, String, String>>,
        extraFolders: List<FolderPath> = emptyList(),
        block: (DesktopHarness) -> Unit,
    ) {
        val tempRoot = Files.createTempDirectory("looma-desktop-shortcuts-ui").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val dataDir = File(tempRoot, "data").apply { mkdirs() }
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val appPaths = AppPaths(dataDir)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = appScope,
            appPaths = appPaths,
        )
        runBlocking {
            for (folder in extraFolders) {
                if (folder != FolderPath.Root) {
                    File(vaultDir, folder.relativePath).mkdirs()
                }
            }
            for ((folder, title, content) in notes) {
                if (folder != FolderPath.Root) {
                    File(vaultDir, folder.relativePath).mkdirs()
                }
                desktopApp.graph.notes.create(title = title, content = content, folder = folder)
            }
            desktopApp.graph.noteIndex.refresh(force = true)
        }
        val container = DesktopAppContainer(desktopApp)
        try {
            block(DesktopHarness(desktopApp = desktopApp, container = container))
        } finally {
            appScope.cancel()
            desktopApp.close()
            tempRoot.deleteRecursively()
        }
    }
}
