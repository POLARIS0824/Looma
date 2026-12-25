package com.example.looma.core.localmodel

import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.DesktopWorkState
import com.example.looma.core.work.UniqueWorkPolicy
import com.example.looma.core.work.WorkProgressThrottler
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class DesktopModelDownloadWorkPort(
    private val runner: DesktopWorkRunner,
    private val runDownload: suspend (String, suspend (Int) -> Unit) -> Unit,
    private val titleForModel: (String) -> String = { it },
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ModelDownloadWorkPort {

    override suspend fun enqueueDownload(modelId: String) {
        runner.enqueue(
            key = workName(modelId),
            policy = UniqueWorkPolicy.KEEP,
            kind = BackgroundWorkKind.GenerationModelDownload,
            title = titleForModel(modelId),
        ) { reporter ->
            val throttler = WorkProgressThrottler<Unit>(timeSource = timeSource)
            runDownload(modelId) { progress ->
                if (throttler.shouldEmit(Unit, progress, 100)) {
                    reporter.report(completed = progress, total = 100, phase = null)
                }
            }
        }
    }

    override suspend fun cancelDownload(modelId: String) {
        runner.cancel(workName(modelId))
    }

    override fun observeDownload(modelId: String): Flow<ModelDownloadWorkState> =
        runner.observe(workName(modelId)).map { state ->
            when (state) {
                DesktopWorkState.Idle -> ModelDownloadWorkState.Idle
                DesktopWorkState.Queued -> ModelDownloadWorkState.Queued
                is DesktopWorkState.Running -> ModelDownloadWorkState.Running(state.completed)
                DesktopWorkState.Succeeded -> ModelDownloadWorkState.Succeeded
                is DesktopWorkState.Failed -> ModelDownloadWorkState.Failed
                is DesktopWorkState.Cancelled -> ModelDownloadWorkState.Cancelled
            }
        }.distinctUntilChanged()

    private fun workName(modelId: String) = "generation-model-$modelId"
}
