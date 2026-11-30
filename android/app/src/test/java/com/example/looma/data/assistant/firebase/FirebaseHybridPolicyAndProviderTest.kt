package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.AnswerModel
import com.example.looma.data.assistant.GenerationError
import com.example.looma.data.assistant.InferenceOrigin
import com.example.looma.data.assistant.InferenceRoute
import com.example.looma.data.assistant.ModelSource
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.type.Candidate
import com.google.firebase.ai.type.CitationMetadata
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GroundingMetadata
import com.google.firebase.ai.type.PromptFeedback
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.UrlContextMetadata
import com.google.firebase.ai.type.UsageMetadata
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(PublicPreviewAPI::class)
class FirebaseHybridPolicyAndProviderTest {

    @Test
    fun cloudFallbackModelIsGemini4Hydrogen() {
        assertEquals("gemini-4-hydrogen", HybridRoutingPolicy.CLOUD_FALLBACK_MODEL)
    }

    @Test
    fun evaluateFallbackReportsReasonsAndNonFallbackCases() {
        assertEquals(
            true to "context_limit",
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.PreferOnDevice,
                effective = InferenceRoute.PreferCloud,
                actualOrigin = InferenceOrigin.Cloud,
                multiStep = false,
                promptChars = HybridRoutingPolicy.ON_DEVICE_CHAR_BUDGET + 1,
            ),
        )
        assertEquals(
            true to "multi_step",
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.PreferOnDevice,
                effective = InferenceRoute.PreferCloud,
                actualOrigin = InferenceOrigin.Cloud,
                multiStep = true,
                promptChars = 100,
            ),
        )
        assertEquals(
            true to "on_device_fallback",
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.PreferOnDevice,
                effective = InferenceRoute.PreferOnDevice,
                actualOrigin = InferenceOrigin.Cloud,
                multiStep = false,
                promptChars = 100,
            ),
        )
        assertEquals(
            true to "cloud_fallback",
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.PreferCloud,
                effective = InferenceRoute.PreferCloud,
                actualOrigin = InferenceOrigin.OnDevice,
                multiStep = false,
                promptChars = 100,
            ),
        )
        assertEquals(
            false to null,
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.PreferOnDevice,
                effective = InferenceRoute.PreferOnDevice,
                actualOrigin = InferenceOrigin.OnDevice,
                multiStep = false,
                promptChars = 100,
            ),
        )
        assertEquals(
            false to null,
            HybridRoutingPolicy.evaluateFallback(
                requested = InferenceRoute.CloudOnly,
                effective = InferenceRoute.CloudOnly,
                actualOrigin = InferenceOrigin.Cloud,
                multiStep = false,
                promptChars = 100,
            ),
        )
    }

    @Test
    fun nullInferenceSourceUsesDefaultOriginInsteadOfAlwaysCloud() {
        val nullSource: InferenceSource? = null
        assertEquals(InferenceOrigin.OnDevice, nullSource.toOrigin(InferenceOrigin.OnDevice))
        assertEquals(InferenceOrigin.Cloud, nullSource.toOrigin(InferenceOrigin.Cloud))
        assertEquals(InferenceOrigin.OnDevice, InferenceSource.ON_DEVICE.toOrigin(InferenceOrigin.Cloud))
        assertEquals(InferenceOrigin.Cloud, InferenceSource.IN_CLOUD.toOrigin(InferenceOrigin.OnDevice))
    }

    @Test
    fun unconfiguredProviderExposesNoModelsAndNullBackend() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val provider = FirebaseHybridModelProvider(firebaseConfigured = false, scope = scope)
            assertTrue(provider.models.value.isEmpty())

            provider.refresh()
            assertTrue(provider.models.value.isEmpty())

            val dummyModel = AnswerModel(
                id = FirebaseHybridModelProvider.MODEL_ID,
                source = ModelSource.Hybrid,
                efforts = ThinkingEffort.entries,
                defaultEffort = ThinkingEffort.Off,
            )
            assertNull(provider.backend(dummyModel))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun configuredProviderDefaultsToPreferCloudRoute() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val provider = FirebaseHybridModelProvider(firebaseConfigured = true, scope = scope)
            val model = provider.models.value.single()
            assertEquals(InferenceRoute.PreferCloud, model.defaultRoute)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun configuredProviderBackendWithNullRouteDefaultsToPreferCloud() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val provider = FirebaseHybridModelProvider(firebaseConfigured = true, scope = scope)
            val model = provider.models.value.single()
            val backend = provider.backend(model, route = null)
            assertEquals("firebase-hybrid:PreferCloud", backend?.sessionKey)
            assertEquals(HybridRoutingPolicy.CLOUD_CHAR_BUDGET, backend?.contextBudgetChars)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun resolveEffectiveRouteWithNullRequestedDefaultsToPreferCloud() {
        val effective = HybridRoutingPolicy.resolveEffectiveRoute(
            requested = null,
            multiStep = false,
            promptChars = 100,
        )
        assertEquals(InferenceRoute.PreferCloud, effective)
    }

    @Test
    fun toContentsMapsToolRoleToFunctionInsteadOfUser() {
        val generator = FirebaseHybridGenerator(InferenceRoute.PreferCloud)
        val toContents = FirebaseHybridGenerator::class.java
            .getDeclaredMethod("toContents", List::class.java)
            .apply { isAccessible = true }

        val messages = listOf(
            LlmMessage(LlmRole.User, "Find notes"),
            LlmMessage(LlmRole.Tool, """{"notes":["a.md"]}"""),
        )
        @Suppress("UNCHECKED_CAST")
        val contents = toContents.invoke(generator, messages) as List<Content>
        assertEquals("user", contents[0].role)
        assertEquals("function", contents[1].role)
    }

    @Test
    fun mapErrorMapsResponseStoppedMalformedFunctionCallToClearError() {
        val generator = FirebaseHybridGenerator(InferenceRoute.PreferCloud)
        val mapError = FirebaseHybridGenerator::class.java
            .getDeclaredMethod("mapError", Throwable::class.java)
            .apply { isAccessible = true }

        val candidate = Candidate::class.java.getDeclaredConstructor(
            Content::class.java,
            List::class.java,
            CitationMetadata::class.java,
            FinishReason::class.java,
            String::class.java,
            GroundingMetadata::class.java,
            UrlContextMetadata::class.java,
        ).apply { isAccessible = true }.newInstance(
            content(role = "model") { },
            emptyList<Any>(),
            null,
            FinishReason.MALFORMED_FUNCTION_CALL,
            null,
            null,
            null,
        )
        val response = GenerateContentResponse::class.java.getDeclaredConstructor(
            List::class.java,
            InferenceSource::class.java,
            PromptFeedback::class.java,
            UsageMetadata::class.java,
            String::class.java,
        ).apply { isAccessible = true }.newInstance(
            listOf(candidate),
            InferenceSource.IN_CLOUD,
            null,
            null,
            null,
        )
        val error = ResponseStoppedException::class.java.getDeclaredConstructor(
            GenerateContentResponse::class.java,
            Throwable::class.java,
        ).apply { isAccessible = true }.newInstance(response, null)

        val mapped = mapError.invoke(generator, error) as GenerationError
        assertNotEquals(GenerationError.Failed(error.message), mapped)
    }
}
