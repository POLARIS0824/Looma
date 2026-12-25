package com.example.looma.feature.search.data.semantic

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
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

data class SemanticVaultTarget(val id: VaultId, val rootPath: String) {
    constructor(vault: Vault) : this(vault.id, vault.rootPath)

    fun matches(vault: Vault?): Boolean = vault != null && vault.id == id && vault.rootPath == rootPath
}

interface SemanticWorkPort {
    val supported: Boolean
    val modelState: Flow<SemanticWorkState>
    val indexState: Flow<SemanticWorkState>
    val hasIndex: Flow<Boolean>

    suspend fun enqueueDownload()
    suspend fun cancelDownload()
    suspend fun notifyModelChanged()
    suspend fun enqueueIndex()
    suspend fun enqueueUpdates(vault: Vault)
    suspend fun cancelIndex()
    suspend fun cancelIndex(vaultId: VaultId)
}
