package com.example.looma.feature.search.api

import com.example.looma.core.model.NoteId

data class NoteSearchHit(
    val id: NoteId,
    val title: String,
    val tags: List<String>,
    val snippet: String,
    val section: String? = null,
    val similarity: Double? = null,
)

enum class NoteSearchUnavailable {
    UNSUPPORTED_DEVICE,
    MODEL_MISSING,
    INDEX_MISSING,
    INDEX_INCOMPLETE,
    BUSY,
    VAULT_CHANGED,
    FAILED,
}

sealed interface NoteSearchOutcome {
    data class Found(val hits: List<NoteSearchHit>) : NoteSearchOutcome

    data class Unavailable(val reason: NoteSearchUnavailable) : NoteSearchOutcome
}

interface NoteSearch {
    suspend fun keyword(query: String, limit: Int): NoteSearchOutcome

    suspend fun semantic(query: String, limit: Int): NoteSearchOutcome
}
