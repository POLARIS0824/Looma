package com.example.looma.core.localmodel

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import java.io.Closeable
import java.io.File

enum class EmbeddingBackend {
    CPU,
    GPU,
    NPU,
}

class EmbeddingGemma(
    context: Context,
    modelFile: File,
    backend: EmbeddingBackend = EmbeddingBackend.CPU,
) : Closeable {
    private val engineBackend = when (backend) {
        EmbeddingBackend.CPU -> Backend.CPU()
        EmbeddingBackend.GPU -> Backend.GPU()
        EmbeddingBackend.NPU -> Backend.NPU(nativeLibraryDir = context.applicationInfo.nativeLibraryDir)
    }
    val backend = "LiteRT-LM ${engineBackend.name}"
    private val engine = EmbeddingEngine(
        EmbeddingEngineConfig(
            modelPath = modelFile.absolutePath,
            backend = engineBackend,
            cacheDir = context.cacheDir.absolutePath,
        ),
    ).also { created ->
        try {
            created.initialize()
        } catch (error: Throwable) {
            runCatching { created.close() }
            throw error
        }
    }

    fun document(text: String, title: String = "none"): FloatArray =
        embed(documentInput(text, title))

    fun query(text: String): FloatArray =
        embed("task: search result | query: ${text.trim()}")

    private fun embed(text: String): FloatArray =
        engine.computeEmbedding(
            listOf(InputData.Text(text)),
            EmbeddingOptions(normalize = true),
        ).embedding

    override fun close() = engine.close()

    companion object {
        fun documentInput(text: String, title: String) = "title: $title | text: ${text.trim()}"
        const val DIMENSIONS = 768
    }
}
