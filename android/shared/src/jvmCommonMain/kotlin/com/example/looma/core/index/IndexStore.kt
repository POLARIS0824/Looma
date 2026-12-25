package com.example.looma.core.index

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.index.db.IndexedNoteEntity
import com.example.looma.core.index.db.NoteLinkEntity
import com.example.looma.core.index.db.NoteTagEntity
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class IndexStore(
    private val database: IndexDatabase,
    private val files: NoteFiles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val wikiGraphFactory: (List<WikiNote>, Map<NoteId, List<String>>) -> WikiGraph = ::WikiGraph,
    private val wikiSnapshotLoader: (suspend (VaultId) -> WikiSnapshot)? = null,
) : IndexStorePort {
    private data class VersionedWikiSnapshot(
        val vaultId: VaultId,
        val version: Long,
        val snapshot: WikiSnapshot,
    )

    private data class WikiLoadKey(
        val vaultId: VaultId,
        val version: Long,
    )

    private val dao = database.dao()
    private val writeMutex = Mutex()
    private val stateLock = Any()
    private val versions = mutableMapOf<VaultId, Long>()
    private var wikiSnapshot: VersionedWikiSnapshot? = null
    private val inFlightWikiLoads = mutableMapOf<WikiLoadKey, CompletableDeferred<WikiSnapshot>>()
    private val _changes = MutableSharedFlow<IndexChange>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val changes: SharedFlow<IndexChange> = _changes.asSharedFlow()

    override suspend fun apply(change: NoteChange) {
        if (change.changed.isEmpty() && change.removed.isEmpty()) return
        val upserts = mutableListOf<IndexedNote>()
        val removed = change.removed.toMutableList()
        for (item in change.changed) {
            val written = item.written
            if (written != null) {
                upserts += buildIndexedNote(change.vault, item.path, written.text, written.fingerprint)
            } else {
                val file = File(File(change.vault.rootPath).canonicalFile, item.path.relativePath)
                when (val read = files.readStable(change.vault, item.path, file.fingerprint())) {
                    is StableRead.Read -> upserts += buildIndexedNote(
                        change.vault,
                        item.path,
                        read.text,
                        read.fingerprint,
                    )
                    StableRead.Missing -> removed += item.path
                    StableRead.Changed, StableRead.Unreadable -> Unit
                }
            }
        }
        if (upserts.isEmpty() && removed.isEmpty()) return
        val delta = IndexDelta(change.vault.id, upserts = upserts, removed = removed)
        val newVersion = commit(delta, expectedVersion = null) ?: return
        _changes.tryEmit(
            IndexChange.Updated(
                vault = change.vault,
                upserts = upserts.map { it.toEntry() },
                removed = removed,
                version = newVersion,
            ),
        )
    }

    override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> {
        val key = vaultId.value
        return readTransaction {
            val linksByPath = dao.linkTargets(key).groupBy({ it.notePath }, { it.target })
            dao.linkHintNotes(key).associate { note ->
                NotePath(note.path) to LinkHint(
                    fingerprint = FileFingerprint(note.sizeBytes, note.modifiedAt),
                    links = linksByPath[note.path].orEmpty(),
                    hasCover = note.coverPath != null,
                )
            }
        }
    }

    override suspend fun wikiContext(id: NoteId): WikiContext {
        while (true) {
            currentCoroutineContext().ensureActive()
            var capturedVersion = 0L
            var existingLoad: CompletableDeferred<WikiSnapshot>? = null
            var ownedLoad: CompletableDeferred<WikiSnapshot>? = null

            val hit = synchronized(stateLock) {
                capturedVersion = versions[id.vaultId] ?: 0L
                val cached = wikiSnapshot
                if (cached != null && cached.vaultId == id.vaultId && cached.version == capturedVersion) {
                    cached.snapshot
                } else {
                    val key = WikiLoadKey(id.vaultId, capturedVersion)
                    val inFlight = inFlightWikiLoads[key]
                    if (inFlight != null) {
                        existingLoad = inFlight
                    } else {
                        val created = CompletableDeferred<WikiSnapshot>()
                        inFlightWikiLoads[key] = created
                        ownedLoad = created
                    }
                    null
                }
            }
            if (hit != null) {
                return withContext(defaultDispatcher) { hit.context(id) }
            }

            val follower = existingLoad
            if (follower != null) {
                val snapshot = try {
                    follower.await()
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
                return withContext(defaultDispatcher) { snapshot.context(id) }
            }

            val leader = ownedLoad!!
            val key = WikiLoadKey(id.vaultId, capturedVersion)
            try {
                val loaded = withContext(ioDispatcher) {
                    wikiSnapshotLoader?.invoke(id.vaultId) ?: loadWikiSnapshot(id.vaultId)
                }
                val context = withContext(defaultDispatcher) {
                    loaded.context(id)
                }
                synchronized(stateLock) {
                    if (inFlightWikiLoads[key] === leader) {
                        inFlightWikiLoads.remove(key)
                    }
                    if ((versions[id.vaultId] ?: 0L) == capturedVersion) {
                        wikiSnapshot = VersionedWikiSnapshot(id.vaultId, capturedVersion, loaded)
                    }
                }
                leader.complete(loaded)
                return context
            } catch (e: CancellationException) {
                synchronized(stateLock) {
                    if (inFlightWikiLoads[key] === leader) {
                        inFlightWikiLoads.remove(key)
                    }
                }
                leader.cancel(e)
                throw e
            } catch (t: Throwable) {
                synchronized(stateLock) {
                    if (inFlightWikiLoads[key] === leader) {
                        inFlightWikiLoads.remove(key)
                    }
                }
                leader.completeExceptionally(t)
                throw t
            }
        }
    }

    override suspend fun loadListing(vaultId: VaultId): List<IndexedListingNote> {
        val key = vaultId.value
        return readTransaction {
            val tagsByPath = dao.tags(key).groupBy({ it.notePath }, { it.tag })
            dao.notes(key).map { note ->
                IndexedListingNote(
                    entry = NoteEntry(
                        id = NoteId(vaultId, NotePath(note.path)),
                        title = note.title,
                        modifiedAt = Instant.ofEpochMilli(note.modifiedAt),
                        tags = tagsByPath[note.path]?.toSet().orEmpty(),
                        coverPath = note.coverPath,
                        markdownSnippet = note.snippet,
                    ),
                    fingerprint = FileFingerprint(note.sizeBytes, note.modifiedAt),
                )
            }
        }
    }

    suspend fun loadWikiSnapshot(vaultId: VaultId): WikiSnapshot {
        val key = vaultId.value
        val (rawLinks, rawNotes) = readTransaction {
            dao.linkTargets(key) to dao.wikiNotes(key)
        }
        val linksByPath = rawLinks.groupBy({ it.notePath }, { it.target })
        val entries = rawNotes.associate { note ->
            NoteId(vaultId, NotePath(note.path)) to WikiSnapshot.Entry(
                title = note.title,
                targets = linksByPath[note.path].orEmpty(),
            )
        }
        return WikiSnapshot.fromProjection(vaultId, entries, wikiGraphFactory)
    }

    suspend fun load(vaultId: VaultId): List<IndexedNote> {
        val key = vaultId.value
        return readTransaction {
            val tagsByPath = dao.tags(key).groupBy { it.notePath }
            val linksByPath = dao.links(key).groupBy { it.notePath }
            dao.notes(key).map { note ->
                IndexedNote(
                    id = NoteId(vaultId, NotePath(note.path)),
                    title = note.title,
                    snippet = note.snippet,
                    coverPath = note.coverPath,
                    modifiedAt = Instant.ofEpochMilli(note.modifiedAt),
                    fingerprint = FileFingerprint(note.sizeBytes, note.modifiedAt),
                    tags = tagsByPath[note.path].orEmpty().map { it.tag },
                    links = linksByPath[note.path].orEmpty().map { it.target },
                )
            }
        }
    }

    override suspend fun version(vaultId: VaultId): Long =
        writeMutex.withLock { synchronized(stateLock) { versions[vaultId] ?: 0L } }

    override suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean {
        val newVersion = commit(delta, expectedVersion) ?: return false
        if (delta.upserts.isNotEmpty() || delta.removed.isNotEmpty()) {
            _changes.tryEmit(
                IndexChange.Updated(
                    vault = vault,
                    upserts = delta.upserts.map { it.toEntry() },
                    removed = delta.removed,
                    version = newVersion,
                ),
            )
        }
        return true
    }

    private suspend fun commit(delta: IndexDelta, expectedVersion: Long?): Long? =
        writeMutex.withLock {
            val current = synchronized(stateLock) { versions[delta.vaultId] ?: 0L }
            if (expectedVersion != null && current != expectedVersion) return@withLock null
            if (delta.upserts.isNotEmpty() || delta.removed.isNotEmpty()) {
                write(delta)
                val next = current + 1
                synchronized(stateLock) {
                    versions[delta.vaultId] = next
                    val cached = wikiSnapshot
                    if (cached != null && cached.vaultId == delta.vaultId) {
                        wikiSnapshot = if (cached.snapshot.changesWith(delta)) {
                            VersionedWikiSnapshot(delta.vaultId, next, cached.snapshot.apply(delta))
                        } else {
                            cached.copy(version = next)
                        }
                    }
                }
                return@withLock next
            }
            current
        }

    private suspend fun write(delta: IndexDelta) {
        writeTransaction {
            val vaultId = delta.vaultId.value
            val upsertPaths = delta.upserts.map { it.id.path.relativePath }
            if (upsertPaths.isNotEmpty()) {
                upsertPaths.chunked(MAX_SQL_PATHS).forEach {
                    dao.deleteTags(vaultId, it)
                    dao.deleteLinks(vaultId, it)
                }
                dao.upsertNotes(delta.upserts.map { it.toEntity(vaultId) })
                val tags = delta.upserts.flatMap { note ->
                    val path = note.id.path.relativePath
                    note.tags.mapIndexed { index, tag -> NoteTagEntity(vaultId, path, tag, index) }
                }
                if (tags.isNotEmpty()) dao.insertTags(tags)
                val links = delta.upserts.flatMap { note ->
                    val path = note.id.path.relativePath
                    note.links.mapIndexed { index, target -> NoteLinkEntity(vaultId, path, index, target) }
                }
                if (links.isNotEmpty()) dao.insertLinks(links)
            }
            if (delta.removed.isNotEmpty()) {
                delta.removed.map { it.relativePath }.chunked(MAX_SQL_PATHS).forEach { dao.deleteNotes(vaultId, it) }
            }
        }
    }

    private suspend fun <T> readTransaction(block: suspend () -> T): T = try {
        database.useReaderConnection { transactor ->
            transactor.deferredTransaction { block() }
        }
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        throw IllegalStateException("Index database is closed", e)
    }

    private suspend fun <T> writeTransaction(block: suspend () -> T): T = try {
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction { block() }
        }
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        throw IllegalStateException("Index database is closed", e)
    }

    private fun IndexedNote.toEntity(vaultId: String) = IndexedNoteEntity(
        vaultId = vaultId,
        path = id.path.relativePath,
        title = title,
        snippet = snippet,
        coverPath = coverPath,
        modifiedAt = modifiedAt.toEpochMilli(),
        sizeBytes = fingerprint.sizeBytes,
    )

    private companion object {
        const val MAX_SQL_PATHS = 500
    }
}
