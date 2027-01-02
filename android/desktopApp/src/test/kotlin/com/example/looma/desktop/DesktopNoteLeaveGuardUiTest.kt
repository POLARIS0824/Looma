@file:OptIn(ExperimentalTestApi::class)

package com.example.looma.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.note.asStoragePort
import com.example.looma.feature.note.asWikiPort
import com.example.looma.feature.note.data.NoteEditorPreferences
import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLoad
import com.example.looma.feature.note.ui.NoteRoute
import com.example.looma.feature.note.ui.NoteViewModel
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DesktopNoteLeaveGuardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ctrlQFlushesDirtyNoteBeforeCompletingShutdown() {
        withNoteHarness("Guard Quit Note", "Initial") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("edited ")
            }
            composeRule.waitForIdle()
            assertEquals("Initial", harness.noteFile.readText())

            composeRule.onNodeWithTag("note_editor_body").performClick()
            composeRule.onNodeWithTag("note_editor_body").performKeyInput {
                withKeyDown(Key.CtrlLeft) {
                    pressKey(Key.Q)
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.quitCount.get() == 1 }
            assertEquals("edited Initial", harness.noteFile.readText())
            assertEquals(0, harness.poppedCount.get())
        }
    }

    @Test
    fun blockedQuitRestoresWindowCancelsOnDismissAndCompletesOnOverwrite() {
        withNoteHarness("Conflict Quit Note", "Base") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("local ")
            }
            composeRule.waitForIdle()

            harness.noteFile.writeText("External disk change")
            harness.noteFile.setLastModified(System.currentTimeMillis() + 5_000L)

            composeRule.runOnUiThread {
                harness.quitCoordinator.requestQuit()
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Changes are not saved").assertIsDisplayed()
            assertEquals(0, harness.quitCount.get())
            assertTrue(harness.restoreCount.get() >= 1)
            assertTrue(harness.quitCoordinator.isQuitPending)

            composeRule.runOnUiThread {
                harness.viewModel.dismissLeaveBlocked()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isEmpty()
            }
            assertFalse(harness.quitCoordinator.isQuitPending)
            assertEquals(0, harness.quitCount.get())

            val restoresBefore = harness.restoreCount.get()
            composeRule.runOnUiThread {
                harness.quitCoordinator.requestQuit()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(harness.restoreCount.get() > restoresBefore)

            composeRule.onNode(hasAnyAncestor(isDialog()) and hasText("Overwrite")).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.quitCount.get() == 1 }
            assertEquals("local Base", harness.noteFile.readText())
        }
    }

    @Test
    fun blockedQuitCompletesOnDiscardWithoutOverwritingDisk() {
        withNoteHarness("Discard Quit Note", "Base") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection(" unsaved")
            }
            composeRule.waitForIdle()

            harness.noteFile.writeText("External truth")
            harness.noteFile.setLastModified(System.currentTimeMillis() + 5_000L)

            composeRule.runOnUiThread {
                harness.quitCoordinator.requestQuit()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Discard and go back").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.quitCount.get() == 1 }
            assertEquals("External truth", harness.noteFile.readText())
        }
    }

    @Test
    fun altLeftRoutesThroughLeaveGuardAndFlushesDirtyNote() {
        withNoteHarness("Back Guard Note", "Alpha") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("updated ")
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("desktop_shortcut_root").requestFocus()
            composeRule.onNodeWithTag("desktop_shortcut_root").performKeyInput {
                withKeyDown(Key.AltLeft) {
                    pressKey(Key.DirectionLeft)
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.poppedCount.get() == 1 }
            assertEquals("updated Alpha", harness.noteFile.readText())
            assertEquals(0, harness.quitCount.get())
        }
    }

    @Test
    fun escapeRoutesThroughLeaveGuardAndFlushesDirtyNote() {
        withNoteHarness("Esc Guard Note", "Gamma") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("escaped ")
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("note_editor_body").performClick()
            composeRule.onNodeWithTag("note_editor_body").performKeyInput {
                pressKey(Key.Escape)
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.poppedCount.get() == 1 }
            assertEquals("escaped Gamma", harness.noteFile.readText())
            assertEquals(0, harness.quitCount.get())
        }
    }

    @Test
    fun menuGoBackRoutesThroughLeaveGuardAndBlocksOnConflict() {
        withNoteHarness("Back Conflict Note", "Beta") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection(" conflicting")
            }
            composeRule.waitForIdle()

            harness.noteFile.writeText("Concurrent external edit")
            harness.noteFile.setLastModified(System.currentTimeMillis() + 5_000L)

            composeRule.runOnUiThread {
                harness.navigateBack()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(0, harness.poppedCount.get())
            assertEquals(0, harness.quitCount.get())

            composeRule.onNodeWithText("Discard and go back").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { harness.poppedCount.get() == 1 }
            assertEquals(0, harness.quitCount.get())
            assertEquals("Concurrent external edit", harness.noteFile.readText())
        }
    }

    @Test
    fun focusLossAndTrayHideFlushDirtyNoteViaOnBackground() {
        withNoteHarness("Background Flush Note", "Start") { harness ->
            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("focus ")
            }
            composeRule.waitForIdle()
            assertEquals("Start", harness.noteFile.readText())

            composeRule.runOnUiThread {
                harness.flushBackground()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                harness.noteFile.readText() == "focus Start"
            }

            composeRule.runOnUiThread {
                harness.viewModel.buffer.insertAtSelection("tray ")
            }
            composeRule.waitForIdle()

            composeRule.runOnUiThread {
                harness.flushBackground()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                harness.noteFile.readText() == "focus tray Start"
            }
            assertEquals(0, harness.quitCount.get())
        }
    }

    private class NoteHarness(
        val noteFile: File,
        val viewModel: NoteViewModel,
        val quitCoordinator: DesktopQuitCoordinator,
        val quitCount: AtomicInteger,
        val restoreCount: AtomicInteger,
        val poppedCount: AtomicInteger,
        val navigateBack: () -> Unit,
        val flushBackground: () -> Unit,
    )

    private fun withNoteHarness(
        title: String,
        content: String,
        block: (NoteHarness) -> Unit,
    ) {
        val tempRoot = Files.createTempDirectory("looma-desktop-note-guard-ui").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val dataDir = File(tempRoot, "data").apply { mkdirs() }
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val appPaths = AppPaths(dataDir)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = appScope,
            appPaths = appPaths,
        )
        val created = runBlocking {
            desktopApp.graph.notes.create(title = title, content = content).also {
                desktopApp.graph.noteIndex.refresh(force = true)
            }
        }
        val noteFile = File(vaultDir, created.id.path.relativePath)
        val viewModel = NoteViewModel(
            notes = desktopApp.graph.notes.asStoragePort(),
            index = desktopApp.graph.noteIndex.asWikiPort(),
            prefs = NoteEditorPreferences(appPaths).prefs,
            images = checkNotNull(desktopApp.graph.imageInserter),
            initialId = created.id,
            isNewNote = false,
        )
        val quitCount = AtomicInteger(0)
        val restoreCount = AtomicInteger(0)
        val poppedCount = AtomicInteger(0)
        var boundGuard: ActiveNoteLifecycleGuard? = null
        val quitCoordinator = DesktopQuitCoordinator(
            activeNoteGuard = { boundGuard },
            restoreWindow = { restoreCount.incrementAndGet() },
            completeShutdown = { quitCount.incrementAndGet() },
        )
        val guardedNavigateBack: () -> Unit = {
            boundGuard?.requestLeave() ?: poppedCount.incrementAndGet()
        }
        val flushBackground: () -> Unit = {
            boundGuard?.onBackground()
        }

        try {
            composeRule.setContent {
                val uiState by viewModel.uiState.collectAsState()
                LaunchedEffect(viewModel) {
                    viewModel.load()
                    viewModel.uiState
                        .map { it.leave }
                        .distinctUntilChanged()
                        .collect { leave ->
                            quitCoordinator.onActiveNoteLeaveStateChanged(leave)
                        }
                }
                ProvideAppLocale(language = AppLanguage.English) {
                    LoomaTheme {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("desktop_shortcut_root")
                                .focusable()
                                .desktopShortcuts { shortcut ->
                                    when (shortcut) {
                                        DesktopShortcut.Quit -> {
                                            quitCoordinator.requestQuit()
                                            true
                                        }
                                        DesktopShortcut.NavigateBack -> {
                                            guardedNavigateBack()
                                            true
                                        }
                                        else -> false
                                    }
                                },
                        ) {
                            if (uiState.load == NoteLoad.Ready) {
                                AnimatedContent(targetState = Unit) {
                                    CompositionLocalProvider(LocalNavAnimatedContentScope provides this) {
                                        NoteRoute(
                                            viewModel = viewModel,
                                            onNavigateUp = {
                                                if (!quitCoordinator.onActiveNoteLeft()) {
                                                    poppedCount.incrementAndGet()
                                                }
                                            },
                                            onOpenNote = {},
                                            onBindLifecycleGuard = { guard ->
                                                boundGuard = guard
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                viewModel.uiState.value.load == NoteLoad.Ready && boundGuard != null
            }
            composeRule.waitForIdle()
            block(
                NoteHarness(
                    noteFile = noteFile,
                    viewModel = viewModel,
                    quitCoordinator = quitCoordinator,
                    quitCount = quitCount,
                    restoreCount = restoreCount,
                    poppedCount = poppedCount,
                    navigateBack = guardedNavigateBack,
                    flushBackground = flushBackground,
                ),
            )
        } finally {
            appScope.cancel()
            desktopApp.close()
            tempRoot.deleteRecursively()
        }
    }
}
