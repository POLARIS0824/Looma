package com.example.looma.feature.search.domain

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor

data class SearchMatch(
    val text: String,
    val ranges: List<IntRange>,
)

data class KeywordHit(
    val id: NoteId,
    val title: SearchMatch?,
    val tags: List<SearchMatch>,
    val body: List<SearchMatch>,
)

data class SemanticResult(
    val id: NoteId,
    val anchor: PassageAnchor,
    val section: String,
    val excerpt: String,
    val similarity: Double = 0.0,
)
