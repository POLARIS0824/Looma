package com.example.looma.feature.search.data.semantic

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.model.Vault
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowVMRuntime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SemanticIndexStateRegressionTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var tempDir: File
    private lateinit var vault: Vault
    private lateinit var store: PassageVectorStore
    private lateinit var work: SemanticSearchWork
    private lateinit var manager: WorkManager

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        ShadowVMRuntime.setIs64Bit(true)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-semantic-state-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        tempDir = Files.createTempDirectory("looma-semantic-state-").toFile()
        val vaults = VaultRepository(context, VaultStorageAccess(context), scope)
        runBlocking {
            assertNull(withTimeout(5_000) { vaults.connect(vaultDir) })
            vault = withTimeout(5_000) { vaults.currentVault.first() }!!
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(OutcomeWorkerFactory())
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        manager = WorkManager.getInstance(context)
        store = PassageVectorStore(context, File(tempDir, "passages.db"))
        work = SemanticSearchWork(context, vaults, ModelFileDownloader(tempDir), store)
    }

    @After
    fun tearDown() {
        scope.cancel()
        store.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
        tempDir.deleteRecursively()
        vaultDir.deleteRecursively()
    }

    @Test
    fun completedIndexWithStaleFailedWorkAfterSucceededRunIsReady() = runBlocking {
        enableCompletedIndex()
        val name = indexName()

        manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request(SUCCESS)).result.get()
        awaitHistory(name) { jobs -> jobs.any { it.state == WorkInfo.State.SUCCEEDED } }

        manager.enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, request(FAILURE)).result.get()
        awaitHistory(name) { jobs ->
            jobs.any { it.state == WorkInfo.State.SUCCEEDED } && jobs.any { it.state == WorkInfo.State.FAILED }
        }

        assertEquals(SemanticWorkState.Ready, indexState())
    }

    @Test
    fun completedIndexWithOnlyFailedWorkInfoIsReady() = runBlocking {
        enableCompletedIndex()
        val name = indexName()

        manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request(FAILURE)).result.get()
        awaitHistory(name) { jobs -> jobs.any { it.state == WorkInfo.State.FAILED } }

        assertEquals(SemanticWorkState.Ready, indexState())
    }

    @Test
    fun completedIndexWithStaleCancelledWorkInfoIsReady() = runBlocking {
        enableCompletedIndex()
        val name = indexName()
        val pending = OneTimeWorkRequest.Builder(OutcomeWorker::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(OUTCOME to SUCCESS))
            .build()

        manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, pending).result.get()
        manager.cancelUniqueWork(name).result.get()
        awaitHistory(name) { jobs -> jobs.any { it.state == WorkInfo.State.CANCELLED } }

        assertEquals(SemanticWorkState.Ready, indexState())
    }

    @Test
    fun completedDisabledIndexIsCancelled() = runBlocking {
        enableCompletedIndex()
        store.writableDatabase.execSQL(
            "UPDATE vault_state SET enabled = 0 WHERE vault = ?",
            arrayOf(vault.id.value),
        )

        assertEquals(SemanticWorkState.Cancelled, indexState())
    }

    private fun enableCompletedIndex() {
        store.enable(vault.id)
        store.markInitialized(vault.id)
        store.complete(vault.id)
        assertTrue(store.enabled(vault.id))
    }

    private fun indexName(): String = "semantic-index-${vault.id.value}"

    private fun request(outcome: String): OneTimeWorkRequest =
        OneTimeWorkRequest.Builder(OutcomeWorker::class.java)
            .setInputData(workDataOf(OUTCOME to outcome))
            .build()

    private suspend fun awaitHistory(name: String, predicate: (List<WorkInfo>) -> Boolean) {
        withTimeout(5_000) {
            while (!predicate(manager.getWorkInfosForUniqueWork(name).get())) {
                delay(10)
            }
        }
    }

    private suspend fun indexState(): SemanticWorkState =
        withTimeout(5_000) { work.indexState.first() }

    private class OutcomeWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = OutcomeWorker(appContext, workerParameters)
    }

    private class OutcomeWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
        override fun doWork(): ListenableWorker.Result =
            if (inputData.getString(OUTCOME) == FAILURE) {
                ListenableWorker.Result.failure()
            } else {
                ListenableWorker.Result.success()
            }
    }

    private companion object {
        const val OUTCOME = "outcome"
        const val FAILURE = "failure"
        const val SUCCESS = "success"
    }
}
