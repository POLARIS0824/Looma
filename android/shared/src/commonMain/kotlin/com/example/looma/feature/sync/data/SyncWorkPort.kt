package com.example.looma.feature.sync.data

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.feature.sync.domain.SyncPhase
import kotlinx.coroutines.flow.Flow

data class SyncVaultTarget(val id: VaultId, val rootPath: String) {
    constructor(vault: Vault) : this(vault.id, vault.rootPath)

    fun matches(vault: Vault?): Boolean = vault != null && vault.id == id && vault.rootPath == rootPath
}

sealed interface SyncActiveWork {
    data object Queued : SyncActiveWork
    data class Running(val phase: SyncPhase, val completed: Int, val total: Int) : SyncActiveWork
}

interface SyncWorkPort {
    suspend fun enqueueSync(vault: Vault)
    suspend fun cancelSync(vault: Vault)
    fun observeWork(vault: Vault): Flow<SyncActiveWork?>
}
