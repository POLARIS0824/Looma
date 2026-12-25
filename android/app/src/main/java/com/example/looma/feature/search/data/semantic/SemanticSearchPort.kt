package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.feature.search.domain.SemanticResult
import java.io.IOException
import kotlinx.coroutines.flow.Flow

sealed interface SemanticWorkState {
    data object Unavailable : SemanticWorkState
    data object Idle : SemanticWorkState
    data object Queued : SemanticWorkState
    data class Running(val completed: Int, val total: Int) : SemanticWorkState
    data object Partial : SemanticWorkState
    data object Ready : SemanticWorkState
    data object Cancelled : SemanticWorkState
    data object Failed : SemanticWorkState
}

interface SemanticSearchPort {
    val supported: Boolean
    val modelState: Flow<SemanticWorkState>
    val indexState: Flow<SemanticWorkState>
    val hasIndex: Flow<Boolean>

    suspend fun search(
        query: String,
        candidates: List<NoteEntry>,
        limit: Int = MAX_RESULTS,
    ): List<SemanticResult>
    suspend fun releaseModel()

    companion object {
        const val MAX_RESULTS = 20
    }
}

data class SemanticVaultTarget(val id: VaultId, val rootPath: String) {
    constructor(vault: Vault) : this(vault.id, vault.rootPath)

    fun matches(vault: Vault?): Boolean = vault != null && vault.id == id && vault.rootPath == rootPath
}

class SemanticModelMissingException : IOException()
class SemanticIndexMissingException : IOException()
class SemanticIndexIncompleteException : IOException()
class SemanticVaultChangedException : IOException()
