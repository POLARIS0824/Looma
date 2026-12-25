package com.example.looma.core.localmodel

import java.io.Closeable

interface EmbeddingRuntime : Closeable {
    val backend: String
        get() = "unknown"

    val dimensions: Int
        get() = DIMENSIONS

    val isReady: Boolean
        get() = true

    suspend fun document(text: String, title: String = "none"): FloatArray

    suspend fun query(text: String): FloatArray

    companion object {
        const val DIMENSIONS = 768

        fun documentInput(text: String, title: String): String =
            "title: $title | text: ${text.trim()}"

        fun queryInput(text: String): String =
            "task: search result | query: ${text.trim()}"
    }
}
