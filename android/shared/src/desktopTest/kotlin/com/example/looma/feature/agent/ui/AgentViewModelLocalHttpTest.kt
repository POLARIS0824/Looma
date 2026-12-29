package com.example.looma.feature.agent.ui

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.localmodel.LocalHttpAiSettings
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.AgentRunUpdate
import com.example.looma.feature.agent.data.AgentRuntime
import com.example.looma.feature.agent.data.local.LocalInferenceChunk
import com.example.looma.feature.agent.data.local.LocalInferenceRequest
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentSessionSummary
import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.example.looma.feature.agent.domain.ON_DEVICE_CONNECTION_ID
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ThinkingEffort
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentViewModelLocalHttpTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun emitsLocalHttpModelWithThinkingSupportAndClearsStaleSelectionWhenCleared(): Unit = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-agent-http-vm-test").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val dataDir = File(tempRoot, "data").apply { mkdirs() }
        val appPaths = AppPaths(dataDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpClient = createLoomaHttpClient()
        val vaults = VaultRepository(appPaths, VaultStorageAccess(), scope)
        val noteFiles = NoteFiles()
        val noteStore = NoteStore(vaults, InMemoryIndexStore(noteFiles))
        val repository = AgentProviderRepository(
            store = AgentProviderStore(appPaths),
            client = ProviderCatalogClient(httpClient),
            scope = scope,
        )
        val settingsFlow = MutableStateFlow(LocalHttpAiSettings())
        val thinkingModels = MutableStateFlow(setOf("qwen3:8b"))
        val localEngine = object : LocalInferenceRuntime {
            override suspend fun <T> withGenerationLease(block: suspend () -> T): T = block()
            override fun supportsThinking(modelId: String): Boolean = modelId in thinkingModels.value
            override fun cancelActive() = Unit
            override suspend fun resetConversation() = Unit
            override fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk> = emptyFlow()
        }
        val fakeRuntime = object : AgentRuntime {
            override suspend fun run(
                prompt: String,
                connection: ProviderConnection?,
                modelId: String,
                effort: ThinkingEffort,
                onUpdate: (AgentRunUpdate) -> Unit,
            ): String = "session-1"

            override suspend fun listSessions(vaultId: VaultId): List<AgentSessionSummary> = emptyList()
            override suspend fun loadSession(vaultId: VaultId, sessionId: String): List<AgentMessage> = emptyList()
            override suspend fun deleteSession(vaultId: VaultId, sessionId: String) = Unit
            override suspend fun listSkills(vault: Vault?): List<AgentSkillInfo> = emptyList()
            override fun reset() = Unit
            override fun cancelActiveLocal() = Unit
            override fun close() = Unit
        }

        try {
            assertNull(vaults.connect(vaultDir))
            withTimeout(5_000) { repository.loaded.first { it } }

            val vm = AgentViewModel(
                repository = repository,
                localModels = null,
                localEngine = localEngine,
                runtime = fakeRuntime,
                vaults = vaults,
                notes = noteStore,
                localHttpAiSettings = settingsFlow,
            )

            withTimeout(5_000) { vm.uiState.first { it.loaded } }
            assertTrue(vm.uiState.value.models.isEmpty())

            settingsFlow.value = LocalHttpAiSettings(
                inference = LocalHttpInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelIdOverride = "qwen3:8b",
                    thinkingModels = "qwen3:8b",
                ),
            )
            val withThinking = withTimeout(5_000) {
                vm.uiState.first { state ->
                    state.models.any { it.connectionId == ON_DEVICE_CONNECTION_ID && it.modelId == "qwen3:8b" }
                }
            }
            val option = withThinking.models.single()
            assertEquals(ON_DEVICE_CONNECTION_ID, option.connectionId)
            assertEquals("qwen3:8b", option.modelId)
            assertEquals("qwen3:8b", option.displayName)
            assertTrue(option.isLocal)
            assertEquals(ThinkingEffort.entries, option.efforts)

            vm.selectModel(option)
            val selectedState = withTimeout(5_000) {
                vm.uiState.first { it.selection?.modelId == "qwen3:8b" }
            }
            assertEquals(ON_DEVICE_CONNECTION_ID, selectedState.selection?.connectionId)
            assertTrue(selectedState.selection?.isLocal == true)

            settingsFlow.value = LocalHttpAiSettings(
                inference = LocalHttpInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelIdOverride = "",
                ),
            )
            val defaultModelState = withTimeout(5_000) {
                vm.uiState.first { state ->
                    state.models.any { it.modelId == LocalHttpInferenceConfig.DEFAULT_MODEL_ID }
                }
            }
            assertEquals(listOf(ThinkingEffort.OFF), defaultModelState.models.single().efforts)
            vm.selectModel(defaultModelState.models.single())
            withTimeout(5_000) {
                vm.uiState.first { it.selection?.modelId == LocalHttpInferenceConfig.DEFAULT_MODEL_ID }
            }

            settingsFlow.value = LocalHttpAiSettings(
                inference = LocalHttpInferenceConfig(baseUrl = ""),
            )
            val clearedState = withTimeout(5_000) {
                vm.uiState.first { it.models.isEmpty() && it.selection == null }
            }
            assertTrue(clearedState.models.isEmpty())
            assertNull(clearedState.selection)
            withTimeout(5_000) { repository.selection.first { it == null } }
        } finally {
            httpClient.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}
