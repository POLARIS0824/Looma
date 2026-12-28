package com.example.looma.desktop

import com.example.looma.LoomaGraph
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultWatchEvent
import com.example.looma.core.vault.VaultWatcher
import kotlinx.coroutines.CancellationException

internal class DesktopVaultSyncController(
    private val graph: LoomaGraph,
    private val vaultWatcher: VaultWatcher?,
    private val onNotifyActiveNote: () -> Unit,
    private val onError: (String?) -> Unit = {},
) {
    private var lastReadyVaultId: VaultId? = null
    private var lastReadyRootPath: String? = null

    suspend fun onVaultStatusChanged(status: VaultStatus) {
        val readyVault = (status as? VaultStatus.Ready)?.vault
        if (readyVault == null) {
            lastReadyVaultId = null
            lastReadyRootPath = null
            vaultWatcher?.watch(null)
            return
        }
        val isNewVault = readyVault.id != lastReadyVaultId || readyVault.rootPath != lastReadyRootPath
        if (!isNewVault) return
        lastReadyVaultId = readyVault.id
        lastReadyRootPath = readyVault.rootPath
        vaultWatcher?.watch(readyVault)
        try {
            graph.noteIndex.loadCached()
            graph.noteIndex.refresh(force = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.message)
        }
    }

    suspend fun onWatcherEvent(event: VaultWatchEvent, currentStatus: VaultStatus) {
        val activeVault = (currentStatus as? VaultStatus.Ready)?.vault ?: return
        val eventVault = when (event) {
            is VaultWatchEvent.Changed -> event.vault
            is VaultWatchEvent.Overflow -> event.vault
        }
        if (eventVault.id != activeVault.id) return
        refreshIncremental(currentStatus)
    }

    suspend fun onWindowFocusGained(currentStatus: VaultStatus) {
        refreshIncremental(currentStatus)
    }

    suspend fun onManualRefresh(): Boolean {
        onError(null)
        return try {
            graph.noteIndex.refresh(force = true)
            onNotifyActiveNote()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.message)
            false
        }
    }

    private suspend fun refreshIncremental(currentStatus: VaultStatus) {
        if (currentStatus !is VaultStatus.Ready) return
        try {
            graph.noteIndex.refresh(force = false)
            onNotifyActiveNote()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.message)
        }
    }
}
