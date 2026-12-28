package com.example.looma.core.vault

import com.example.looma.core.model.Vault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface VaultWatchEvent {
    data class Changed(
        val vault: Vault,
        val relativePaths: Set<String>,
    ) : VaultWatchEvent

    data class Overflow(
        val vault: Vault,
    ) : VaultWatchEvent
}

interface VaultWatcher : AutoCloseable {
    val events: Flow<VaultWatchEvent>
    val watching: StateFlow<Vault?>

    fun watch(vault: Vault?)
}
