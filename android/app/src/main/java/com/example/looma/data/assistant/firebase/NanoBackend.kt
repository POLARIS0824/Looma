package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

@OptIn(PublicPreviewAPI::class)
internal class NanoBackend {
    private val models = mutableMapOf<String, GenerativeModel>()

    fun answer(systemInstruction: String, prompt: String): Flow<LlmEvent> = flow {
        emit(LlmEvent.Trace(InferenceTrace(InferenceOrigin.OnDevice)))
        val model = model(systemInstruction)
        var attempt = 0
        while (true) {
            var emitted = false
            try {
                model.generateContentStream(prompt).collect { chunk ->
                    val text = chunk.text.orEmpty()
                    if (text.isNotEmpty()) {
                        emitted = true
                        emit(LlmEvent.TextDelta(text))
                    }
                }
                emit(LlmEvent.Finished(LlmFinishReason.STOP))
                return@flow
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                val mapped = error.toLlmError()
                if (mapped == LlmError.OnDeviceBusy && !emitted && attempt == 0) {
                    attempt++
                    delay(BUSY_BACKOFF_MS)
                    continue
                }
                emit(LlmEvent.Failed(mapped))
                return@flow
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun model(systemInstruction: String): GenerativeModel = synchronized(models) {
        models.getOrPut(systemInstruction) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = HybridRoutingPolicy.CLOUD_MODEL,
                generationConfig = generationConfig {
                    temperature = 0.2f
                    maxOutputTokens = HybridRoutingPolicy.NANO_MAX_OUTPUT_TOKENS
                    responseMimeType = "application/json"
                    responseSchema = ANSWER_SCHEMA
                },
                systemInstruction = content { text(systemInstruction) },
                onDeviceConfig = OnDeviceConfig(
                    mode = InferenceMode.ONLY_ON_DEVICE,
                    maxOutputTokens = HybridRoutingPolicy.NANO_MAX_OUTPUT_TOKENS,
                    temperature = 0.2f,
                ),
            )
        }
    }

    private companion object {
        const val BUSY_BACKOFF_MS = 800L
        val ANSWER_SCHEMA = Schema.obj(
            properties = mapOf(
                "verdict" to Schema.enumeration(listOf("answer", "escalate")),
                "reason" to Schema.enumeration(listOf("none", "needs_tools", "needs_more_context", "complex_reasoning")),
                "answer" to Schema.string(),
                "citations" to Schema.array(Schema.string()),
            ),
        )
    }
}
