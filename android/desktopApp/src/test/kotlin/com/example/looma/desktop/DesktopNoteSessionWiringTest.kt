package com.example.looma.desktop

import com.example.looma.core.model.NoteId
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.note.asStoragePort
import com.example.looma.feature.note.asWikiPort
import com.example.looma.feature.note.data.NoteEditorPreferences
import com.example.looma.feature.note.domain.MarkdownCommand
import com.example.looma.feature.note.ui.NoteLeave
import com.example.looma.feature.note.ui.NoteLoad
import com.example.looma.feature.note.ui.NotePersist
import com.example.looma.feature.note.ui.NoteSaveProblem
import com.example.looma.feature.note.ui.NoteSession
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopNoteSessionWiringTest {

    @Test
    fun desktopGraphNoteSessionSupportsAutosaveRenameConflictAndLeaveGuard() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-note-session-test").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appDataDir = File(tempRoot, "appdata").apply { mkdirs() }
        val appPaths = AppPaths(appDataDir)
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = appScope,
            appPaths = appPaths,
        )
        try {
            val graph = desktopApp.graph
            val noteEditorPreferences = NoteEditorPreferences(appPaths)
            val initialPrefs = noteEditorPreferences.prefs.first()
            assertNotNull(initialPrefs)

            val created = graph.notes.create(
                title = "Session Note",
                content = "Initial body",
            )
            graph.noteIndex.refresh(force = true)

            var movedTo: NoteId? = null
            val session = NoteSession(
                scope = sessionScope,
                notes = graph.notes.asStoragePort(),
                index = graph.noteIndex.asWikiPort(),
                prefs = noteEditorPreferences.prefs,
                initialId = created.id,
                isNewNote = false,
                onMoved = { _, newId -> movedTo = newId },
            )
            val collectorJob = sessionScope.launch { session.uiState.collect {} }
            try {
                session.load()
                waitUntil("load ready") { session.uiState.value.load == NoteLoad.Ready }

                assertEquals("Session Note", session.uiState.value.fileName)
                assertEquals("Initial body", session.buffer.snapshot())

                session.buffer.insertAtSelection(" updated")
                session.buffer.apply(MarkdownCommand.Bold)
                waitUntil("dirty after edit") { session.uiState.value.persist == NotePersist.Dirty }
                session.retrySave()
                waitUntil("clean after save") { session.uiState.value.persist == NotePersist.Clean }

                val savedOnDisk = graph.notes.read(created.id).content
                assertTrue(savedOnDisk.contains("Initial body"))

                session.commitTitle("Renamed Session Note")
                waitUntil("renamed") { movedTo != null && session.uiState.value.fileName == "Renamed Session Note" }
                val renamed = movedTo
                assertNotNull(renamed)

                val renamedFile = File(vaultDir, renamed!!.path.relativePath)
                assertTrue(renamedFile.isFile)
                renamedFile.writeText("External edit from disk")
                renamedFile.setLastModified(System.currentTimeMillis() + 5_000L)

                session.buffer.insertAtSelection(" local conflict")
                waitUntil("dirty before conflict") { session.uiState.value.persist == NotePersist.Dirty }
                session.retrySave()
                waitUntil("conflict detected") { session.uiState.value.saveProblem is NoteSaveProblem.Conflict }

                var leftCalled = false
                session.requestLeave(clearFocus = {}, onLeft = { leftCalled = true })
                waitUntil("leave blocked on conflict") { session.uiState.value.leave == NoteLeave.Blocked }
                assertTrue(!leftCalled)

                session.reloadFromDisk()
                waitUntil("reloaded from disk") {
                    session.buffer.snapshot() == "External edit from disk" &&
                        session.uiState.value.persist == NotePersist.Clean
                }

                session.requestLeave(clearFocus = {}, onLeft = { leftCalled = true })
                waitUntil("leave allowed after reload") { leftCalled }
            } finally {
                collectorJob.cancel()
            }
        } finally {
            sessionScope.cancel()
            desktopApp.close()
            appScope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    private suspend fun waitUntil(label: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
        assertTrue("Condition '$label' was not satisfied within ${timeoutMs}ms", predicate())
    }
}
