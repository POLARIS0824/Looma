package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.example.looma.LocalAiCapabilities
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.localmodel.LocalHttpAiSettings
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.core.localmodel.LocalHttpEmbeddingTestResult
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.ON_DEVICE_CONNECTION_ID
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelProvidersViewModelHttpTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun gatesBundledControlsAndSupportsHttpInferenceTestSaveSelectAndClear() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-providers-http-vm-test").toFile()
        val dataDir = File(tempRoot, "data").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpClient = createLoomaHttpClient()
        val repository = AgentProviderRepository(
            store = AgentProviderStore(AppPaths(dataDir)),
            client = ProviderCatalogClient(httpClient),
            scope = scope,
        )
        val fakePort = FakeLocalHttpAiSettingsPort()
        try {
            withTimeout(5_000) { repository.loaded.first { it } }
            val vm = ModelProvidersViewModel(
                repository = repository,
                localModels = null,
                localEngine = null,
                localAiCapabilities = LocalAiCapabilities(
                    bundledModelDownloads = false,
                    httpInferenceEndpoint = true,
                    httpEmbeddingEndpoint = true,
                ),
                localHttpAiSettings = fakePort,
            )

            val initial = withTimeout(5_000) { vm.uiState.first { it.loaded } }
            assertFalse(initial.localModelsSupported)
            assertTrue(initial.httpInferenceSupported)

            vm.localInferenceBaseUrl.setTextAndPlaceCursorAtEnd("http://127.0.0.1:11434/v1")
            vm.localInferenceModelId.setTextAndPlaceCursorAtEnd("qwen3:8b")
            vm.localInferenceApiKey.setTextAndPlaceCursorAtEnd("secret-key")
            vm.localInferenceThinkingModels.setTextAndPlaceCursorAtEnd("qwen3:8b")

            vm.testLocalHttpInference()
            val tested = withTimeout(5_000) {
                vm.uiState.first { it.httpInference.testStatus != null }
            }
            val testStatus = requireNotNull(tested.httpInference.testStatus)
            assertTrue(testStatus.ok)
            assertEquals("Inference endpoint reachable (2 models available)", testStatus.message)

            vm.saveLocalHttpInference()
            val saved = withTimeout(5_000) {
                vm.uiState.first { it.httpInference.savedNotice && it.httpInference.saved.isConfigured }
            }
            assertEquals("http://127.0.0.1:11434/v1", saved.httpInference.saved.baseUrl)
            assertEquals("qwen3:8b", saved.httpInference.saved.resolvedModelId)

            vm.selectLocalHttpInference()
            val selected = withTimeout(5_000) {
                vm.uiState.first { it.selectedLocalModelId == "qwen3:8b" }
            }
            assertEquals("qwen3:8b", selected.selectedLocalModelId)
            assertEquals(ON_DEVICE_CONNECTION_ID, repository.selection.value?.connectionId)

            vm.localInferenceBaseUrl.setTextAndPlaceCursorAtEnd("")
            vm.saveLocalHttpInference()
            withTimeout(5_000) {
                vm.uiState.first { !it.httpInference.saved.isConfigured && it.selectedLocalModelId == null }
            }
            assertNull(repository.selection.value)
        } finally {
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
            Result.success("Inference endpoint reachable (2 models available)")

        override suspend fun testEmbedding(config: LocalHttpEmbeddingConfig): Result<LocalHttpEmbeddingTestResult> =
            Result.success(LocalHttpEmbeddingTestResult(768, "Embedding endpoint reachable (768d vector)"))
    }
}
