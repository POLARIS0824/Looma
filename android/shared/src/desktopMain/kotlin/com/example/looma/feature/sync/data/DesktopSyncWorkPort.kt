package com.example.looma.feature.sync.data

import com.example.looma.core.model.Vault
import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.DesktopWorkState
import com.example.looma.core.work.UniqueWorkPolicy
import com.example.looma.core.work.WorkProgressThrottler
import com.example.looma.feature.sync.domain.SyncPhase
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class DesktopSyncWorkPort(
    private val runner: DesktopWorkRunner,
    private val runSync: suspend (SyncVaultTarget, suspend (SyncPhase, Int, Int) -> Unit) -> Unit,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : SyncWorkPort {

    override suspend fun enqueueSync(vault: Vault) {
        val target = SyncVaultTarget(vault)
        runner.enqueue(
            key = workName(vault),
            policy = UniqueWorkPolicy.KEEP,
            kind = BackgroundWorkKind.Sync,
            title = vault.name.ifBlank { workName(vault) },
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
        runner.cancel(workName(vault))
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
}
