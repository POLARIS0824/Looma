package com.example.looma.feature.search.ui.home

import androidx.compose.runtime.Immutable
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.feature.search.domain.SearchMatch

@Immutable
data class HomeSearchResult(
    val note: NoteEntry,
    val titleMatch: SearchMatch? = null,
    val tagMatches: List<SearchMatch> = emptyList(),
    val matches: List<SearchMatch> = emptyList(),
    val passage: PassageAnchor? = null,
    val section: String = "",
) {
    val id: NoteId get() = note.id
    val title: String get() = note.title
    val path: NotePath get() = note.id.path
    val coverPath: String? get() = note.coverPath
    val listKey: String get() = note.id.path.relativePath
}

enum class SemanticMode {
    Off,
    Unsupported,
    Checking,
    NeedsModel,
    NeedsIndex,
    Updating,
    Partial,
    Ready,
    SearchFailed,
    ;

    val showsResults: Boolean
        get() = this == Ready || this == Updating || this == Partial
}

@Immutable
data class HomeSearchUiState(
    val vaultName: String = "",
    val query: String = "",
    val results: List<HomeSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val semantic: SemanticMode = SemanticMode.Off,
)
