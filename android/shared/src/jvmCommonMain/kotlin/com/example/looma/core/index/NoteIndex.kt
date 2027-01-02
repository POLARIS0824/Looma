package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultProvider
import java.time.Instant
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// core/index 的对外门面

data class NoteEntry(
    val id: NoteId,
    val title: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val coverPath: String?,
    val markdownSnippet: String,
)

data class NoteListing(
    val vault: Vault,
    val items: List<NoteEntry>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val complete: Boolean,
    val version: Long?,
)

sealed interface IndexChange {
    data class Updated(
        val vault: Vault,
        val upserts: List<NoteEntry>,
        val removed: List<NotePath>,
        val version: Long,
    ) : IndexChange
}

class NoteIndex(
    private val store: IndexStorePort,
    files: NoteFiles,
    private val vaults: VaultProvider,
    private val notes: NoteStore,
    scope: CoroutineScope,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val scanner = VaultScanner(store, files)
    private val refreshLock = Any()
    private val _listing = MutableStateFlow<NoteListing?>(null)
    private var freshness: ScanFreshness? = null
    private var inFlight: InFlightRefresh? = null
    private var vaultGeneration: Long = 0L
    val listing: StateFlow<NoteListing?> = _listing.asStateFlow()
    val changes: SharedFlow<IndexChange> = store.changes

    init {
        scope.launch {
            store.changes.collect { change ->
                if (change is IndexChange.Updated) applyUpdate(change)
            }
        }
        scope.launch {
            var observedVault: Vault? = null
            var hasObserved = false
            vaults.currentVault.collect { current ->
                if (hasObserved && current != observedVault) {
                    synchronized(refreshLock) {
                        vaultGeneration++
                        freshness = null
                    }
                }
                observedVault = current
                hasObserved = true
            }
        }
    }

    suspend fun loadCached(): NoteListing? = withContext(Dispatchers.IO) {
        val vault = vaults.requireCurrentVault()
        val current = _listing.value
        if (current != null && current.vault == vault) return@withContext current

        val cached = store.loadListing(vault.id)
        if (cached.isEmpty()) return@withContext null

        NoteListing(
            vault = vault,
            items = cached.map { it.entry }.sortedByDescending { it.modifiedAt },
            folders = emptyList(),
            unreadableCount = 0,
            complete = false,
            version = store.version(vault.id),
        ).also { _listing.value = it }
    }

    suspend fun refresh(force: Boolean = false): NoteListing {
        val vault = vaults.requireCurrentVault()
        val startGeneration = synchronized(refreshLock) { vaultGeneration }
        return performRefresh(vault = vault, force = force, startGeneration = startGeneration)
    }

    suspend fun refreshIfStale(maxAgeMillis: Long = DEFAULT_FRESHNESS_COOLDOWN_MILLIS): NoteListing {
        while (true) {
            coroutineContext.ensureActive()
            val vault = vaults.requireCurrentVault()
            var joinDeferred: CompletableDeferred<NoteListing>? = null
            var ownRefresh: InFlightRefresh? = null
            var startGeneration = 0L

            val freshListing = synchronized(refreshLock) {
                val currentListing = _listing.value
                val currentFreshness = freshness
                if (
                    currentListing != null &&
                    currentListing.vault == vault &&
                    currentFreshness != null &&
                    currentFreshness.vault == vault
                ) {
                    val elapsed = clockMillis() - currentFreshness.completedAtMillis
                    if (elapsed in 0 until maxAgeMillis) {
                        return@synchronized currentListing
                    }
                }
                if (currentFreshness != null && currentFreshness.vault != vault) {
                    freshness = null
                }
                val existing = inFlight
                if (existing != null && existing.vault == vault) {
                    joinDeferred = existing.deferred
                } else {
                    val created = InFlightRefresh(vault, CompletableDeferred())
                    inFlight = created
                    ownRefresh = created
                    startGeneration = vaultGeneration
                }
                null
            }
            if (freshListing != null) return freshListing

            val toJoin = joinDeferred
            if (toJoin != null) {
                try {
                    return toJoin.await()
                } catch (cancel: CancellationException) {
                    coroutineContext.ensureActive()
                    continue
                }
            }

            val owned = ownRefresh!!
            return try {
                val listing = performRefresh(vault = vault, force = false, startGeneration = startGeneration)
                owned.deferred.complete(listing)
                listing
            } catch (cancel: CancellationException) {
                owned.deferred.cancel(cancel)
                throw cancel
            } catch (error: Throwable) {
                owned.deferred.completeExceptionally(error)
                throw error
            } finally {
                synchronized(refreshLock) {
                    if (inFlight === owned) {
                        inFlight = null
                    }
                }
            }
        }
    }

    suspend fun wikiContext(id: NoteId): WikiContext = store.wikiContext(id)

    private suspend fun performRefresh(
        vault: Vault,
        force: Boolean,
        startGeneration: Long,
    ): NoteListing {
        notes.recoverPending(vault, retryStalled = true)
        val scan = scanner.scan(vault, force = force)
        val listing = NoteListing(
            vault = vault,
            items = scan.notes.sortedByDescending { it.modifiedAt },
            folders = scan.folders,
            unreadableCount = scan.unreadableCount,
            complete = scan.complete,
            version = scan.version,
        )
        val completedAt = clockMillis()
        synchronized(refreshLock) {
            if (vaultGeneration == startGeneration) {
                _listing.value = listing
                freshness = ScanFreshness(vault = vault, completedAtMillis = completedAt)
            }
        }
        return listing
    }

    private fun applyUpdate(change: IndexChange.Updated) {
        _listing.update { current ->
            if (current == null || current.vault.id != change.vault.id) return@update current
            val currentVersion = current.version
            if (currentVersion != null && change.version <= currentVersion) return@update current
            val byPath = current.items.associateByTo(LinkedHashMap()) { it.id.path }
            for (path in change.removed) byPath.remove(path)
            for (entry in change.upserts) byPath[entry.id.path] = entry
            current.copy(
                items = byPath.values.sortedByDescending { it.modifiedAt },
                version = change.version,
            )
        }
    }

    private data class ScanFreshness(
        val vault: Vault,
        val completedAtMillis: Long,
    )

    private class InFlightRefresh(
        val vault: Vault,
        val deferred: CompletableDeferred<NoteListing>,
    )

    companion object {
        const val DEFAULT_FRESHNESS_COOLDOWN_MILLIS: Long = 30_000L
    }
}
