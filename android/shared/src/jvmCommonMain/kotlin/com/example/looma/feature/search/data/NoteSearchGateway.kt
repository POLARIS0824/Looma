package com.example.looma.feature.search.data

import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.NoteListing
import com.example.looma.core.localmodel.LocalModelBusyException
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchHit
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.example.looma.feature.search.api.NoteSearchUnavailable
import com.example.looma.feature.search.data.semantic.SemanticIndexIncompleteException
import com.example.looma.feature.search.data.semantic.SemanticIndexMissingException
import com.example.looma.feature.search.data.semantic.SemanticModelMissingException
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticVaultChangedException
import kotlinx.coroutines.CancellationException

class NoteSearchGateway(
    private val vaults: VaultProvider,
    private val noteIndex: NoteIndex,
    private val keywordSearcher: KeywordSearcher,
    private val semanticSearch: SemanticSearchRepository?,
) : NoteSearch {
    private val listingStateLock = Any()
    private var lastReconciledListing: ReconciledListingKey? = null

    override suspend fun keyword(query: String, limit: Int): NoteSearchOutcome {
        val keyword = query.trim()
        if (keyword.isEmpty() || limit <= 0) return NoteSearchOutcome.Found(emptyList())
        return try {
            val vault = vaults.requireCurrentVault()
            val listing = listingFor(vault)
            val candidates = listing.items.filter { it.id.vaultId == vault.id }
            val byId = candidates.associateBy { it.id }
            val listingKey = ReconciledListingKey(
                vaultId = vault.id,
                rootPath = vault.rootPath,
                version = listing.version,
            )
            val needsReconcile = synchronized(listingStateLock) {
                lastReconciledListing != listingKey
            }
            val reconcileMode = if (needsReconcile) {
                KeywordReconcileMode.ALWAYS
            } else {
                KeywordReconcileMode.IF_UNRECONCILED
            }
            val hits = keywordSearcher.search(keyword, candidates, limit, reconcileMode)
            if (vaults.requireCurrentVault().id != vault.id) {
                return NoteSearchOutcome.Unavailable(NoteSearchUnavailable.VAULT_CHANGED)
            }
            if (needsReconcile && keyword.length >= KeywordFtsStore.MIN_FTS_QUERY_LENGTH) {
                synchronized(listingStateLock) {
                    lastReconciledListing = listingKey
                }
            }
            NoteSearchOutcome.Found(
                hits.mapNotNull { hit ->
                    val entry = byId[hit.id] ?: return@mapNotNull null
                    NoteSearchHit(
                        id = entry.id,
                        title = entry.title,
                        tags = entry.tags.toList(),
                        snippet = hit.body.firstOrNull()?.text ?: entry.markdownSnippet,
                    )
                },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.FAILED)
        }
    }

    override suspend fun semantic(query: String, limit: Int): NoteSearchOutcome {
        val text = query.trim()
        if (text.isEmpty() || limit <= 0) return NoteSearchOutcome.Found(emptyList())
        val semantic = semanticSearch
        if (semantic == null || !semantic.supported) {
            return NoteSearchOutcome.Unavailable(NoteSearchUnavailable.UNSUPPORTED_DEVICE)
        }
        return try {
            val vault = vaults.requireCurrentVault()
            val listing = listingFor(vault)
            val candidates: List<NoteEntry> = listing.items.filter { it.id.vaultId == vault.id }
            val byId = candidates.associateBy { it.id }
            val results = semantic.search(text, candidates, limit)
            if (vaults.requireCurrentVault().id != vault.id) {
                return NoteSearchOutcome.Unavailable(NoteSearchUnavailable.VAULT_CHANGED)
            }
            NoteSearchOutcome.Found(
                results.mapNotNull { result ->
                    val entry = byId[result.id] ?: return@mapNotNull null
                    NoteSearchHit(
                        id = result.id,
                        title = entry.title,
                        tags = entry.tags.toList(),
                        snippet = result.excerpt,
                        section = result.section.ifBlank { null },
                        similarity = result.similarity,
                    )
                },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: SemanticModelMissingException) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.MODEL_MISSING)
        } catch (_: SemanticIndexMissingException) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.INDEX_MISSING)
        } catch (_: SemanticIndexIncompleteException) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.INDEX_INCOMPLETE)
        } catch (_: SemanticVaultChangedException) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.VAULT_CHANGED)
        } catch (_: LocalModelBusyException) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.BUSY)
        } catch (_: Exception) {
            NoteSearchOutcome.Unavailable(NoteSearchUnavailable.FAILED)
        }
    }

    private suspend fun listingFor(vault: Vault): NoteListing {
        val inMemory = noteIndex.listing.value?.takeIf { it.vault == vault }
        if (inMemory != null) return inMemory
        val cached = noteIndex.loadCached()?.takeIf { it.vault == vault }
        if (cached != null) return cached
        return noteIndex.refresh()
    }

    private data class ReconciledListingKey(
        val vaultId: VaultId,
        val rootPath: String,
        val version: Long?,
    )
}
