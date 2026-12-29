package com.example.looma.core.vault

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.nio.file.Watchable
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopVaultWatcherTest {

    @Test
    fun detectsCreateModifyDeleteAndDebouncesBurst() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-burst").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = scope, debounceMillis = 300L)
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v1"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            val noteFile = File(tempRoot, "alpha.md")
            noteFile.writeText("# Alpha v1")
            delay(25L)
            noteFile.writeText("# Alpha v2")
            delay(25L)
            noteFile.writeText("# Alpha v3")

            waitUntil("debounced create/modify event") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "alpha.md" in it.relativePaths }
                }
            }
            delay(200L)
            val afterBurstCount = synchronized(received) { received.size }
            assertEquals(1, afterBurstCount)

            synchronized(received) { received.clear() }
            assertTrue(noteFile.delete())

            waitUntil("delete event") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "alpha.md" in it.relativePaths }
                }
            }
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun ignoresHiddenDirectoriesIncludingGitAndLooma() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-hidden").toFile()
        val gitDir = File(tempRoot, ".git").apply { mkdirs() }
        val loomaDir = File(tempRoot, ".looma").apply { mkdirs() }
        val hiddenDir = File(tempRoot, ".hidden").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = scope, debounceMillis = 150L)
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-hidden"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            File(gitDir, "HEAD").writeText("ref: refs/heads/kmp")
            File(loomaDir, "cache.json").writeText("{}")
            File(hiddenDir, "ignored.md").writeText("# Ignored")
            File(tempRoot, ".new-hidden").apply { mkdirs() }.let { dir ->
                File(dir, "secret.md").writeText("# Secret")
            }

            delay(450L)
            synchronized(received) {
                assertTrue("Expected no events for hidden dirs, got: $received", received.isEmpty())
            }

            File(tempRoot, "visible.md").writeText("# Visible")
            waitUntil("visible note event") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "visible.md" in it.relativePaths }
                }
            }
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun dynamicallyRegistersNewlyCreatedSubdirectoriesAndCancelsOnDelete() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-subdir").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = scope, debounceMillis = 150L)
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-sub"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            val nestedDir = File(tempRoot, "folder/sub")
            assertTrue(nestedDir.mkdirs())

            waitUntil("subdirectory creation observed") {
                synchronized(received) { received.isNotEmpty() }
            }
            delay(100L)
            synchronized(received) { received.clear() }

            val nestedNote = File(nestedDir, "nested.md")
            nestedNote.writeText("# Nested Note")

            waitUntil("nested note create event") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "folder/sub/nested.md" in it.relativePaths }
                }
            }

            synchronized(received) { received.clear() }
            assertTrue(nestedNote.delete())
            assertTrue(nestedDir.delete())

            waitUntil("nested delete event") {
                synchronized(received) {
                    received.any {
                        it is VaultWatchEvent.Changed &&
                            ("folder/sub/nested.md" in it.relativePaths || "folder/sub" in it.relativePaths)
                    }
                }
            }
            assertFalse(nestedDir.exists())
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun switchesVaultsCancellingPreviousWatcher() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-switch").toFile()
        val vaultDirA = File(tempRoot, "vaultA").apply { mkdirs() }
        val vaultDirB = File(tempRoot, "vaultB").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = scope, debounceMillis = 150L)
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vaultA = Vault(VaultId("va"), vaultDirA.canonicalPath)
            val vaultB = Vault(VaultId("vb"), vaultDirB.canonicalPath)

            watcher.watch(vaultA)
            withTimeout(5_000L) { watcher.watching.first { it == vaultA } }

            watcher.watch(vaultB)
            withTimeout(5_000L) { watcher.watching.first { it == vaultB } }

            File(vaultDirA, "ignored-after-switch.md").writeText("# Old Vault")
            delay(400L)
            synchronized(received) {
                assertTrue(
                    "Expected no events from previous vault, got: $received",
                    received.none { event ->
                        when (event) {
                            is VaultWatchEvent.Changed -> event.vault.id == vaultA.id
                            is VaultWatchEvent.Overflow -> event.vault.id == vaultA.id
                        }
                    },
                )
            }

            File(vaultDirB, "active.md").writeText("# New Vault")
            waitUntil("new vault event") {
                synchronized(received) {
                    received.any {
                        it is VaultWatchEvent.Changed &&
                            it.vault.id == vaultB.id &&
                            "active.md" in it.relativePaths
                    }
                }
            }

            watcher.close()
            assertNull(watcher.watching.value)
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun handlesOverflowEventByEmittingOverflow() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-overflow").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fakeService = FakeWatchService()
        val watcher = DesktopVaultWatcher(
            scope = scope,
            debounceMillis = 50L,
            watchServiceFactory = { fakeService },
            registerDirectoryFn = { dir, _ -> fakeService.register(dir) },
        )
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-overflow"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            fakeService.emitOverflow(tempRoot.canonicalFile.toPath())

            waitUntil("overflow event") {
                synchronized(received) {
                    received.any { it == VaultWatchEvent.Overflow(vault) }
                }
            }
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun renamesAndMovesNestedFolderWhileWatcherIsActive() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-relocate").toFile()
        val parentDir = File(tempRoot, "parent")
        val childDir = File(parentDir, "child").apply { mkdirs() }
        val targetDir = File(tempRoot, "target").apply { mkdirs() }
        File(childDir, "initial.md").writeText("# Initial")

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val watcher = DesktopVaultWatcher(scope = scope, debounceMillis = 150L)
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-relocate"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            val renamedDir = File(tempRoot, "renamed")
            Files.move(parentDir.toPath(), renamedDir.toPath())
            assertFalse(parentDir.exists())
            assertTrue(File(renamedDir, "child/initial.md").exists())

            waitUntil("rename event observed") {
                synchronized(received) { received.isNotEmpty() }
            }
            delay(150L)
            synchronized(received) { received.clear() }

            File(renamedDir, "child/after-rename.md").writeText("# After Rename")
            waitUntil("nested note after rename") {
                synchronized(received) {
                    received.any {
                        it is VaultWatchEvent.Changed && "renamed/child/after-rename.md" in it.relativePaths
                    }
                }
            }

            synchronized(received) { received.clear() }
            val movedDir = File(targetDir, "moved")
            Files.move(renamedDir.toPath(), movedDir.toPath())
            assertFalse(renamedDir.exists())
            assertTrue(File(movedDir, "child/after-rename.md").exists())

            waitUntil("move event observed") {
                synchronized(received) { received.isNotEmpty() }
            }
            delay(150L)
            synchronized(received) { received.clear() }

            File(movedDir, "child/after-move.md").writeText("# After Move")
            waitUntil("nested note after move") {
                synchronized(received) {
                    received.any {
                        it is VaultWatchEvent.Changed && "target/moved/child/after-move.md" in it.relativePaths
                    }
                }
            }
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun fileTreeModeRegistersOnlyRootSkipsSubtreeMaintenanceAndFiltersHiddenPaths() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-filetree").toFile()
        val canonicalRoot = tempRoot.canonicalFile.toPath()
        File(tempRoot, "folder/sub").mkdirs()
        File(tempRoot, ".hidden/secret").mkdirs()
        val newDir = File(tempRoot, "created/nested").apply { mkdirs() }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fakeService = FakeWatchService()
        val fileTreeRegistrations = mutableListOf<Path>()
        val directoryRegistrations = mutableListOf<Path>()
        val watcher = DesktopVaultWatcher(
            scope = scope,
            debounceMillis = 50L,
            watchServiceFactory = { fakeService },
            registerDirectoryFn = { dir, _ ->
                synchronized(directoryRegistrations) { directoryRegistrations.add(dir) }
                fakeService.register(dir)
            },
            registerFileTreeFn = { dir, _ ->
                synchronized(fileTreeRegistrations) { fileTreeRegistrations.add(dir) }
                fakeService.register(dir)
            },
        )
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-filetree"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            assertEquals(listOf(canonicalRoot), synchronized(fileTreeRegistrations) { fileTreeRegistrations.toList() })
            assertTrue(synchronized(directoryRegistrations) { directoryRegistrations.isEmpty() })

            fakeService.emitPathEvent(
                canonicalRoot,
                StandardWatchEventKinds.ENTRY_CREATE,
                Path.of(".git", "HEAD"),
            )
            fakeService.emitPathEvent(
                canonicalRoot,
                StandardWatchEventKinds.ENTRY_MODIFY,
                Path.of("folder", ".hidden", "secret.md"),
            )
            delay(150L)
            synchronized(received) {
                assertTrue("Expected hidden nested events to be filtered, got: $received", received.isEmpty())
            }

            fakeService.emitPathEvent(
                canonicalRoot,
                StandardWatchEventKinds.ENTRY_CREATE,
                canonicalRoot.relativize(newDir.canonicalFile.toPath()),
            )
            waitUntil("created nested dir event in file tree mode") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "created/nested" in it.relativePaths }
                }
            }
            assertTrue(synchronized(directoryRegistrations) { directoryRegistrations.isEmpty() })

            synchronized(received) { received.clear() }
            fakeService.emitPathEvent(
                canonicalRoot,
                StandardWatchEventKinds.ENTRY_DELETE,
                Path.of("folder", "sub"),
            )
            waitUntil("deleted nested dir event in file tree mode") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "folder/sub" in it.relativePaths }
                }
            }
            assertTrue(fakeService.isRegisteredAndValid(canonicalRoot))

            synchronized(received) { received.clear() }
            fakeService.emitOverflow(canonicalRoot)
            waitUntil("overflow event in file tree mode") {
                synchronized(received) {
                    received.any { it == VaultWatchEvent.Overflow(vault) }
                }
            }
            assertTrue(synchronized(directoryRegistrations) { directoryRegistrations.isEmpty() })
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun fallsBackToPerDirectoryRegistrationWhenFileTreeIsUnsupported() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-watcher-fallback").toFile()
        val canonicalRoot = tempRoot.canonicalFile.toPath()
        val folder = File(tempRoot, "folder").apply { mkdirs() }.canonicalFile.toPath()
        val sub = File(tempRoot, "folder/sub").apply { mkdirs() }.canonicalFile.toPath()
        File(tempRoot, ".hidden").mkdirs()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fakeService = FakeWatchService()
        var fileTreeAttempts = 0
        val directoryRegistrations = mutableListOf<Path>()
        val watcher = DesktopVaultWatcher(
            scope = scope,
            debounceMillis = 50L,
            watchServiceFactory = { fakeService },
            registerDirectoryFn = { dir, _ ->
                synchronized(directoryRegistrations) { directoryRegistrations.add(dir) }
                fakeService.register(dir)
            },
            registerFileTreeFn = { _, _ ->
                fileTreeAttempts += 1
                throw UnsupportedOperationException("FILE_TREE unsupported")
            },
        )
        val received = mutableListOf<VaultWatchEvent>()
        val collector = scope.launch {
            watcher.events.collect { event ->
                synchronized(received) { received += event }
            }
        }
        try {
            val vault = Vault(VaultId("v-fallback"), tempRoot.canonicalPath)
            watcher.watch(vault)
            withTimeout(5_000L) { watcher.watching.first { it == vault } }

            assertEquals(1, fileTreeAttempts)
            assertEquals(
                setOf(canonicalRoot, folder, sub),
                synchronized(directoryRegistrations) { directoryRegistrations.toSet() },
            )

            fakeService.emitPathEvent(
                sub,
                StandardWatchEventKinds.ENTRY_MODIFY,
                Path.of("note.md"),
            )
            waitUntil("fallback nested note modify event") {
                synchronized(received) {
                    received.any { it is VaultWatchEvent.Changed && "folder/sub/note.md" in it.relativePaths }
                }
            }
        } finally {
            collector.cancel()
            watcher.close()
            scope.cancel()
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

    private object OverflowWatchEvent : WatchEvent<Any> {
        override fun kind(): WatchEvent.Kind<Any> = StandardWatchEventKinds.OVERFLOW
        override fun count(): Int = 1
        override fun context(): Any = Unit
    }

    private class PathWatchEvent(
        private val eventKind: WatchEvent.Kind<Path>,
        private val pathContext: Path,
    ) : WatchEvent<Path> {
        override fun kind(): WatchEvent.Kind<Path> = eventKind
        override fun count(): Int = 1
        override fun context(): Path = pathContext
    }

    private class FakeWatchKey(
        private val watchablePath: Path,
    ) : WatchKey {
        private var valid = true
        private val pending = mutableListOf<WatchEvent<*>>()

        fun addEvent(event: WatchEvent<*>) {
            synchronized(pending) {
                pending += event
            }
        }

        override fun isValid(): Boolean = valid

        override fun pollEvents(): MutableList<WatchEvent<*>> = synchronized(pending) {
            val copy = pending.toMutableList()
            pending.clear()
            copy
        }

        override fun reset(): Boolean = valid

        override fun cancel() {
            valid = false
        }

        override fun watchable(): Watchable = watchablePath
    }

    private class FakeWatchService : WatchService {
        private val queue = LinkedBlockingQueue<WatchKey>()
        private val keysByPath = LinkedHashMap<Path, FakeWatchKey>()
        @Volatile
        private var closed = false

        fun register(path: Path): WatchKey = synchronized(keysByPath) {
            keysByPath.getOrPut(path) { FakeWatchKey(path) }
        }

        fun isRegisteredAndValid(path: Path): Boolean = synchronized(keysByPath) {
            keysByPath[path]?.isValid == true
        }

        fun emitOverflow(path: Path) {
            val key = synchronized(keysByPath) { keysByPath[path] }
            assertTrue("Expected registered key for $path", key != null)
            key!!.addEvent(OverflowWatchEvent)
            queue.put(key)
        }

        fun emitPathEvent(path: Path, kind: WatchEvent.Kind<Path>, relativeContext: Path) {
            val key = synchronized(keysByPath) { keysByPath[path] }
            assertTrue("Expected registered key for $path", key != null)
            key!!.addEvent(PathWatchEvent(kind, relativeContext))
            queue.put(key)
        }

        override fun close() {
            closed = true
            queue.clear()
            queue.put(FakeWatchKey(Path.of(".")))
        }

        override fun poll(): WatchKey? = queue.poll()

        override fun poll(timeout: Long, unit: TimeUnit): WatchKey? = queue.poll(timeout, unit)

        override fun take(): WatchKey {
            if (closed) throw java.nio.file.ClosedWatchServiceException()
            val key = queue.take()
            if (closed) throw java.nio.file.ClosedWatchServiceException()
            return key
        }
    }
}
