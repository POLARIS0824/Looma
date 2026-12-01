package com.example.looma.core.vault

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 统一写入入口 */
internal object VaultWriteCoordinator {
    private val gates = ConcurrentHashMap<VaultId, Mutex>()

    suspend fun <T> write(vault: Vault, block: suspend () -> T): T =
        gates.computeIfAbsent(vault.id) { Mutex() }.withLock {
            withContext(Dispatchers.IO + NonCancellable) { block() }
        }
}
