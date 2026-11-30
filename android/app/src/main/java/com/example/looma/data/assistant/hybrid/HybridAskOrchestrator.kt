package com.example.looma.data.assistant.hybrid

import com.example.looma.data.assistant.HybridStrategy
import com.example.looma.data.assistant.firebase.FirebaseHybridModelProvider
import com.example.looma.data.assistant.firebase.HybridRoutingPolicy
import com.example.looma.data.assistant.firebase.RouteSignals
import com.example.looma.data.assistant.firebase.RouteTarget
import com.example.looma.data.assistant.runtime.AgentEvent
import com.example.looma.data.assistant.runtime.AgentRequest
import com.example.looma.data.assistant.runtime.AgentResponse
import com.example.looma.data.assistant.runtime.AgentRuntimeExecutor
import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.RouteReason
import com.example.looma.data.assistant.runtime.TokenEstimator
import com.example.looma.data.assistant.tools.ToolDispatcher
import com.example.looma.data.assistant.tools.ToolsProvider
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import org.json.JSONObject

internal class HybridAskOrchestrator(
    private val executor: AgentRuntimeExecutor,
    private val provider: FirebaseHybridModelProvider,
    private val retriever: VaultPassageRetriever,
    private val isOnline: () -> Boolean,
) {
    fun stream(
        strategy: HybridStrategy,
        request: AgentRequest,
        tools: ToolsProvider,
        conversationUsesCloud: Boolean,
    ): Flow<AgentEvent> = channelFlow {
        when (strategy) {
            HybridStrategy.Cloud -> cloud(request, tools, reason = null, passages = null, canDegrade = false)
            HybridStrategy.OnDevice -> {
                send(AgentEvent.LoopInitiated)
                if (!provider.isNanoReady()) {
                    send(AgentEvent.Error(LlmError.OnDeviceUnavailable))
                    return@channelFlow
                }
                present(request.question, runNano(request.question, retrieve(request.question)), reason = null)
            }
            HybridStrategy.Auto -> auto(request, tools, conversationUsesCloud)
        }
    }

    private suspend fun ProducerScope<AgentEvent>.auto(
        request: AgentRequest,
        tools: ToolsProvider,
        conversationUsesCloud: Boolean,
    ) {
        val nanoReady = provider.isNanoReady()
        val decision = HybridRoutingPolicy.decide(
            RouteSignals(
                online = isOnline(),
                nanoReady = nanoReady,
                question = request.question,
                questionTokens = TokenEstimator.text(request.question),
                conversationUsesCloud = conversationUsesCloud,
            ),
        )
        if (decision.target == RouteTarget.Cloud) {
            cloud(request, tools, decision.reason, passages = null, canDegrade = nanoReady)
            return
        }
        send(AgentEvent.LoopInitiated)
        val passages = retrieve(request.question)
        val outcome = runNano(request.question, passages)
        if (outcome.accepted || decision.reason == RouteReason.Offline) {
            present(request.question, outcome, decision.reason)
            return
        }
        cloud(request, tools, outcome.escalation ?: RouteReason.Unverified, passages, canDegrade = false)
    }

    private suspend fun ProducerScope<AgentEvent>.cloud(
        request: AgentRequest,
        tools: ToolsProvider,
        reason: RouteReason?,
        passages: List<VaultPassage>?,
        canDegrade: Boolean,
    ) {
        val cloudRequest = if (passages.isNullOrEmpty()) {
            request
        } else {
            request.copy(question = "${request.question}\n\n$RETRIEVED_CONTEXT_HEADER\n${formatPassages(passages)}")
        }
        var streamed = false
        var degradation: RouteReason? = null
        executor.executeStream(provider.cloud, cloudRequest, tools).collect { event ->
            when (event) {
                is AgentEvent.StreamToken -> {
                    if (event.token.isNotEmpty()) streamed = true
                    send(event)
                }
                is AgentEvent.Error -> {
                    val degrade = HybridRoutingPolicy.degradationFor(event.error)
                    if (canDegrade && !streamed && degrade != null) degradation = degrade else send(event)
                }
                is AgentEvent.LoopTerminated -> send(
                    AgentEvent.LoopTerminated(
                        event.response.copy(
                            trace = (event.response.trace ?: InferenceTrace(InferenceOrigin.Cloud)).copy(reason = reason),
                        ),
                    ),
                )
                else -> send(event)
            }
        }
        val degraded = degradation ?: return
        present(request.question, runNano(request.question, passages ?: retrieve(request.question)), degraded)
    }

    private suspend fun ProducerScope<AgentEvent>.retrieve(question: String): List<VaultPassage> {
        val callId = UUID.randomUUID().toString()
        val args = JSONObject().put("query", question).toString()
        send(AgentEvent.ToolCallStarted(RETRIEVE_TOOL, args, callId))
        val passages = try {
            retriever.retrieve(question, HybridRoutingPolicy.NANO_PROMPT_BUDGET_TOKENS - TokenEstimator.text(question))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            send(AgentEvent.ToolCallFinished(RETRIEVE_TOOL, error.message ?: "Retrieval failed", isError = true, callId = callId))
            return emptyList()
        }
        val output = if (passages.isEmpty()) "No relevant passages found." else formatPassages(passages)
        send(AgentEvent.ToolCallFinished(RETRIEVE_TOOL, output, isError = false, callId = callId))
        return passages
    }

    private suspend fun runNano(question: String, passages: List<VaultPassage>): NanoOutcome {
        val prompt = buildString {
            if (passages.isEmpty()) {
                appendLine("Passages: none")
            } else {
                appendLine("Passages:")
                appendLine(formatPassages(passages))
            }
            appendLine()
            append("Question: ").append(question)
        }
        val raw = StringBuilder()
        var error: LlmError? = null
        provider.nano.answer(NANO_INSTRUCTION, prompt).collect { event ->
            when (event) {
                is LlmEvent.TextDelta -> raw.append(event.text)
                is LlmEvent.Failed -> error = event.error
                else -> Unit
            }
        }
        error?.let { return NanoOutcome(error = it, escalation = HybridRoutingPolicy.escalationFor(it) ?: RouteReason.OnDeviceUnavailable) }
        val json = ToolDispatcher().extractJsonObject(raw.toString())
            ?: return NanoOutcome(answer = raw.toString().trim().ifBlank { null }, escalation = RouteReason.Unverified)
        val answer = json.optString("answer").trim().ifBlank { null }
        if (json.optString("verdict") != "answer") {
            val reason = when (json.optString("reason")) {
                "needs_tools" -> RouteReason.NeedsTools
                "needs_more_context" -> RouteReason.NeedsMoreContext
                "complex_reasoning" -> RouteReason.ComplexReasoning
                else -> RouteReason.NeedsMoreContext
            }
            return NanoOutcome(answer = answer, escalation = reason, declined = true)
        }
        val byId = passages.associateBy { it.id }
        val byPath = passages.associateBy { it.path }
        val citations = buildList {
            val array = json.optJSONArray("citations")
            if (array != null) for (i in 0 until array.length()) add(array.optString(i).trim().removeSurrounding("[", "]"))
        }.filter { it.isNotEmpty() }
        val cited = citations.mapNotNull { byId[it] ?: byPath[it] }
        val valid = answer != null && cited.isNotEmpty() && cited.size == citations.size
        return NanoOutcome(
            answer = answer,
            sources = cited.map { it.path }.distinct(),
            accepted = valid,
            escalation = if (valid) null else RouteReason.Unverified,
        )
    }

    private suspend fun ProducerScope<AgentEvent>.present(question: String, outcome: NanoOutcome, reason: RouteReason?) {
        val answer = outcome.answer
        if (answer == null || (outcome.declined && reason == null)) {
            send(AgentEvent.Error(outcome.error ?: LlmError.OnDeviceDeclined))
            return
        }
        val text = buildString {
            append(answer)
            if (outcome.sources.isNotEmpty()) {
                append("\n\n")
                append(outcome.sources.joinToString(" · ") { "[[${it.removeSuffix(".md")}]]" })
            }
        }
        send(AgentEvent.StepStarted("generate"))
        send(AgentEvent.StreamToken(token = text))
        executor.sessionManager.replaceHistory(
            executor.sessionManager.messages + listOf(
                LlmMessage(LlmRole.User, question),
                LlmMessage(LlmRole.Model, text),
            ),
        )
        send(
            AgentEvent.LoopTerminated(
                AgentResponse(
                    text = text,
                    trace = InferenceTrace(InferenceOrigin.OnDevice, reason ?: outcome.escalation.takeIf { !outcome.accepted }),
                    finishReason = LlmFinishReason.STOP,
                ),
            ),
        )
    }

    private fun formatPassages(passages: List<VaultPassage>): String = passages.joinToString("\n\n") { passage ->
        buildString {
            append("[").append(passage.id).append("] ").append(passage.path)
            if (passage.section.isNotBlank()) append(" (").append(passage.section).append(")")
            append("\n").append(passage.text)
        }
    }

    private data class NanoOutcome(
        val answer: String? = null,
        val sources: List<String> = emptyList(),
        val accepted: Boolean = false,
        val declined: Boolean = false,
        val escalation: RouteReason? = null,
        val error: LlmError? = null,
    )

    private companion object {
        const val RETRIEVE_TOOL = "retrieve_context"
        const val RETRIEVED_CONTEXT_HEADER =
            "Relevant passages already retrieved from the vault (call tools if you need more):"
        const val NANO_INSTRUCTION =
            "You answer questions about the user's personal notes using only the numbered passages provided. " +
                "Reply with JSON only. If the passages contain the answer, set verdict to \"answer\", reason to \"none\", " +
                "write a concise Markdown answer in \"answer\", and list the ids of the passages you used in \"citations\", " +
                "for example [\"P1\",\"P3\"]. If the request needs tools such as creating or editing notes, needs notes " +
                "that are not in the passages, or needs multi-step reasoning, set verdict to \"escalate\", leave answer " +
                "empty, leave citations empty, and set reason to needs_tools, needs_more_context, or complex_reasoning."
    }
}
