package com.example.looma.core.vault

import com.example.looma.core.model.Vault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface VaultProvider {
    val currentVault: Flow<Vault?>
        get() = flow { emit(runCatching { requireCurrentVault() }.getOrNull()) }

    suspend fun requireCurrentVault(): Vault
}
