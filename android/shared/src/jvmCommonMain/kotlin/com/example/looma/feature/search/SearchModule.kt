package com.example.looma.feature.search

import androidx.lifecycle.ViewModelProvider
import com.example.looma.LocalAiCapabilities
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.SearchHistoryRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.search.ui.home.HomeSearchViewModel
import com.example.looma.feature.search.ui.settings.SemanticSearchSettingsViewModel

class SearchModule(
    private val vaults: VaultRepository,
    private val noteIndex: NoteIndex,
    private val keywordSearcher: KeywordSearcher,
    val semantic: SemanticSearchRepository,
    val noteSearch: NoteSearch,
    private val history: SearchHistoryRepository,
    internal val weaveFeedback: WeaveFeedbackStore,
    private val evictSharedCaches: () -> Unit,
    private val localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(),
    private val localHttpAiSettings: LocalHttpAiSettingsPort? = null,
) {
    fun evictVectorCache() {
        evictSharedCaches()
    }

    fun homeSearchViewModelFactory(): ViewModelProvider.Factory =
        HomeSearchViewModel.factory(
            vaults = vaults,
            noteIndex = noteIndex,
            keywordSearcher = keywordSearcher,
            semantic = semantic,
            history = history,
        )

    fun semanticSettingsViewModelFactory(): ViewModelProvider.Factory =
        SemanticSearchSettingsViewModel.factory(
            repository = semantic,
            localAiCapabilities = localAiCapabilities,
            localHttpAiSettings = localHttpAiSettings,
        )
}
