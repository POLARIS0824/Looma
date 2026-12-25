package com.example.looma.core.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.localmodel.ModelDownloadWorkState
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.feature.agent.data.local.AndroidModelDownloadWork
import com.example.looma.feature.sync.data.SyncActiveWork
import com.example.looma.feature.sync.data.SyncWork
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AndroidWorkAdaptersRegressionTest {
    private lateinit var context: Context
    private lateinit var manager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(NoOpWorkerFactory())
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        manager = WorkManager.getInstance(context)
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun syncWorkPreservesUniqueNameNetworkConstraintAndCancellation() = runBlocking {
        val syncWork = SyncWork(context)
        val vault = Vault(VaultId("vault-42"), "/tmp/vault-42")

        syncWork.enqueueSync(vault)

        val infos = manager.getWorkInfosForUniqueWork("vault-sync-vault-42").get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertEquals(SyncActiveWork.Queued, withTimeout(5_000) { syncWork.observeWork(vault).first() })

        syncWork.cancelSync(vault)
        assertNull(withTimeout(5_000) { syncWork.observeWork(vault).first { it == null } })
    }

    @Test
    fun androidModelDownloadWorkPreservesUniqueNameNetworkConstraintAndStateMapping() = runBlocking {
        val downloadWork = AndroidModelDownloadWork(context)

        downloadWork.enqueueDownload("gemma-4-e2b")

        val infos = manager.getWorkInfosForUniqueWork("generation-model-gemma-4-e2b").get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
        assertEquals(
            ModelDownloadWorkState.Queued,
            withTimeout(5_000) { downloadWork.observeDownload("gemma-4-e2b").first() },
        )

        downloadWork.cancelDownload("gemma-4-e2b")
        assertEquals(
            ModelDownloadWorkState.Cancelled,
            withTimeout(5_000) {
                downloadWork.observeDownload("gemma-4-e2b").first { it == ModelDownloadWorkState.Cancelled }
            },
        )
    }

    private class NoOpWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = NoOpWorker(appContext, workerParameters)
    }

    private class NoOpWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
        override fun doWork(): Result = Result.success()
    }
}
