package com.example.looma.feature.sync.data

import com.example.looma.core.model.Vault
import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DesktopWorkIntentStore
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.DesktopWorkState
import com.example.looma.core.work.PersistedWorkIntent
import com.example.looma.core.work.UniqueWorkPolicy
import com.example.looma.core.work.WorkProgressThrottler
import com.example.looma.feature.sync.domain.SyncPhase
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class DesktopSyncWorkPort(
    private val runner: DesktopWorkRunner,
    private val runSync: suspend (SyncVaultTarget, suspend (SyncPhase, Int, Int) -> Unit) -> Unit,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val intentStore: DesktopWorkIntentStore? = null,
    private val onTerminalFailure: (suspend (SyncVaultTarget, Throwable) -> Unit)? = null,
) : SyncWorkPort {

    override suspend fun enqueueSync(vault: Vault) {
        val target = SyncVaultTarget(vault)
        val key = workName(vault)
        val title = vault.name.ifBlank { key }
        if (intentStore != null) {
            withContext(Dispatchers.IO) {
                intentStore.upsert(
                    PersistedWorkIntent(
                        key = key,
                        kind = BackgroundWorkKind.Sync.name,
                        title = title,
                        requiresNetwork = true,
                        payload = mapOf(
                            PAYLOAD_VAULT_ID to vault.id.value,
                            PAYLOAD_VAULT_ROOT_PATH to vault.rootPath,
                            PAYLOAD_VAULT_NAME to vault.name,
                        ),
                    ),
                )
            }
        }
        runner.enqueue(
            key = key,
            policy = UniqueWorkPolicy.KEEP,
            kind = BackgroundWorkKind.Sync,
            title = title,
            requiresNetwork = true,
            onTerminalFailure = onTerminalFailure?.let { handler ->
                { error -> handler(target, error) }
            },
        ) { reporter ->
            val throttler = WorkProgressThrottler<SyncPhase>(timeSource = timeSource)
            runSync(target) { phase, completed, total ->
                if (throttler.shouldEmit(phase, completed, total)) {
                    reporter.report(completed = completed, total = total, phase = phase.name)
                }
            }
        }
    }

    override suspend fun cancelSync(vault: Vault) {
        val key = workName(vault)
        runner.cancel(key)
        if (intentStore != null) {
            withContext(Dispatchers.IO) {
                intentStore.remove(key)
            }
        }
    }

    override fun observeWork(vault: Vault): Flow<SyncActiveWork?> =
        runner.observe(workName(vault)).map { state ->
            when (state) {
                DesktopWorkState.Queued -> SyncActiveWork.Queued
                is DesktopWorkState.Running -> {
                    val phase = state.phase?.let { name ->
                        SyncPhase.entries.firstOrNull { it.name == name }
                    } ?: SyncPhase.SCANNING_LOCAL
                    SyncActiveWork.Running(
                        phase = phase,
                        completed = state.completed,
                        total = state.total,
                    )
                }
                else -> null
            }
        }.distinctUntilChanged()

    private fun workName(vault: Vault) = "vault-sync-${vault.id.value}"

    companion object {
        const val PAYLOAD_VAULT_ID = "vaultId"
        const val PAYLOAD_VAULT_ROOT_PATH = "vaultRootPath"
        const val PAYLOAD_VAULT_NAME = "vaultName"
    }
}
