package com.example.looma.core.index

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.VaultTree
import com.example.looma.core.vault.VaultProvider
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class NoteIndexFreshnessTest {
    private lateinit var rootA: File
    private lateinit var rootB: File
    private lateinit var vaultA: Vault
    private lateinit var vaultB: Vault
    private lateinit var scope: CoroutineScope
    private lateinit var clock: AtomicLong
    private lateinit var vaultState: MutableStateFlow<Vault?>
    private lateinit var vaults: VaultProvider
    private lateinit var files: ControlledNoteFiles
    private lateinit var store: InMemoryIndexStore
    private lateinit var notes: NoteStore
    private lateinit var index: NoteIndex

    @Before
    fun setUp() {
        rootA = Files.createTempDirectory("looma-index-fresh-a").toFile()
        rootB = Files.createTempDirectory("looma-index-fresh-b").toFile()
        vaultA = Vault(VaultId("vault-a"), rootA.canonicalPath)
        vaultB = Vault(VaultId("vault-b"), rootB.canonicalPath)
        File(rootA, "a.md").writeText("# Note A\nBody A")
        File(rootB, "b.md").writeText("# Note B\nBody B")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        clock = AtomicLong(1_000L)
        vaultState = MutableStateFlow(vaultA)
        vaults = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultState
            override suspend fun requireCurrentVault(): Vault = requireNotNull(vaultState.value)
        }
        files = ControlledNoteFiles()
        store = InMemoryIndexStore(files)
        notes = NoteStore(vaults, store)
        index = NoteIndex(store, files, vaults, notes, scope, clockMillis = { clock.get() })
    }

    @After
    fun tearDown() {
        scope.cancel()
        rootA.deleteRecursively()
        rootB.deleteRecursively()
    }

    @Test
    fun refreshIfStaleReturnsInMemoryListingWithinCooldownAndRescansAfterExpiry() = runBlocking {
        val first = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(1, first.items.size)
        assertEquals(1, files.scanCalls.get())

        clock.addAndGet(15_000L)
        val cached = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(first, cached)
        assertEquals(1, files.scanCalls.get())

        File(rootA, "a2.md").writeText("# Note A2\nExternal edit")
        clock.addAndGet(15_000L)
        val refreshed = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(2, refreshed.items.size)
        assertEquals(2, files.scanCalls.get())
    }

    @Test
    fun refreshIfStaleCoalescesConcurrentCallersForSameVault() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        files.onScan = {
            entered.complete(Unit)
            release.await()
        }

        val first = async(Dispatchers.Default) { index.refreshIfStale(maxAgeMillis = 30_000L) }
        entered.await()
        val second = async(Dispatchers.Default) { index.refreshIfStale(maxAgeMillis = 30_000L) }
        val third = async(Dispatchers.Default) { index.refreshIfStale(maxAgeMillis = 30_000L) }

        release.complete(Unit)
        val results = awaitAll(first, second, third)
        assertEquals(1, files.scanCalls.get())
        assertTrue(results.all { it.items.size == 1 && it.vault == vaultA })
    }

    @Test
    fun explicitForceRefreshAlwaysScansEvenWithinCooldown() = runBlocking {
        index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(1, files.scanCalls.get())

        File(rootA, "manual.md").writeText("# Manual\nBody")
        clock.addAndGet(1_000L)
        val forced = index.refresh(force = true)
        assertEquals(2, forced.items.size)
        assertEquals(2, files.scanCalls.get())
    }

    @Test
    fun switchingVaultsInvalidatesFreshness() = runBlocking {
        val listingA = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(vaultA, listingA.vault)
        assertEquals(1, files.scanCalls.get())

        vaultState.value = vaultB
        clock.addAndGet(1_000L)
        val listingB = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(vaultB, listingB.vault)
        assertEquals(2, files.scanCalls.get())

        vaultState.value = vaultA
        clock.addAndGet(1_000L)
        val listingAAgain = index.refreshIfStale(maxAgeMillis = 30_000L)
        assertEquals(vaultA, listingAAgain.vault)
        assertEquals(3, files.scanCalls.get())
    }

    @Test
    fun refreshIfStalePropagatesCancellationException() = runBlocking {
        files.onScan = { throw CancellationException("cancelled scan") }
        try {
            index.refreshIfStale(maxAgeMillis = 30_000L)
            fail("Expected CancellationException")
        } catch (cancel: CancellationException) {
            assertEquals("cancelled scan", cancel.message)
        }
        assertEquals(1, files.scanCalls.get())
    }

    private class ControlledNoteFiles : NoteFiles() {
        val scanCalls = AtomicInteger(0)
        @Volatile var onScan: (suspend () -> Unit)? = null

        override suspend fun scan(vault: Vault): VaultTree {
            scanCalls.incrementAndGet()
            onScan?.invoke()
            return super.scan(vault)
        }
    }
}
