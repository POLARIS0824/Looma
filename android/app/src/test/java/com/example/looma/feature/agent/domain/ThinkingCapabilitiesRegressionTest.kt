package com.example.looma.feature.agent.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class ThinkingCapabilitiesRegressionTest {
    @Before
    fun assumeReproEnabled() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
    }

    @Test
    fun openAiCompatibleThinkingModelsSupportThinking() {
        val models = listOf(
            "gpt-5.1",
            "gpt-5",
            "o3-mini",
            "o4-mini",
            "deepseek-r1",
            "deepseek-reasoner",
            "qwen3-235b",
            "qwq-32b",
            "glm-4.5",
            "kimi-k2-thinking",
            "claude-sonnet-4-20250514",
            "gemini-2.5-flash",
        )
        models.forEach { modelId ->
            assertTrue(
                "expected OPENAI_CHAT to support thinking for $modelId",
                ThinkingCapabilities.supportsThinking(ProviderProtocol.OPENAI_CHAT, modelId),
            )
        }
    }

    @Test
    fun gpt51AdvertisesAllThinkingEfforts() {
        assertEquals(
            ThinkingEffort.entries.toList(),
            ThinkingCapabilities.effortsFor(ProviderProtocol.OPENAI_CHAT, "gpt-5.1"),
        )
    }

    @Test
    fun nonThinkingOpenAiModelsOnlyOfferOff() {
        listOf("gpt-4o", "llama-3.1-8b").forEach { modelId ->
            assertFalse(
                "expected OPENAI_CHAT not to support thinking for $modelId",
                ThinkingCapabilities.supportsThinking(ProviderProtocol.OPENAI_CHAT, modelId),
            )
            assertEquals(
                listOf(ThinkingEffort.OFF),
                ThinkingCapabilities.effortsFor(ProviderProtocol.OPENAI_CHAT, modelId),
            )
        }
    }
}
