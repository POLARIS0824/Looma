package com.example.looma.feature.search

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.data.KeywordFtsStore
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.NoteSearchGateway
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchWork
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.search.ui.home.HomeSearchViewModel
import com.example.looma.feature.search.ui.settings.SemanticSearchSettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SearchModule(
    context: Context,
    private val vaults: VaultRepository,
    private val noteIndex: NoteIndex,
    private val noteFiles: NoteFiles,
    private val localModels: LocalModelSession,
    private val appScope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val database by lazy { SearchDatabase.build(AppPaths(appContext)) }

    private val history by lazy { SearchHistoryRepository(vaults, database.history()) }
    private val keywordFtsLazy = lazy {
        KeywordFtsStore(
            context = appContext,
            file = appContext.noBackupFilesDir.resolve("keyword-search").resolve("keyword-fts.db"),
        )
    }
    private val keywordFtsStore: KeywordFtsStore by keywordFtsLazy
    private val keywordSearcher by lazy { KeywordSearcher(vaults, noteFiles, keywordFtsStore) }
    private val semanticLazy = lazy {
        SemanticSearchRepository(
            context = appContext,
            vaults = vaults,
            noteIndex = noteIndex,
            files = noteFiles,
            session = localModels,
            scope = appScope,
            workFactory = { modelFiles, store ->
                SemanticSearchWork(appContext, vaults, modelFiles, store)
            },
        )
    }
    val semantic: SemanticSearchRepository by semanticLazy
    val noteSearch: NoteSearch by lazy {
        NoteSearchGateway(vaults, noteIndex, keywordSearcher, semantic)
    }
    internal val weaveFeedback by lazy { WeaveFeedbackStore(database.weaveFeedback()) }

    init {
        appScope.launch(Dispatchers.IO) {
            noteIndex.changes.collect { change ->
                if (change is IndexChange.Updated) {
                    keywordSearcher.applyIndexChange(change)
                }
            }
        }
    }

    fun evictVectorCache() {
        if (semanticLazy.isInitialized()) semantic.evictCache()
        if (keywordFtsLazy.isInitialized()) keywordFtsStore.evictCache()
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
