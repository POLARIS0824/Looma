package com.example.looma.desktop

import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.DesktopVaultWatcher
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.note.asStoragePort
import com.example.looma.feature.note.asWikiPort
import com.example.looma.feature.note.data.NoteEditorPreferences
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
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopVaultSyncTest {

    @Test
    fun startupScanLoadsCachedAndRefreshesNotesOnReady() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-startup-scan").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appDataDir = File(tempRoot, "appdata").apply { mkdirs() }
        File(vaultDir, "first.md").writeText("# First\n\nBody one")
        File(vaultDir, "second.md").writeText("# Second\n\nBody two")

        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = appScope,
            appPaths = AppPaths(appDataDir),
        )
        try {
            val graph = desktopApp.graph
            assertNull(graph.noteIndex.listing.value)

            val ready = withTimeout(5_000L) {
                desktopApp.vaultProvider.status.first { it is VaultStatus.Ready }
            }
            val controller = DesktopVaultSyncController(
                graph = graph,
                vaultWatcher = desktopApp.bindings.vaultWatcher,
                onNotifyActiveNote = {},
            )
            controller.onVaultStatusChanged(ready)

            val listing = graph.noteIndex.listing.value
            assertEquals(setOf("first.md", "second.md"), listing?.items?.map { it.id.path.relativePath }?.toSet())
            withTimeout(5_000L) {
                desktopApp.bindings.vaultWatcher.watching.first { it == (ready as VaultStatus.Ready).vault }
            }
        } finally {
            desktopApp.close()
            appScope.cancel()
        }

        File(vaultDir, "third.md").writeText("# Third\n\nAdded offline")
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val secondApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = secondScope,
            appPaths = AppPaths(appDataDir),
        )
        try {
            val ready = withTimeout(5_000L) {
                secondApp.vaultProvider.status.first { it is VaultStatus.Ready }
            }
            val controller = DesktopVaultSyncController(
                graph = secondApp.graph,
                vaultWatcher = secondApp.bindings.vaultWatcher,
                onNotifyActiveNote = {},
            )
            controller.onVaultStatusChanged(ready)

            val paths = secondApp.graph.noteIndex.listing.value?.items?.map { it.id.path.relativePath }?.toSet()
            assertEquals(setOf("first.md", "second.md", "third.md"), paths)
        } finally {
            secondApp.close()
            secondScope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun vaultSwitchWatcherEventsFocusGainAndManualRefreshStayInSync() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-sync-flow").toFile()
        val vaultDirA = File(tempRoot, "vaultA").apply { mkdirs() }
        val vaultDirB = File(tempRoot, "vaultB").apply { mkdirs() }
        val appDataDir = File(tempRoot, "appdata").apply { mkdirs() }
        File(vaultDirA, "a.md").writeText("# Note A")
        File(vaultDirB, "b.md").writeText("# Note B")

        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = appScope, debounceMillis = 150L)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDirA,
            appScope = appScope,
            appPaths = AppPaths(appDataDir),
        )
        var notifyCount = 0
        val controller = DesktopVaultSyncController(
            graph = desktopApp.graph,
            vaultWatcher = watcher,
            onNotifyActiveNote = { notifyCount++ },
        )
        val eventCollector = appScope.launch {
            watcher.events.collect { event ->
                controller.onWatcherEvent(event, desktopApp.vaultProvider.status.value)
            }
        }
        try {
            val readyA = withTimeout(5_000L) {
                desktopApp.vaultProvider.status.first { it is VaultStatus.Ready }
            } as VaultStatus.Ready
            controller.onVaultStatusChanged(readyA)
            withTimeout(5_000L) { watcher.watching.first { it == readyA.vault } }
            assertEquals(
                setOf("a.md"),
                desktopApp.graph.noteIndex.listing.value?.items?.map { it.id.path.relativePath }?.toSet(),
            )

            File(vaultDirA, "external.md").writeText("# External")
            waitUntil("watcher updates listing for external note") {
                val paths = desktopApp.graph.noteIndex.listing.value?.items?.map { it.id.path.relativePath }?.toSet()
                paths == setOf("a.md", "external.md") && notifyCount >= 1
            }

            desktopApp.vaultProvider.connect(vaultDirB)
            val readyB = withTimeout(5_000L) {
                desktopApp.vaultProvider.status.first {
                    it is VaultStatus.Ready && File(it.vault.rootPath) == vaultDirB.canonicalFile
                }
            } as VaultStatus.Ready
            controller.onVaultStatusChanged(readyB)
            withTimeout(5_000L) { watcher.watching.first { it == readyB.vault } }
            assertEquals(
                setOf("b.md"),
                desktopApp.graph.noteIndex.listing.value?.items?.map { it.id.path.relativePath }?.toSet(),
            )

            val beforeFocus = notifyCount
            File(vaultDirB, "focus.md").writeText("# Focus")
            controller.onWindowFocusGained(readyB)
            assertEquals(beforeFocus + 1, notifyCount)
            assertEquals(
                setOf("b.md", "focus.md"),
                desktopApp.graph.noteIndex.listing.value?.items?.map { it.id.path.relativePath }?.toSet(),
            )

            val beforeManual = notifyCount
            assertTrue(controller.onManualRefresh())
            assertEquals(beforeManual + 1, notifyCount)
        } finally {
            eventCollector.cancel()
            watcher.close()
            desktopApp.close()
            appScope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun cleanNoteReloadsAutomaticallyAndDirtyNotePreservesEditsWithConflictRecovery() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-note-reload").toFile()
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
            val created = graph.notes.create(title = "Sync Note", content = "Version 1")
            graph.noteIndex.refresh(force = true)

            val noteFile = File(vaultDir, created.id.path.relativePath)
            val session = NoteSession(
                scope = sessionScope,
                notes = graph.notes.asStoragePort(),
                index = graph.noteIndex.asWikiPort(),
                prefs = NoteEditorPreferences(appPaths).prefs,
                initialId = created.id,
                isNewNote = false,
            )
            val collector = sessionScope.launch { session.uiState.collect {} }
            try {
                waitUntil("initial load ready") { session.uiState.value.load == NoteLoad.Ready }
                assertEquals("Version 1", session.buffer.snapshot())

                noteFile.writeText("Version 2")
                noteFile.setLastModified(System.currentTimeMillis() + 3_000L)
                session.onStart()
                waitUntil("clean note reloaded from disk") {
                    session.buffer.snapshot() == "Version 2" && session.uiState.value.persist == NotePersist.Clean
                }

                session.buffer.insertAtSelection(" + local")
                waitUntil("note became dirty") { session.uiState.value.persist == NotePersist.Dirty }

                noteFile.writeText("Version 3")
                noteFile.setLastModified(System.currentTimeMillis() + 6_000L)
                session.onStart()
                delay(150L)
                assertTrue(session.buffer.snapshot().contains("local"))
                assertEquals(NotePersist.Dirty, session.uiState.value.persist)

                session.retrySave()
                waitUntil("conflict surfaced on save") {
                    session.uiState.value.persist == NotePersist.Conflict &&
                        session.uiState.value.saveProblem is NoteSaveProblem.Conflict
                }

                session.overwrite()
                waitUntil("overwrite resolved conflict") {
                    session.uiState.value.persist == NotePersist.Clean &&
                        session.uiState.value.saveProblem == null
                }
                assertTrue(noteFile.readText().contains("local"))

                session.buffer.insertAtSelection(" + second-local")
                waitUntil("note dirty again") { session.uiState.value.persist == NotePersist.Dirty }
                noteFile.writeText("Version 4")
                noteFile.setLastModified(System.currentTimeMillis() + 9_000L)
                session.retrySave()
                waitUntil("second conflict surfaced") {
                    session.uiState.value.saveProblem is NoteSaveProblem.Conflict
                }

                session.reloadFromDisk()
                waitUntil("reload from disk resolved conflict") {
                    session.buffer.snapshot() == "Version 4" &&
                        session.uiState.value.persist == NotePersist.Clean &&
                        session.uiState.value.saveProblem == null
                }
            } finally {
                collector.cancel()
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
