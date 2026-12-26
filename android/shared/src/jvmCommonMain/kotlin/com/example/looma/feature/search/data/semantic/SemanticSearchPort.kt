package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.NoteEntry
import com.example.looma.feature.search.domain.SemanticResult
import java.io.IOException
import kotlinx.coroutines.flow.Flow

interface SemanticSearchPort {
    val supported: Boolean
    val modelState: Flow<SemanticWorkState>
    val indexState: Flow<SemanticWorkState>
    val hasIndex: Flow<Boolean>

    suspend fun search(
        query: String,
        candidates: List<NoteEntry>,
        limit: Int = MAX_RESULTS,
    ): List<SemanticResult>
    suspend fun releaseModel()

    companion object {
        const val MAX_RESULTS = 20
    }
}

class SemanticIndexMissingException : IOException()
class SemanticIndexIncompleteException : IOException()
