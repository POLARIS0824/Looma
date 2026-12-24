package com.example.looma.core.index

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.WrittenContent
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IndexStoreWikiConcurrencyTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-wiki-conc-${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        vaultDir.deleteRecursively()
    }

    @Test
    fun noteIndexWikiContextOffloadsRoomToIoAndGraphToDefault() = runBlocking {
        val mainExec = Executors.newSingleThreadExecutor { r -> Thread(r, "test-main") }
        val ioExec = Executors.newSingleThreadExecutor { r -> Thread(r, "test-io") }
        val defaultExec = Executors.newSingleThreadExecutor { r -> Thread(r, "test-default") }
        val mainDispatcher = mainExec.asCoroutineDispatcher()
        val ioDispatcher = ioExec.asCoroutineDispatcher()
        val defaultDispatcher = defaultExec.asCoroutineDispatcher()

        try {
            val storage = VaultStorageAccess(app)
            val vaults = VaultRepository(app, storage, scope)
            assertNull(vaults.connect(vaultDir))
            val vault = vaults.requireCurrentVault()

            val loadThreads = CopyOnWriteArrayList<String>()
            val graphThreads = CopyOnWriteArrayList<String>()
            val files = NoteFiles()
            lateinit var store: IndexStore
            store = IndexStore(
                database = db,
                files = files,
                ioDispatcher = ioDispatcher,
                defaultDispatcher = defaultDispatcher,
                wikiGraphFactory = { notes, links ->
                    graphThreads += Thread.currentThread().name
                    WikiGraph(notes, links)
                },
                wikiSnapshotLoader = { vaultId ->
                    loadThreads += Thread.currentThread().name
                    store.loadWikiSnapshot(vaultId)
                },
            )
            val noteStore = NoteStore(vaults, store)
            val noteIndex = NoteIndex(store, files, vaults, noteStore, scope)

            writeAndSeed(store, vault, "a.md", "# Alpha\n[[b]]")
            writeAndSeed(store, vault, "b.md", "# Beta")

            val idB = NoteId(vault.id, NotePath("b.md"))
            val coldCtx = withContext(mainDispatcher) {
                assertTrue(Thread.currentThread().name.startsWith("test-main"))
                noteIndex.wikiContext(idB)
            }
            assertEquals(listOf("Alpha"), coldCtx.backlinks.map { it.title })
            assertEquals(1, loadThreads.size)
            assertTrue(loadThreads.all { it.startsWith("test-io") })
            assertEquals(1, graphThreads.size)
            assertTrue(graphThreads.all { it.startsWith("test-default") })

            writeAndSeed(store, vault, "a.md", "# Alpha Updated\n[[b]]")
            val patchedCtx = withContext(mainDispatcher) {
                assertTrue(Thread.currentThread().name.startsWith("test-main"))
                noteIndex.wikiContext(idB)
            }
            assertEquals(listOf("Alpha Updated"), patchedCtx.backlinks.map { it.title })
            assertEquals(1, loadThreads.size)
            assertEquals(2, graphThreads.size)
            assertTrue(graphThreads.all { it.startsWith("test-default") })
        } finally {
            mainDispatcher.close()
            ioDispatcher.close()
            defaultDispatcher.close()
            mainExec.shutdownNow()
            ioExec.shutdownNow()
            defaultExec.shutdownNow()
        }
    }

    @Test
    fun commitCompletesWithoutWaitingForSuspendedWikiContextLoad() = runBlocking {
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        val files = NoteFiles()
        val loadStarted = CompletableDeferred<Unit>()
        val allowLoadToFinish = CompletableDeferred<Unit>()

        lateinit var store: IndexStore
        store = IndexStore(
            database = db,
            files = files,
            wikiSnapshotLoader = { vaultId ->
                loadStarted.complete(Unit)
                allowLoadToFinish.await()
                store.loadWikiSnapshot(vaultId)
            },
        )

        writeAndSeed(store, vault, "a.md", "# Alpha\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta")
        val versionBefore = store.version(vault.id)

        val wikiJob = async(Dispatchers.Default) {
            store.wikiContext(NoteId(vault.id, NotePath("b.md")))
        }
        withTimeout(5_000) { loadStarted.await() }

        withTimeout(2_000) {
            writeAndSeed(store, vault, "c.md", "# Gamma")
        }
        assertEquals(versionBefore + 1, store.version(vault.id))

        allowLoadToFinish.complete(Unit)
        withTimeout(5_000) { wikiJob.await() }
        Unit
    }

    @Test
    fun staleWikiContextLoadDoesNotOverwriteNewerVersionSnapshot() = runBlocking {
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        val files = NoteFiles()
        val loadCalls = AtomicInteger(0)
        val versionNLoaded = CompletableDeferred<Unit>()
        val commitDone = CompletableDeferred<Unit>()

        lateinit var store: IndexStore
        store = IndexStore(
            database = db,
            files = files,
            wikiSnapshotLoader = { vaultId ->
                val call = loadCalls.incrementAndGet()
                val snapshot = store.loadWikiSnapshot(vaultId)
                if (call == 1) {
                    versionNLoaded.complete(Unit)
                    commitDone.await()
                }
                snapshot
            },
        )

        writeAndSeed(store, vault, "a.md", "# Alpha V1\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta")
        writeAndSeed(store, vault, "c.md", "# Gamma")

        val idB = NoteId(vault.id, NotePath("b.md"))
        val idC = NoteId(vault.id, NotePath("c.md"))

        val staleLoadJob = async(Dispatchers.Default) {
            store.wikiContext(idB)
        }
        withTimeout(5_000) { versionNLoaded.await() }

        writeAndSeed(store, vault, "a.md", "# Alpha V2\n[[c]]")
        commitDone.complete(Unit)

        val staleResult = withTimeout(5_000) { staleLoadJob.await() }
        assertEquals(listOf("Alpha V1"), staleResult.backlinks.map { it.title })

        val freshB = store.wikiContext(idB)
        val freshC = store.wikiContext(idC)
        assertTrue(freshB.backlinks.isEmpty())
        assertEquals(listOf("Alpha V2"), freshC.backlinks.map { it.title })
        assertEquals(2, loadCalls.get())
    }

    @Test
    fun concurrentColdWikiContextCallsShareSingleRoomLoadAndGraphBuild() = runBlocking {
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        val files = NoteFiles()
        val roomLoads = AtomicInteger(0)
        val graphBuilds = AtomicInteger(0)
        val loadStarted = CompletableDeferred<Unit>()
        val allowLoadToFinish = CompletableDeferred<Unit>()

        lateinit var store: IndexStore
        store = IndexStore(
            database = db,
            files = files,
            wikiGraphFactory = { notes, links ->
                graphBuilds.incrementAndGet()
                WikiGraph(notes, links)
            },
            wikiSnapshotLoader = { vaultId ->
                roomLoads.incrementAndGet()
                loadStarted.complete(Unit)
                allowLoadToFinish.await()
                store.loadWikiSnapshot(vaultId)
            },
        )

        writeAndSeed(store, vault, "a.md", "# Alpha\n[[b]] [[c]]")
        writeAndSeed(store, vault, "b.md", "# Beta\n[[c]]")
        writeAndSeed(store, vault, "c.md", "# Gamma")

        val idA = NoteId(vault.id, NotePath("a.md"))
        val idB = NoteId(vault.id, NotePath("b.md"))
        val idC = NoteId(vault.id, NotePath("c.md"))

        val firstCaller = async(Dispatchers.Default) { store.wikiContext(idB) }
        withTimeout(5_000) { loadStarted.await() }

        val otherCallers = listOf(idA, idB, idC, idB, idC, idA, idC).map { target ->
            async(Dispatchers.Default) { store.wikiContext(target) }
        }
        allowLoadToFinish.complete(Unit)

        val firstResult = withTimeout(5_000) { firstCaller.await() }
        val otherResults = withTimeout(5_000) { otherCallers.awaitAll() }

        assertEquals(1, roomLoads.get())
        assertEquals(1, graphBuilds.get())
        assertEquals(listOf(idA), firstResult.backlinks.map { it.id })
        assertEquals(listOf(idA, idB), otherResults[2].backlinks.map { it.id })
    }

    @Test
    fun cancelledSingleFlightLeaderDoesNotCancelActiveFollower() = runBlocking {
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        val files = NoteFiles()
        val attempt = AtomicInteger(0)
        val firstStarted = CompletableDeferred<Unit>()

        lateinit var store: IndexStore
        store = IndexStore(
            database = db,
            files = files,
            wikiSnapshotLoader = { vaultId ->
                if (attempt.getAndIncrement() == 0) {
                    firstStarted.complete(Unit)
                    awaitCancellation()
                }
                store.loadWikiSnapshot(vaultId)
            },
        )

        writeAndSeed(store, vault, "a.md", "# Alpha\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta")
        val idB = NoteId(vault.id, NotePath("b.md"))

        val leaderJob = launch(Dispatchers.Default) {
            store.wikiContext(idB)
        }
        withTimeout(5_000) { firstStarted.await() }

        val follower = async(Dispatchers.Default) {
            store.wikiContext(idB)
        }
        leaderJob.cancelAndJoin()

        val result = withTimeout(5_000) { follower.await() }
        assertEquals(listOf("Alpha"), result.backlinks.map { it.title })
        assertEquals(2, attempt.get())
    }

    @Test
    fun bodyOnlyEditPreservesCachedWikiSnapshotWithoutReloadOrGraphRebuild() = runBlocking {
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        val files = NoteFiles()
        val roomLoads = AtomicInteger(0)
        val graphBuilds = AtomicInteger(0)

        lateinit var store: IndexStore
        store = IndexStore(
            database = db,
            files = files,
            wikiGraphFactory = { notes, links ->
                graphBuilds.incrementAndGet()
                WikiGraph(notes, links)
            },
            wikiSnapshotLoader = { vaultId ->
                roomLoads.incrementAndGet()
                store.loadWikiSnapshot(vaultId)
            },
        )

        writeAndSeed(store, vault, "a.md", "# Alpha\nBody v1\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta")
        val idB = NoteId(vault.id, NotePath("b.md"))

        val before = store.wikiContext(idB)
        assertEquals(listOf("Alpha"), before.backlinks.map { it.title })
        assertEquals(1, roomLoads.get())
        assertEquals(1, graphBuilds.get())

        writeAndSeed(store, vault, "a.md", "# Alpha\nBody v2 with more prose\n[[b]]")
        val after = store.wikiContext(idB)
        assertEquals(listOf("Alpha"), after.backlinks.map { it.title })
        assertEquals(1, roomLoads.get())
        assertEquals(1, graphBuilds.get())
    }

    private suspend fun writeAndSeed(store: IndexStore, vault: Vault, relativePath: String, text: String) {
        val file = File(vaultDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(text)
        store.apply(
            NoteChange(
                vault = vault,
                changed = listOf(
                    ChangedNote(
                        path = NotePath(relativePath),
                        written = WrittenContent(
                            text = text,
                            fingerprint = FileFingerprint(file.length(), file.lastModified()),
                        ),
                    ),
                ),
            ),
        )
    }
}
