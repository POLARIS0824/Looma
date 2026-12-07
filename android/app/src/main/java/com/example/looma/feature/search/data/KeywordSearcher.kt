package com.example.looma.feature.search.data

import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.Vault
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import com.example.looma.core.note.isInside
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.domain.KeywordHit
import com.example.looma.feature.search.domain.SearchableNote
import com.example.looma.feature.search.domain.searchNote
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeywordSearcher(
    private val vaults: VaultRepository,
    private val files: NoteFiles,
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
        val workerCount = minOf(SEARCH_IO_PARALLELISM, distinctCandidates.size)
        if (workerCount == 1) {
            return withContext(Dispatchers.IO) {
                listOfNotNull(searchCandidate(vault, rootDir, distinctCandidates.single(), keyword))
            }.take(limit)
        }

        val cursor = AtomicInteger()
        val hits = arrayOfNulls<KeywordHit>(distinctCandidates.size)
        coroutineScope {
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    while (true) {
                        ensureActive()
                        val index = cursor.getAndIncrement()
                        if (index >= distinctCandidates.size) break
                        hits[index] = searchCandidate(vault, rootDir, distinctCandidates[index], keyword)
                    }
                }
            }
        }
        return hits.asSequence().filterNotNull().take(limit).toList()
    }

    private suspend fun searchCandidate(
        vault: Vault,
        rootDir: File,
        entry: NoteEntry,
        keyword: String,
    ): KeywordHit? {
        val file = File(rootDir, entry.id.path.relativePath)
        if (!file.isInside(rootDir)) return null
        val target = SearchableNote(entry.id, entry.title, entry.tags)
        return when (val read = files.readStable(vault, entry.id.path, file.fingerprint())) {
            is StableRead.Read -> searchNote(target, read.text, keyword)
            StableRead.Missing -> null
            StableRead.Changed, StableRead.Unreadable -> searchNote(target, "", keyword)
        }
    }

    private companion object {
        const val SEARCH_IO_PARALLELISM = 4
    }
}
