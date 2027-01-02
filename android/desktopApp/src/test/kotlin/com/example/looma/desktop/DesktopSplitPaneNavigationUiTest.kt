@file:OptIn(ExperimentalTestApi::class)

package com.example.looma.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.example.looma.LaunchGate
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.model.NoteId
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.navigation.LoomaNavController
import com.example.looma.navigation.LoomaNavGraph
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSplitPaneNavigationUiTest {

    @Test
    fun expandedWindowKeepsRailVisibleWithNotesSelectedAndReplacesNoteSlot() {
        withNavGraphHarness(
            notes = listOf(
                "Alpha Note" to "Alpha body text",
                "Beta Note" to "Beta body text",
                "Gamma Note" to "Gamma body text",
            ),
        ) { harness ->
            runDesktopComposeUiTest(width = 1200, height = 800, testTimeout = 10.seconds) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            LoomaNavGraph(
                                app = harness.container,
                                launchGate = harness.launchGate,
                                navController = harness.navController,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Alpha Note").fetchSemanticsNodes().isNotEmpty()
                }
                onNode(isSelectable() and hasText("Notes")).assertIsDisplayed().assertIsSelected()

                onAllNodesWithText("Alpha Note").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithTag("note_editor_body").fetchSemanticsNodes().isNotEmpty() &&
                        harness.navController.activeNoteGuard != null
                }
                onNode(isSelectable() and hasText("Notes")).assertIsDisplayed().assertIsSelected()
                onNode(isSelectable() and hasText("Settings")).assertIsDisplayed()

                onAllNodesWithText("Beta Note").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Beta body text").fetchSemanticsNodes().size >= 1 &&
                        harness.navController.activeNoteGuard != null
                }
                onNode(isSelectable() and hasText("Notes")).assertIsDisplayed().assertIsSelected()

                runOnUiThread {
                    harness.navController.openNote(harness.noteIds[2])
                }
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Gamma body text").fetchSemanticsNodes().size >= 1 &&
                        harness.navController.activeNoteGuard != null
                }
                onNode(isSelectable() and hasText("Notes")).assertIsDisplayed().assertIsSelected()

                runOnUiThread {
                    harness.navController.navigateUp()
                }
                waitUntil(timeoutMillis = 5_000L) {
                    harness.navController.activeNoteGuard == null
                }
                assertTrue(onAllNodesWithTag("note_editor_body").fetchSemanticsNodes().isEmpty())
                onNode(isSelectable() and hasText("Notes")).assertIsDisplayed().assertIsSelected()
            }
        }
    }

    @Test
    fun compactWindowHidesRailWhenNoteIsOpened() {
        withNavGraphHarness(
            notes = listOf("Compact Note" to "Compact body text"),
        ) { harness ->
            runDesktopComposeUiTest(width = 500, height = 800) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            LoomaNavGraph(
                                app = harness.container,
                                launchGate = harness.launchGate,
                                navController = harness.navController,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Compact Note").fetchSemanticsNodes().isNotEmpty()
                }

                onAllNodesWithText("Compact Note").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithTag("note_editor_body").fetchSemanticsNodes().isNotEmpty() &&
                        harness.navController.activeNoteGuard != null
                }

                assertTrue(onAllNodesWithText("Settings").fetchSemanticsNodes().isEmpty())
                assertTrue(onAllNodesWithText("Trash").fetchSemanticsNodes().isEmpty())
                assertNotNull(harness.navController.activeNoteGuard)
            }
        }
    }

    @Test
    fun switchingNoteAndRailDestinationRunsLeaveGuardAndHandlesConflict() {
        withNavGraphHarness(
            notes = listOf(
                "First Editable" to "First content",
                "Second Target" to "Second content",
            ),
        ) { harness ->
            runDesktopComposeUiTest(width = 1200, height = 800) {
                setContent {
                    ProvideAppLocale(language = AppLanguage.English) {
                        LoomaTheme {
                            LoomaNavGraph(
                                app = harness.container,
                                launchGate = harness.launchGate,
                                navController = harness.navController,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("First Editable").fetchSemanticsNodes().isNotEmpty()
                }

                onAllNodesWithText("First Editable").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithTag("note_editor_body").fetchSemanticsNodes().isNotEmpty() &&
                        harness.navController.activeNoteGuard != null
                }

                onNodeWithTag("note_editor_body").performClick()
                onNodeWithTag("note_editor_body").performKeyInput {
                    pressKey(Key.Enter)
                }
                waitForIdle()

                onAllNodesWithText("Second Target").onFirst().performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    harness.noteFiles[0].readTextOrNull()?.contains("\n") == true &&
                        harness.navController.activeNoteGuard != null
                }

                onNodeWithTag("note_editor_body").performClick()
                onNodeWithTag("note_editor_body").performKeyInput {
                    pressKey(Key.Enter)
                }
                waitForIdle()

                harness.noteFiles[1].writeText("External disk version")
                harness.noteFiles[1].setLastModified(System.currentTimeMillis() + 5_000L)

                onNode(isSelectable() and hasText("Settings")).performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    onAllNodesWithText("Changes are not saved").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithText("Changes are not saved").assertIsDisplayed()

                onNode(hasAnyAncestor(isDialog()) and hasText("Overwrite")).performClick()
                var secondNoteContent: String? = null
                waitUntil(timeoutMillis = 5_000L) {
                    val content = harness.noteFiles[1].readTextOrNull()
                    if (harness.navController.activeNoteGuard == null && content != null) {
                        secondNoteContent = content
                        content.contains("Second content") && content.contains("\n")
                    } else {
                        false
                    }
                }
                assertNull(harness.navController.activeNoteGuard)
                assertTrue(secondNoteContent.orEmpty().contains("Second content"))
                assertTrue(secondNoteContent.orEmpty().contains("\n"))
                onNode(isSelectable() and hasText("Settings")).assertIsDisplayed().assertIsSelected()
            }
        }
    }

    private fun File.readTextOrNull(): String? =
        try {
            readText()
        } catch (_: IOException) {
            null
        }

    private class NavGraphHarness(
        val container: DesktopAppContainer,
        val launchGate: LaunchGate,
        val navController: LoomaNavController,
        val noteIds: List<NoteId>,
        val noteFiles: List<File>,
    )

    private fun withNavGraphHarness(
        notes: List<Pair<String, String>>,
        block: (NavGraphHarness) -> Unit,
    ) {
        val tempRoot = Files.createTempDirectory("looma-split-pane-nav-ui").toFile()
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
            notes.map { (title, content) ->
                desktopApp.graph.notes.create(title = title, content = content)
            }.also {
                desktopApp.graph.noteIndex.refresh(force = true)
            }
        }
        val container = DesktopAppContainer(desktopApp)
        val launchGate = LaunchGate()
        val navController = LoomaNavController()
        try {
            block(
                NavGraphHarness(
                    container = container,
                    launchGate = launchGate,
                    navController = navController,
                    noteIds = created.map { it.id },
                    noteFiles = created.map { File(vaultDir, it.id.path.relativePath) },
                ),
            )
        } finally {
            appScope.cancel()
            desktopApp.close()
            tempRoot.deleteRecursively()
        }
    }
}
