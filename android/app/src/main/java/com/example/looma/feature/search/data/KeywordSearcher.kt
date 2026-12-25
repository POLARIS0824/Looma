package com.example.looma.feature.search.data

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.MAX_MARKDOWN_BYTES
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import com.example.looma.core.note.isInside
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.domain.KeywordHit
import com.example.looma.feature.search.domain.SearchableNote
import com.example.looma.feature.search.domain.searchNote
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeywordSearcher(
    private val vaults: VaultRepository,
    private val files: NoteFiles,
    private val ftsStore: KeywordFtsStore? = null,
) {
    suspend fun search(
        query: String,
        candidates: List<NoteEntry>,
        limit: Int = Int.MAX_VALUE,
    ): List<KeywordHit> {
        val keyword = query.trim()
        if (keyword.isEmpty() || limit <= 0 || candidates.isEmpty()) return emptyList()
        val vault = vaults.requireCurrentVault()
        return searchCandidates(vault, candidates, keyword, limit)
    }

    suspend fun applyIndexChange(change: IndexChange.Updated) {
        val store = ftsStore ?: return
        if (change.upserts.isEmpty() && change.removed.isEmpty()) return
        withContext(Dispatchers.IO) {
            val rootDir = File(change.vault.rootPath).canonicalFile
            val removed = change.removed.toMutableList()
            val upserts = ArrayList<IndexedKeywordDocument>(change.upserts.size)
            for (entry in change.upserts) {
                ensureActive()
                if (entry.id.vaultId != change.vault.id) continue
                val file = File(rootDir, entry.id.path.relativePath)
                if (!file.isInside(rootDir)) continue
                val fp = file.fingerprint()
                val metaHash = KeywordFtsStore.computeMetaHash(entry.title, entry.tags)
                if (fp.modifiedAtMillis == 0L && !file.exists()) {
                    removed += entry.id.path
                    continue
                }
                if (fp.sizeBytes > MAX_MARKDOWN_BYTES) {
                    upserts += IndexedKeywordDocument(
                        path = entry.id.path,
                        fingerprint = fp,
                        metaHash = metaHash,
                        tokens = KeywordFtsStore.buildDocumentTokens(entry.title, entry.tags, ""),
                    )
                    continue
                }
                when (val read = files.readStable(rootDir, entry.id.path, fp)) {
                    is StableRead.Read -> {
                        upserts += IndexedKeywordDocument(
                            path = entry.id.path,
                            fingerprint = read.fingerprint,
                            metaHash = metaHash,
                            tokens = KeywordFtsStore.buildDocumentTokens(
                                entry.title,
                                entry.tags,
                                read.text,
                            ),
                        )
                    }
                    StableRead.Missing -> removed += entry.id.path
                    StableRead.Unreadable -> {
                        upserts += IndexedKeywordDocument(
                            path = entry.id.path,
                            fingerprint = fp,
                            metaHash = metaHash,
                            tokens = KeywordFtsStore.buildDocumentTokens(entry.title, entry.tags, ""),
                        )
                    }
                    StableRead.Changed -> Unit
                }
            }
            store.applyBatch(change.vault.id, upserts, removed)
        }
    }

    private suspend fun searchCandidates(
        vault: Vault,
        candidates: List<NoteEntry>,
        keyword: String,
        limit: Int,
    ): List<KeywordHit> {
        val distinctCandidates = candidates
            .asSequence()
            .filter { it.id.vaultId == vault.id }
            .distinctBy { it.id }
            .toList()
        if (distinctCandidates.isEmpty()) return emptyList()

        val rootDir = withContext(Dispatchers.IO) { File(vault.rootPath).canonicalFile }
        val store = ftsStore
        if (store == null || keyword.length < KeywordFtsStore.MIN_FTS_QUERY_LENGTH) {
            return verifyCandidates(rootDir, distinctCandidates, keyword, limit, emptyMap())
        }

        return searchWithFts(vault, rootDir, store, distinctCandidates, keyword, limit)
    }

    private suspend fun searchWithFts(
        vault: Vault,
        rootDir: File,
        store: KeywordFtsStore,
        distinctCandidates: List<NoteEntry>,
        keyword: String,
        limit: Int,
    ): List<KeywordHit> {
        val indexedMeta = withContext(Dispatchers.IO) { store.indexedMetadata(vault.id) }
        val rootPath = rootDir.toPath()
        val dirtyCandidates: List<DirtyCandidate>
        val missingPaths: List<NotePath>
        val prefetchedMatches: Set<String>?

        if (distinctCandidates.size < PARALLEL_RECONCILE_THRESHOLD) {
            val dirty = ArrayList<DirtyCandidate>()
            val missing = ArrayList<NotePath>()
            withContext(Dispatchers.IO) {
                for (entry in distinctCandidates) {
                    ensureActive()
                    checkCandidateFreshness(rootDir, rootPath, entry, indexedMeta, dirty, missing)
                }
            }
            dirtyCandidates = dirty
            missingPaths = missing
            prefetchedMatches = null
        } else {
            val workerCount = SEARCH_IO_PARALLELISM
            val chunkSize = (distinctCandidates.size + workerCount - 1) / workerCount
            val dirtyBuckets = Array(workerCount) { ArrayList<DirtyCandidate>() }
            val missingBuckets = Array(workerCount) { ArrayList<NotePath>() }
            prefetchedMatches = coroutineScope {
                val ftsDeferred = async(Dispatchers.IO) { store.queryCandidatePaths(vault.id, keyword) }
                for (worker in 0 until workerCount) {
                    val start = worker * chunkSize
                    val end = minOf(start + chunkSize, distinctCandidates.size)
                    if (start >= end) continue
                    launch(Dispatchers.IO) {
                        val localDirty = dirtyBuckets[worker]
                        val localMissing = missingBuckets[worker]
                        for (i in start until end) {
                            ensureActive()
                            checkCandidateFreshness(rootDir, rootPath, distinctCandidates[i], indexedMeta, localDirty, localMissing)
                        }
                    }
                }
                ftsDeferred.await()
            }
            val totalDirty = dirtyBuckets.sumOf { it.size }
            val totalMissing = missingBuckets.sumOf { it.size }
            dirtyCandidates = if (totalDirty == 0) emptyList() else ArrayList<DirtyCandidate>(totalDirty).apply {
                for (bucket in dirtyBuckets) addAll(bucket)
            }
            missingPaths = if (totalMissing == 0) emptyList() else ArrayList<NotePath>(totalMissing).apply {
                for (bucket in missingBuckets) addAll(bucket)
            }
        }

        val dirtyVerified = ConcurrentHashMap<NoteId, VerifiedResult>()
        var indexMutated = false
        if (dirtyCandidates.isNotEmpty() || missingPaths.isNotEmpty()) {
            val upserts = arrayOfNulls<IndexedKeywordDocument>(dirtyCandidates.size)
            val discoveredMissing = ConcurrentHashMap.newKeySet<NotePath>()
            if (dirtyCandidates.isNotEmpty()) {
                val workerCount = minOf(SEARCH_IO_PARALLELISM, dirtyCandidates.size)
                if (workerCount == 1) {
                    withContext(Dispatchers.IO) {
                        indexDirtyCandidate(
                            rootDir = rootDir,
                            dirty = dirtyCandidates[0],
                            keyword = keyword,
                            wasIndexed = indexedMeta.containsKey(dirtyCandidates[0].entry.id.path.relativePath),
                            upserts = upserts,
                            index = 0,
                            dirtyVerified = dirtyVerified,
                            discoveredMissing = discoveredMissing,
                        )
                    }
                } else {
                    val cursor = AtomicInteger()
                    coroutineScope {
                        repeat(workerCount) {
                            launch(Dispatchers.IO) {
                                while (true) {
                                    ensureActive()
                                    val idx = cursor.getAndIncrement()
                                    if (idx >= dirtyCandidates.size) break
                                    val dirty = dirtyCandidates[idx]
                                    indexDirtyCandidate(
                                        rootDir = rootDir,
                                        dirty = dirty,
                                        keyword = keyword,
                                        wasIndexed = indexedMeta.containsKey(dirty.entry.id.path.relativePath),
                                        upserts = upserts,
                                        index = idx,
                                        dirtyVerified = dirtyVerified,
                                        discoveredMissing = discoveredMissing,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val allRemoved = ArrayList<NotePath>(missingPaths.size + discoveredMissing.size)
            allRemoved.addAll(missingPaths)
            allRemoved.addAll(discoveredMissing)
            val allUpserts = upserts.filterNotNull()
            if (allUpserts.isNotEmpty() || allRemoved.isNotEmpty()) {
                indexMutated = true
                withContext(Dispatchers.IO) {
                    store.applyBatch(vault.id, allUpserts, allRemoved)
                }
            }
        }

        val matchedPaths = if (!indexMutated && prefetchedMatches != null) {
            prefetchedMatches
        } else {
            withContext(Dispatchers.IO) { store.queryCandidatePaths(vault.id, keyword) }
        }
        val candidatesToVerify = ArrayList<NoteEntry>(minOf(matchedPaths.size + dirtyVerified.size, distinctCandidates.size))
        for (entry in distinctCandidates) {
            val dirty = dirtyVerified[entry.id]
            if (dirty != null) {
                if (dirty.hit != null) candidatesToVerify += entry
            } else if (entry.id.path.relativePath in matchedPaths) {
                candidatesToVerify += entry
            }
        }
        if (candidatesToVerify.isEmpty()) return emptyList()

        return verifyCandidates(rootDir, candidatesToVerify, keyword, limit, dirtyVerified)
    }

    private fun checkCandidateFreshness(
        rootDir: File,
        rootPath: Path,
        entry: NoteEntry,
        indexedMeta: Map<String, IndexedDocumentMeta>,
        dirtyOut: MutableList<DirtyCandidate>,
        missingOut: MutableList<NotePath>,
    ) {
        val relPath = entry.id.path.relativePath
        val stored = indexedMeta[relPath]
        var sizeBytes: Long
        var modifiedAtMillis: Long
        try {
            val attrs = Files.readAttributes(rootPath.resolve(relPath), BasicFileAttributes::class.java)
            sizeBytes = attrs.size()
            modifiedAtMillis = attrs.lastModifiedTime().toMillis()
        } catch (_: NoSuchFileException) {
            if (stored != null) missingOut += entry.id.path
            return
        } catch (_: IOException) {
            val file = File(rootDir, relPath)
            val fp = file.fingerprint()
            if (fp.modifiedAtMillis == 0L && !file.exists()) {
                if (stored != null) missingOut += entry.id.path
                return
            }
            sizeBytes = fp.sizeBytes
            modifiedAtMillis = fp.modifiedAtMillis
        }
        val metaHash = KeywordFtsStore.computeMetaHash(entry.title, entry.tags)
        if (stored != null &&
            stored.fingerprint.sizeBytes == sizeBytes &&
            stored.fingerprint.modifiedAtMillis == modifiedAtMillis &&
            stored.metaHash == metaHash
        ) {
            return
        }
        dirtyOut += DirtyCandidate(entry, File(rootDir, relPath), FileFingerprint(sizeBytes, modifiedAtMillis), metaHash)
    }

    private suspend fun indexDirtyCandidate(
        rootDir: File,
        dirty: DirtyCandidate,
        keyword: String,
        wasIndexed: Boolean,
        upserts: Array<IndexedKeywordDocument?>,
        index: Int,
        dirtyVerified: ConcurrentHashMap<NoteId, VerifiedResult>,
        discoveredMissing: MutableSet<NotePath>,
    ) {
        if (!dirty.file.isInside(rootDir)) {
            dirtyVerified[dirty.entry.id] = VerifiedResult(null)
            return
        }
        val target = SearchableNote(dirty.entry.id, dirty.entry.title, dirty.entry.tags)
        if (dirty.fingerprint.sizeBytes > MAX_MARKDOWN_BYTES) {
            upserts[index] = IndexedKeywordDocument(
                path = dirty.entry.id.path,
                fingerprint = dirty.fingerprint,
                metaHash = dirty.metaHash,
                tokens = KeywordFtsStore.buildDocumentTokens(dirty.entry.title, dirty.entry.tags, ""),
            )
            dirtyVerified[dirty.entry.id] = VerifiedResult(searchNote(target, "", keyword))
            return
        }
        when (val read = files.readStable(rootDir, dirty.entry.id.path, dirty.fingerprint)) {
            is StableRead.Read -> {
                upserts[index] = IndexedKeywordDocument(
                    path = dirty.entry.id.path,
                    fingerprint = read.fingerprint,
                    metaHash = dirty.metaHash,
                    tokens = KeywordFtsStore.buildDocumentTokens(dirty.entry.title, dirty.entry.tags, read.text),
                )
                dirtyVerified[dirty.entry.id] = VerifiedResult(searchNote(target, read.text, keyword))
            }
            StableRead.Missing -> {
                if (wasIndexed) discoveredMissing += dirty.entry.id.path
                dirtyVerified[dirty.entry.id] = VerifiedResult(null)
            }
            StableRead.Unreadable -> {
                upserts[index] = IndexedKeywordDocument(
                    path = dirty.entry.id.path,
                    fingerprint = dirty.fingerprint,
                    metaHash = dirty.metaHash,
                    tokens = KeywordFtsStore.buildDocumentTokens(dirty.entry.title, dirty.entry.tags, ""),
                )
                dirtyVerified[dirty.entry.id] = VerifiedResult(searchNote(target, "", keyword))
            }
            StableRead.Changed -> {
                dirtyVerified[dirty.entry.id] = VerifiedResult(searchNote(target, "", keyword))
            }
        }
    }

    private suspend fun verifyCandidates(
        rootDir: File,
        candidates: List<NoteEntry>,
        keyword: String,
        limit: Int,
        dirtyVerified: Map<NoteId, VerifiedResult>,
    ): List<KeywordHit> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        if (limit < candidates.size) {
            return withContext(Dispatchers.IO) {
                val results = ArrayList<KeywordHit>(limit)
                for (entry in candidates) {
                    ensureActive()
                    val hit = if (dirtyVerified.containsKey(entry.id)) {
                        dirtyVerified[entry.id]?.hit
                    } else {
                        searchCandidate(rootDir, entry, keyword)
                    }
                    if (hit != null) {
                        results += hit
                        if (results.size >= limit) break
                    }
                }
                results
            }
        }

        val workerCount = minOf(SEARCH_IO_PARALLELISM, candidates.size)
        if (workerCount == 1) {
            val single = candidates[0]
            val hit = if (dirtyVerified.containsKey(single.id)) {
                dirtyVerified[single.id]?.hit
            } else {
                withContext(Dispatchers.IO) {
                    searchCandidate(rootDir, single, keyword)
                }
            }
            return listOfNotNull(hit)
        }

        val cursor = AtomicInteger()
        val hits = arrayOfNulls<KeywordHit>(candidates.size)
        coroutineScope {
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    while (true) {
                        ensureActive()
                        val index = cursor.getAndIncrement()
                        if (index >= candidates.size) break
                        val entry = candidates[index]
                        hits[index] = if (dirtyVerified.containsKey(entry.id)) {
                            dirtyVerified[entry.id]?.hit
                        } else {
                            searchCandidate(rootDir, entry, keyword)
                        }
                    }
                }
            }
        }
        return hits.asSequence().filterNotNull().take(limit).toList()
    }

    private suspend fun searchCandidate(
        rootDir: File,
        entry: NoteEntry,
        keyword: String,
    ): KeywordHit? {
        val file = File(rootDir, entry.id.path.relativePath)
        if (!file.isInside(rootDir)) return null
        val target = SearchableNote(entry.id, entry.title, entry.tags)
        val fp = file.fingerprint()
        if (fp.sizeBytes > MAX_MARKDOWN_BYTES) {
            return searchNote(target, "", keyword)
        }
        return when (val read = files.readStable(rootDir, entry.id.path, fp)) {
            is StableRead.Read -> searchNote(target, read.text, keyword)
            StableRead.Missing -> null
            StableRead.Changed, StableRead.Unreadable -> searchNote(target, "", keyword)
        }
    }

    private class DirtyCandidate(
        val entry: NoteEntry,
        val file: File,
        val fingerprint: FileFingerprint,
        val metaHash: Int,
    )

    private class VerifiedResult(
        val hit: KeywordHit?,
    )

    private companion object {
        const val SEARCH_IO_PARALLELISM = 4
        const val PARALLEL_RECONCILE_THRESHOLD = 128
    }
}
