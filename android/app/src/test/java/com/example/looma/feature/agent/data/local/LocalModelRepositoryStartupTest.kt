package com.example.looma.feature.agent.data.local

import android.app.Application
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.feature.agent.domain.LocalModelState
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LocalModelRepositoryStartupTest {
    private lateinit var app: Application
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        tempDir = File(app.cacheDir, "local-model-startup-${UUID.randomUUID()}").apply { mkdirs() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        if (::scope.isInitialized) scope.cancel()
        if (::tempDir.isInitialized) tempDir.deleteRecursively()
    }

    @Test
    fun constructionPerformsZeroSynchronousDiskProbesOrCatalogReads() = runBlocking {
        val callerThread = Thread.currentThread()
        val gate = CountDownLatch(1)
        val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-local-model-io")
        }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val noBackupDirOnCaller = AtomicInteger(0)
            val catalogOnCaller = AtomicInteger(0)
            val ramOnCaller = AtomicInteger(0)
            val catalogThread = AtomicReference<String?>(null)

            val guardedContext = object : ContextWrapper(app) {
                override fun getNoBackupFilesDir(): File {
                    if (Thread.currentThread() == callerThread) {
                        noBackupDirOnCaller.incrementAndGet()
                    }
                    gate.await(5, TimeUnit.SECONDS)
                    return tempDir
                }
            }

            val spec = GenerationModelSpec(
                id = "test-model",
                name = "Test Model",
                url = "https://example.com/test.litertlm",
                sha256 = "0".repeat(64),
                bytes = 1024L,
                minRamBytes = 512L,
            )
            val catalog = GenerationModelCatalog(
                modelsProvider = {
                    if (Thread.currentThread() == callerThread) {
                        catalogOnCaller.incrementAndGet()
                    }
                    catalogThread.set(Thread.currentThread().name)
                    listOf(spec)
                },
                totalRamBytesProvider = {
                    if (Thread.currentThread() == callerThread) {
                        ramOnCaller.incrementAndGet()
                    }
                    8_000_000_000L
                },
            )

            val repository = LocalModelRepository(
                context = guardedContext,
                scope = scope,
                catalog = catalog,
                ioDispatcher = ioDispatcher,
            )

            assertEquals(0, noBackupDirOnCaller.get())
            assertEquals(0, catalogOnCaller.get())
            assertEquals(0, ramOnCaller.get())
            assertEquals(emptyList<Any>(), repository.entries.value)
            assertEquals(emptyList<Any>(), repository.installed.value)

            gate.countDown()

            val loaded = withTimeout(5_000) {
                repository.entries.first { it.isNotEmpty() }
            }
            assertEquals(1, loaded.size)
            assertEquals("${LocalModelRepository.CATALOG_PREFIX}${spec.id}", loaded.single().id)
            assertTrue(catalogThread.get()?.startsWith("test-local-model-io") == true)
            assertEquals(0, noBackupDirOnCaller.get())
            assertEquals(0, catalogOnCaller.get())
            assertEquals(0, ramOnCaller.get())
        } finally {
            gate.countDown()
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun legacyFileMigrationRunsOffCallerThreadAndPopulatesInstalledModels() = runBlocking {
        val legacyFile = File(tempDir, "answer-model.litertlm").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val gate = CountDownLatch(1)
        val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-local-migration-io")
        }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val guardedContext = object : ContextWrapper(app) {
                override fun getNoBackupFilesDir(): File {
                    gate.await(5, TimeUnit.SECONDS)
                    return tempDir
                }
            }
            val catalog = GenerationModelCatalog(
                modelsProvider = { emptyList() },
                totalRamBytesProvider = { 8_000_000_000L },
            )

            val repository = LocalModelRepository(
                context = guardedContext,
                scope = scope,
                catalog = catalog,
                ioDispatcher = ioDispatcher,
            )

            assertTrue(legacyFile.isFile)
            assertEquals(emptyList<Any>(), repository.entries.value)
            assertEquals(emptyList<Any>(), repository.installed.value)

            gate.countDown()

            val loadedEntries = withTimeout(5_000) {
                repository.entries.first { it.isNotEmpty() }
            }
            val loadedInstalled = withTimeout(5_000) {
                repository.installed.first { it.isNotEmpty() }
            }

            assertFalse(legacyFile.exists())
            assertTrue(repository.importedFile.isFile)
            assertEquals(LocalModelRepository.IMPORTED_MODEL_ID, loadedEntries.single().id)
            assertEquals(LocalModelState.Ready, loadedEntries.single().state)
            assertEquals(LocalModelRepository.IMPORTED_MODEL_ID, loadedInstalled.single().id)
        } finally {
            gate.countDown()
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }
}
