package com.example.looma.feature.search.data.semantic

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.model.Vault
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SemanticIndexCancellationRegressionTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var tempDir: File
    private lateinit var vault: Vault
    private lateinit var store: PassageVectorStore
    private lateinit var work: SemanticSearchWork

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(FakeWorkerFactory())
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-semantic-cancel-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        tempDir = java.nio.file.Files.createTempDirectory("looma-semantic-cancel").toFile()
        File(tempDir, "models").mkdirs()
        val vaults = VaultRepository(context, VaultStorageAccess(context), scope)
        runBlocking {
            assertNull(withTimeout(5_000) { vaults.connect(vaultDir) })
            vault = withTimeout(5_000) { vaults.currentVault.first() }!!
        }
        store = PassageVectorStore(context, File(tempDir, "passages.db"))
        work = SemanticSearchWork(
            context,
            vaults,
            ModelFileDownloader(File(tempDir, "models")),
            store,
        )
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
    fun cancelIndexDisablesPersistedIndexState() = runBlocking {
        enableCompletedIndex()

        withTimeout(5_000) { work.cancelIndex() }

        assertFalse(store.enabled(vault.id))
    }

    @Test
    fun enqueueUpdatesAfterCancelDoesNotScheduleIncrementalWork() = runBlocking {
        enableCompletedIndex()

        withTimeout(5_000) { work.cancelIndex() }
        withTimeout(5_000) { work.enqueueUpdates(vault) }

        val jobs = indexWorkInfos()
        assertTrue("Expected no index work to be scheduled after cancellation, found $jobs", jobs.isEmpty())
        assertFalse(store.enabled(vault.id))
    }

    @Test
    fun repeatedEnqueueUpdatesAfterCancelSchedulesNothingAndStaysDisabled() = runBlocking {
        enableCompletedIndex()

        withTimeout(5_000) { work.cancelIndex() }
        withTimeout(5_000) { work.enqueueUpdates(vault) }
        withTimeout(5_000) { work.enqueueUpdates(vault) }

        val jobs = indexWorkInfos()
        assertTrue("Expected no index work to be scheduled after cancellation, found $jobs", jobs.isEmpty())
        assertFalse(store.enabled(vault.id))
    }

    private fun enableCompletedIndex() {
        store.enable(vault.id)
        store.markInitialized(vault.id)
        store.complete(vault.id)
        assertTrue(store.enabled(vault.id))
    }

    private suspend fun indexWorkInfos(): List<WorkInfo> = withTimeout(5_000) {
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow("semantic-index-${vault.id.value}")
            .first()
    }

    private class FakeWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = FakeWorker(appContext, workerParameters)
    }

    private class FakeWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
        override fun doWork(): Result = Result.success()
    }
}
