package com.example.looma.feature.agent.data.local

import com.example.looma.feature.agent.data.local.LiteRtLmAdkModel.Companion.toInferenceRequest
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FinishReason
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.FunctionResponse
import com.google.adk.kt.types.GenerateContentConfig
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Tool
import com.google.adk.kt.types.Type
import com.example.looma.feature.agent.data.local.LocalInferenceRole as LiteRtLmRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteRtLmAdkModelTest {
    @Test
    fun streamingCombinesChannelThoughtAndInlineThinkTagsAndEmitsFinalStop() = runTest {
        val runtime = FakeLocalInferenceRuntime(
            chunks = listOf(
                LocalInferenceChunk(thought = "channel plan "),
                LocalInferenceChunk(text = "<th"),
                LocalInferenceChunk(text = "ink>inline step</think>Hello "),
                LocalInferenceChunk(text = "world<th"),
            ),
        )
        val model = LiteRtLmAdkModel(runtime, modelId = "local:gemma-4-e2b", effort = ThinkingEffort.MEDIUM)
        val responses = model.generateContent(simpleUserRequest("hi"), stream = true).toList()

        val partials = responses.filter { it.partial }
        val finals = responses.filter { !it.partial }
        assertTrue(partials.isNotEmpty())
        assertEquals(1, finals.size)

        val streamedThought = partials.flatMap { it.content?.parts.orEmpty() }
            .filter { it.thought == true }
            .joinToString("") { it.text.orEmpty() }
        val streamedVisible = partials.flatMap { it.content?.parts.orEmpty() }
            .filter { it.thought != true }
            .joinToString("") { it.text.orEmpty() }
        assertEquals("channel plan inline step", streamedThought)
        assertEquals("Hello world<th", streamedVisible)

        val finalResponse = finals.single()
        assertEquals(FinishReason.STOP, finalResponse.finishReason)
        assertEquals("model", finalResponse.content?.role)
        val finalParts = finalResponse.content?.parts.orEmpty()
        assertEquals("channel plan inline step", finalParts.single { it.thought == true }.text)
        assertEquals("Hello world<th", finalParts.single { it.thought != true }.text)
        assertEquals(0, runtime.cancelActiveCount)
    }

    @Test
    fun filtersControlTokensFromThoughtAndVisibleText() = runTest {
        assertEquals("clean text", LiteRtLmAdkModel.filterControlTokens("<ctrl99>clean <ctrl_end>text<ctrl0>"))

        val runtime = FakeLocalInferenceRuntime(
            chunks = listOf(
                LocalInferenceChunk(thought = "<ctrl99>think<ctrl100>"),
                LocalInferenceChunk(text = "<ctrl94>answer<ctrl95>"),
            ),
        )
        val model = LiteRtLmAdkModel(runtime, modelId = "local:gemma-4-e2b", effort = ThinkingEffort.LOW)
        val responses = model.generateContent(simpleUserRequest("hi"), stream = true).toList()

        val finalParts = responses.last { !it.partial }.content?.parts.orEmpty()
        assertEquals("think", finalParts.single { it.thought == true }.text)
        assertEquals("answer", finalParts.single { it.thought != true }.text)
    }

    @Test
    fun collectsToolCallsIntoFinalResponse() = runTest {
        val runtime = FakeLocalInferenceRuntime(
            chunks = listOf(
                LocalInferenceChunk(thought = "need search"),
                LocalInferenceChunk(
                    toolCalls = listOf(
                        LocalInferenceToolCall(
                            name = "search_notes",
                            arguments = mapOf("query" to "kotlin", "limit" to 5),
                        ),
                    ),
                ),
            ),
        )
        val model = LiteRtLmAdkModel(runtime, modelId = "local:gemma-4-e2b", effort = ThinkingEffort.LOW)
        val responses = model.generateContent(simpleUserRequest("find kotlin"), stream = true).toList()

        val partials = responses.filter { it.partial }
        assertEquals(1, partials.size)
        assertTrue(partials.all { it.content?.parts.orEmpty().none { part -> part.functionCall != null } })

        val finalResponse = responses.single { !it.partial }
        assertEquals(FinishReason.STOP, finalResponse.finishReason)
        val call = finalResponse.content?.parts.orEmpty().mapNotNull { it.functionCall }.single()
        assertEquals("search_notes", call.name)
        assertEquals(mapOf("query" to "kotlin", "limit" to 5), call.args)
    }

    @Test
    fun convertsLlmRequestHistoryToolsAndSystemInstruction() {
        val declaration = FunctionDeclaration(
            name = "search_notes",
            description = "Search notes by keyword",
            parameters = Schema(
                type = Type.OBJECT,
                description = "Search arguments",
                properties = mapOf(
                    "query" to Schema(type = Type.STRING, description = "Query string", format = "text"),
                    "limit" to Schema(type = Type.INTEGER, minimum = 1.0, maximum = 20.0),
                    "score" to Schema(type = Type.NUMBER, nullable = true),
                    "includeArchived" to Schema(type = Type.BOOLEAN),
                    "tags" to Schema(
                        type = Type.ARRAY,
                        items = Schema(type = Type.STRING, enum = listOf("work", "personal")),
                    ),
                    "filter" to Schema(
                        anyOf = listOf(Schema(type = Type.STRING), Schema(type = Type.NULL)),
                    ),
                ),
                required = listOf("query"),
            ),
            response = Schema(
                type = Type.OBJECT,
                properties = mapOf("count" to Schema(type = Type.INTEGER)),
            ),
        )
        val request = LlmRequest(
            contents = listOf(
                Content(role = Role.USER, parts = listOf(Part(text = "find notes"))),
                Content(
                    role = Role.MODEL,
                    parts = listOf(
                        Part(text = "hidden thought", thought = true),
                        Part(text = "Calling tool"),
                        Part(
                            functionCall = FunctionCall(
                                name = "search_notes",
                                args = mapOf("query" to "alpha", "extra" to null),
                                id = "call-1",
                            ),
                        ),
                    ),
                ),
                Content(
                    role = Role.USER,
                    parts = listOf(
                        Part(
                            functionResponse = FunctionResponse(
                                name = "search_notes",
                                response = mapOf("matches" to listOf("a.md"), "count" to 1),
                                id = "call-1",
                            ),
                        ),
                        Part(text = "follow up"),
                    ),
                ),
            ),
            config = GenerateContentConfig(
                systemInstruction = Content(
                    role = Role.SYSTEM,
                    parts = listOf(Part(text = "Rule 1"), Part(text = "   "), Part(text = "Rule 2")),
                ),
                tools = listOf(Tool(functionDeclarations = listOf(declaration))),
            ),
        )

        val converted = request.toInferenceRequest(modelId = "local:gemma-4-e2b", effort = ThinkingEffort.HIGH)

        assertEquals("local:gemma-4-e2b", converted.modelId)
        assertEquals(ThinkingEffort.HIGH, converted.effort)
        assertEquals("Rule 1\n\nRule 2", converted.systemInstruction)

        assertEquals(3, converted.history.size)
        assertEquals(LiteRtLmRole.USER, converted.history[0].role)
        assertEquals("find notes", converted.history[0].text)

        assertEquals(LiteRtLmRole.MODEL, converted.history[1].role)
        assertEquals("Calling tool", converted.history[1].text)
        assertEquals(1, converted.history[1].toolCalls.size)
        assertEquals("search_notes", converted.history[1].toolCalls[0].name)
        assertEquals(mapOf("query" to "alpha"), converted.history[1].toolCalls[0].arguments)

        assertEquals(LiteRtLmRole.TOOL, converted.history[2].role)
        assertEquals(1, converted.history[2].toolResponses.size)
        val (toolName, toolPayload) = converted.history[2].toolResponses.single()
        assertEquals("search_notes", toolName)
        val payloadJson = JSONObject(toolPayload)
        assertEquals(1, payloadJson.getInt("count"))
        assertEquals("a.md", payloadJson.getJSONArray("matches").getString(0))

        assertEquals(LiteRtLmRole.USER, converted.lastMessage.role)
        assertEquals("follow up", converted.lastMessage.text)

        assertEquals(1, converted.toolDescriptions.size)
        val toolJson = JSONObject(converted.toolDescriptions.single())
        assertEquals("search_notes", toolJson.getString("name"))
        assertEquals("Search notes by keyword", toolJson.getString("description"))
        val params = toolJson.getJSONObject("parameters")
        assertEquals("object", params.getString("type"))
        assertEquals("query", params.getJSONArray("required").getString(0))
        val props = params.getJSONObject("properties")
        assertEquals("string", props.getJSONObject("query").getString("type"))
        assertEquals("text", props.getJSONObject("query").getString("format"))
        assertEquals("integer", props.getJSONObject("limit").getString("type"))
        assertEquals(1.0, props.getJSONObject("limit").getDouble("minimum"), 0.0)
        assertEquals(20.0, props.getJSONObject("limit").getDouble("maximum"), 0.0)
        assertEquals("number", props.getJSONObject("score").getString("type"))
        assertTrue(props.getJSONObject("score").getBoolean("nullable"))
        assertEquals("boolean", props.getJSONObject("includeArchived").getString("type"))
        assertEquals("array", props.getJSONObject("tags").getString("type"))
        assertEquals("work", props.getJSONObject("tags").getJSONObject("items").getJSONArray("enum").getString(0))
        assertEquals(2, props.getJSONObject("filter").getJSONArray("anyOf").length())
        assertEquals("null", props.getJSONObject("filter").getJSONArray("anyOf").getJSONObject(1).getString("type"))
        assertNotNull(toolJson.optJSONObject("response"))
    }

    @Test
    fun emptyContentsThrowsInvalidConfiguration() {
        val request = LlmRequest(contents = emptyList())
        val failure = try {
            request.toInferenceRequest(modelId = "local:gemma-4-e2b", effort = ThinkingEffort.OFF)
            null
        } catch (error: ModelRequestException) {
            error.failure
        }
        assertEquals(AgentFailure.INVALID_CONFIGURATION, failure)
    }

    @Test
    fun exceedingOutputCharLimitCancelsRuntimeAndReturnsMaxTokens() = runTest {
        val chunk5000 = "a".repeat(5_000)
        val runtime = FakeLocalInferenceRuntime(
            chunks = listOf(
                LocalInferenceChunk(text = chunk5000),
                LocalInferenceChunk(text = chunk5000),
                LocalInferenceChunk(text = "b".repeat(2_001)),
                LocalInferenceChunk(text = "should not be collected"),
            ),
        )
        val model = LiteRtLmAdkModel(runtime, modelId = "local:gemma-4-e2b", effort = ThinkingEffort.OFF)
        val responses = model.generateContent(simpleUserRequest("write long"), stream = true).toList()

        assertEquals(1, runtime.cancelActiveCount)
        val finalResponse = responses.single { !it.partial }
        assertEquals(FinishReason.MAX_TOKENS, finalResponse.finishReason)
        val finalText = finalResponse.content?.parts.orEmpty().single { it.thought != true }.text.orEmpty()
        assertEquals(12_001, finalText.length)
        assertFalse(finalText.contains("should not be collected"))
    }

    @Test
    fun nonStreamingModeEmitsOnlyFinalResponse() = runTest {
        val runtime = FakeLocalInferenceRuntime(
            chunks = listOf(
                LocalInferenceChunk(thought = "step 1 "),
                LocalInferenceChunk(text = "<think>step 2</think>Hello "),
                LocalInferenceChunk(text = "there"),
                LocalInferenceChunk(
                    toolCalls = listOf(LocalInferenceToolCall("read_note", mapOf("path" to "a.md"))),
                ),
            ),
        )
        val model = LiteRtLmAdkModel(runtime, modelId = "local:gemma-4-e2b", effort = ThinkingEffort.LOW)
        val responses = model.generateContent(simpleUserRequest("hi"), stream = false).toList()

        assertEquals(1, responses.size)
        val only = responses.single()
        assertFalse(only.partial)
        assertEquals(FinishReason.STOP, only.finishReason)
        val parts = only.content?.parts.orEmpty()
        assertEquals("step 1 step 2", parts.single { it.thought == true }.text)
        assertEquals("Hello there", parts.single { it.thought != true && it.text != null }.text)
        assertEquals("read_note", parts.mapNotNull { it.functionCall }.single().name)
    }

    private fun simpleUserRequest(text: String): LlmRequest = LlmRequest(
        contents = listOf(Content(role = Role.USER, parts = listOf(Part(text = text)))),
    )

    private class FakeLocalInferenceRuntime(
        private val chunks: List<LocalInferenceChunk>,
    ) : LocalInferenceRuntime {
        var cancelActiveCount = 0
        val capturedRequests = mutableListOf<LocalInferenceRequest>()

        override fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk> = flow {
            capturedRequests += request
            for (chunk in chunks) {
                emit(chunk)
            }
        }

        override fun cancelActive() {
            cancelActiveCount += 1
        }

        override suspend fun resetConversation() = Unit

        override fun supportsThinking(modelId: String): Boolean = true
    }
}
