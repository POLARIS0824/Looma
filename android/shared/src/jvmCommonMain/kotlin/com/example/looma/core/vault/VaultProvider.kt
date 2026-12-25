package com.example.looma.core.vault

import com.example.looma.core.model.Vault

interface VaultProvider {
    suspend fun requireCurrentVault(): Vault
}
