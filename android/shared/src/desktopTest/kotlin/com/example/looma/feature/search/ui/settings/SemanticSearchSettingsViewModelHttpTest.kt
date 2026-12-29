package com.example.looma.feature.search.ui.settings

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.example.looma.LocalAiCapabilities
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopEmbeddingRuntime
import com.example.looma.core.localmodel.LocalHttpAiSettings
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.core.localmodel.LocalHttpEmbeddingTestResult
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.feature.search.data.semantic.DesktopSemanticWorkPort
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.search.data.semantic.VectorSpaceKey
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SemanticSearchSettingsViewModelHttpTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun httpEmbeddingModeTestsSavesNotifiesModelChangedAndSwitchesToReadyWithoutMissingModelError() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-semantic-http-vm-test").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpClient = createLoomaHttpClient()
        val vault = Vault(VaultId("v-http"), vaultDir.canonicalPath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val vaultProvider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(vaultProvider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, vaultProvider, noteStore, scope)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val session = LocalModelSession(
            object : SystemMemoryMonitor {
                override fun totalRamBytes(): Long = 16L * 1024 * 1024 * 1024
                override fun isLowMemoryDevice(): Boolean = false
                override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
            },
        )
        val fakePort = FakeLocalHttpAiSettingsPort()
        val embeddingRuntime = DesktopEmbeddingRuntime(
            session = session,
            httpClient = httpClient,
            configProvider = {
                val cfg = fakePort.currentSettings().embedding
                if (cfg.isConfigured) {
                    DesktopEmbeddingConfig(
                        baseUrl = cfg.baseUrl,
                        modelId = cfg.modelId,
                        apiKey = cfg.apiKey,
                        dimensions = cfg.dimensions,
                    )
                } else {
                    null
                }
            },
        )
        lateinit var repository: SemanticSearchRepository
        repository = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = vaultProvider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = runner,
                    currentVault = vaultFlow,
                    requireCurrentVault = { vault },
                    storeProvider = { repository.store },
                    modelIsReady = { embeddingRuntime.isReady },
                    downloadModel = null,
                    rebuildIndex = { target, incremental, onProgress ->
                        repository.rebuildIndex(target, incremental, onProgress)
                    },
                    supported = true,
                )
            },
            embedderFactory = { embeddingRuntime },
            modelAvailable = { embeddingRuntime.isReady },
            vectorSpaceId = {
                val cfg = fakePort.currentSettings().embedding
                if (cfg.isConfigured) {
                    VectorSpaceKey(cfg.modelId, cfg.dimensions).fileKey()
                } else {
                    VectorSpaceKey("unconfigured", 768).fileKey()
                }
            },
        )

        try {
            val vm = SemanticSearchSettingsViewModel(
                repository = repository,
                localAiCapabilities = LocalAiCapabilities(
                    bundledModelDownloads = false,
                    httpInferenceEndpoint = true,
                    httpEmbeddingEndpoint = true,
                ),
                localHttpAiSettings = fakePort,
            )
            assertFalse(vm.bundledModelDownloads)
            assertTrue(vm.httpEmbeddingSupported)
            assertFalse(embeddingRuntime.isReady)

            assertEquals(SemanticWorkState.Idle, withTimeout(5_000) { vm.model.status.first { it != null } })

            vm.model.enqueue()
            assertEquals(SemanticSettingsAction.Idle, vm.model.action.value)

            val initialStore = repository.store.databaseFile

            vm.embeddingBaseUrl.setTextAndPlaceCursorAtEnd("http://127.0.0.1:11434/v1")
            vm.embeddingModelId.setTextAndPlaceCursorAtEnd("nomic-embed-text")
            vm.embeddingDimensions.setTextAndPlaceCursorAtEnd("768")

            vm.testEmbeddingEndpoint()
            val tested = withTimeout(5_000) { vm.httpEmbedding.first { it.testStatus != null } }
            val testStatus = requireNotNull(tested.testStatus)
            assertTrue(testStatus.ok)
            assertEquals("Embedding endpoint reachable (768d vector)", testStatus.message)

            vm.saveEmbeddingEndpoint()
            withTimeout(5_000) { vm.httpEmbedding.first { it.savedNotice && it.saved.isConfigured } }
            assertTrue(embeddingRuntime.isReady)
            assertEquals(
                SemanticWorkState.Ready,
                withTimeout(5_000) { vm.model.status.first { it == SemanticWorkState.Ready } },
            )
            val store768 = repository.store.databaseFile
            assertNotEquals(initialStore, store768)

            vm.embeddingModelId.setTextAndPlaceCursorAtEnd("mxbai-embed-large")
            vm.embeddingDimensions.setTextAndPlaceCursorAtEnd("1024")
            vm.saveEmbeddingEndpoint()
            withTimeout(5_000) { vm.httpEmbedding.first { it.saved.modelId == "mxbai-embed-large" && !it.saving } }
            assertNotEquals(store768, repository.store.databaseFile)
        } finally {
            repository.close()
            runner.close()
            httpClient.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    private class FakeLocalHttpAiSettingsPort : LocalHttpAiSettingsPort {
        private val mutable = MutableStateFlow(LocalHttpAiSettings())
        override val settings: StateFlow<LocalHttpAiSettings> = mutable.asStateFlow()

        override suspend fun saveInference(config: LocalHttpInferenceConfig) {
            mutable.value = mutable.value.copy(inference = config)
        }

        override suspend fun saveEmbedding(config: LocalHttpEmbeddingConfig) {
            mutable.value = mutable.value.copy(embedding = config)
        }

        override suspend fun testInference(config: LocalHttpInferenceConfig): Result<String> =
            Result.success("Inference endpoint reachable")

        override suspend fun testEmbedding(config: LocalHttpEmbeddingConfig): Result<LocalHttpEmbeddingTestResult> =
            Result.success(LocalHttpEmbeddingTestResult(768, "Embedding endpoint reachable (768d vector)"))
    }
}
