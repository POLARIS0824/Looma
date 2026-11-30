package com.example.looma.data.assistant.hybrid

import com.example.looma.data.assistant.runtime.TokenEstimator
import com.example.looma.data.note.NoteRepository
import com.example.looma.data.search.SemanticSearchRepository
import com.example.looma.data.vault.VaultRepository
import com.example.looma.domain.search.SearchableNote
import kotlinx.coroutines.CancellationException

internal data class VaultPassage(
    val id: String,
    val path: String,
    val section: String,
    val text: String,
)

internal class VaultPassageRetriever(
    private val semanticSearch: SemanticSearchRepository,
    private val vaults: VaultRepository,
    private val notes: NoteRepository,
) {
    suspend fun retrieve(query: String, budgetTokens: Int): List<VaultPassage> {
        val vault = vaults.requireCurrentVault()
        val candidates = notes.evidenceNotes(vault).items.map {
            SearchableNote(it.summary.id, it.summary.title, it.summary.tags)
        }
        if (candidates.isEmpty()) return emptyList()
        val raw = semantic(query, candidates).ifEmpty { keyword(query, candidates) }
        val passages = mutableListOf<VaultPassage>()
        var used = 0
        for ((path, section, text) in raw) {
            val id = "P${passages.size + 1}"
            val clipped = text.trim().take(MAX_PASSAGE_CHARS)
            val cost = TokenEstimator.text(clipped) + TokenEstimator.text(path) + PASSAGE_OVERHEAD_TOKENS
            if (used + cost > budgetTokens) break
            used += cost
            passages.add(VaultPassage(id, path, section, clipped))
        }
        return passages
    }

    private suspend fun semantic(query: String, candidates: List<SearchableNote>): List<Triple<String, String, String>> =
        try {
            semanticSearch.search(query, candidates).take(MAX_PASSAGES).map {
                Triple(it.id.path.relativePath, it.section, it.excerpt)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptyList()
        }

    private suspend fun keyword(query: String, candidates: List<SearchableNote>): List<Triple<String, String, String>> {
        val terms = (listOf(query.trim()) + query.split(WORD_SPLIT).filter { it.length >= MIN_TERM_LENGTH }
            .sortedByDescending { it.length }.take(MAX_TERMS)).distinct()
        val seen = mutableSetOf<String>()
        val results = mutableListOf<Triple<String, String, String>>()
        for (term in terms) {
            if (results.size >= MAX_PASSAGES) break
            val matches = runCatching { notes.search(candidates, term) }.getOrElse {
                if (it is CancellationException) throw it
                emptyList()
            }
            for (match in matches) {
                val path = match.id.path.relativePath
                if (!seen.add(path)) continue
                val text = match.hit.matches.joinToString("\n") { it.text.trim() }
                    .ifBlank { match.hit.titleMatch?.text.orEmpty() }
                if (text.isNotBlank()) results.add(Triple(path, "", text))
                if (results.size >= MAX_PASSAGES) break
            }
        }
        return results
    }

    private companion object {
        const val MAX_PASSAGES = 6
        const val MAX_PASSAGE_CHARS = 1_200
        const val PASSAGE_OVERHEAD_TOKENS = 12
        const val MIN_TERM_LENGTH = 3
        const val MAX_TERMS = 3
        val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")
    }
}
