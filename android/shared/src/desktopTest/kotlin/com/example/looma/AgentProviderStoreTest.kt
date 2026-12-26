package com.example.looma

import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AgentProviderStoreTest {
    @Test
    fun roundTripsConnectionsSelectionAndDisabledSkillsWithKotlinxSerialization() = runTest {
        val root = Files.createTempDirectory("looma-agent-store-test").toFile()
        val paths = AppPaths(root)
        val store = AgentProviderStore(paths)
        val connection = ProviderConnection(
            id = "conn-1",
            name = "Primary OpenAI",
            preset = ProviderPreset.CUSTOM,
            protocol = ProviderProtocol.OPENAI_CHAT,
            baseUrl = "https://example.invalid/v1",
            apiKey = "sk-secret-roundtrip-12345",
            models = listOf(
                ProviderModel(id = "gpt-4o-mini", enabled = true),
                ProviderModel(id = "gpt-4.1", enabled = false),
            ),
        )
        val choice = AgentModelChoice(
            connectionId = "conn-1",
            modelId = "gpt-4o-mini",
            effort = ThinkingEffort.MEDIUM,
        )
        val disabled = setOf("skill-a", "skill-b")

        try {
            store.saveConnections(listOf(connection))
            store.saveSelection(choice)
            store.saveDisabledSkills(disabled)

            val loaded = store.load()
            assertEquals(1, loaded.connections.size)
            val restored = loaded.connections.first()
            assertEquals(connection.id, restored.id)
            assertEquals(connection.name, restored.name)
            assertEquals(connection.preset, restored.preset)
            assertEquals(connection.protocol, restored.protocol)
            assertEquals(connection.baseUrl, restored.baseUrl)
            assertEquals(connection.apiKey, restored.apiKey)
            assertEquals(connection.models, restored.models)

            assertNotNull(loaded.selection)
            assertEquals(choice, loaded.selection)
            assertEquals(disabled, loaded.disabledSkills)
        } finally {
            root.deleteRecursively()
        }
    }
}
