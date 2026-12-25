package com.example.looma.core.localmodel

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import java.io.Closeable
import java.io.File

class EmbeddingGemma(
    context: Context,
    modelFile: File,
) : EmbeddingRuntime {
    private val engineBackend = Backend.CPU()
    override val backend = "LiteRT-LM ${engineBackend.name}"
    override val dimensions = EmbeddingRuntime.DIMENSIONS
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

    override suspend fun document(text: String, title: String): FloatArray =
        embed(EmbeddingRuntime.documentInput(text, title))

    override suspend fun query(text: String): FloatArray =
        embed(EmbeddingRuntime.queryInput(text))

    private fun embed(text: String): FloatArray =
        engine.computeEmbedding(
            listOf(InputData.Text(text)),
            EmbeddingOptions(normalize = true),
        ).embedding

    override fun close() = engine.close()

    companion object {
        fun documentInput(text: String, title: String) = EmbeddingRuntime.documentInput(text, title)
        const val DIMENSIONS = EmbeddingRuntime.DIMENSIONS
    }
}
