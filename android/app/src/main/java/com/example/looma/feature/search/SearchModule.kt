package com.example.looma.feature.search

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.search.ui.home.HomeSearchViewModel
import com.example.looma.feature.search.ui.settings.SemanticSearchSettingsViewModel

class SearchModule(
    context: Context,
    private val vaults: VaultRepository,
    private val noteIndex: NoteIndex,
    private val keywordSearcher: KeywordSearcher,
    val semantic: SemanticSearchRepository,
    val noteSearch: NoteSearch,
    private val evictSharedCaches: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val database by lazy { SearchDatabase.build(AppPaths(appContext)) }
    private val history by lazy { SearchHistoryRepository(vaults, database.history()) }
    internal val weaveFeedback by lazy { WeaveFeedbackStore(database.weaveFeedback()) }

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
        SemanticSearchSettingsViewModel.factory(semantic)
}
