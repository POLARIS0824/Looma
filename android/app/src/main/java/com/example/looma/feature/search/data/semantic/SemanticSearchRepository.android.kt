package com.example.looma.feature.search.data.semantic

import android.content.Context
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import kotlinx.coroutines.CoroutineScope

fun SemanticSearchRepository(
    context: Context,
    vaults: VaultRepository,
    noteIndex: NoteIndex,
    files: NoteFiles,
    session: LocalModelSession,
    scope: CoroutineScope,
    workFactory: (ModelFileDownloader, PassageVectorStore) -> SemanticWorkPort = { downloader, vectorStore ->
        SemanticSearchWork(context, vaults, downloader, vectorStore)
    },
): SemanticSearchRepository {
    val appContext = context.applicationContext
    return SemanticSearchRepository(
        appPaths = AppPaths(appContext),
        vaults = vaults,
        noteIndex = noteIndex,
        files = files,
        session = session,
        scope = scope,
        workFactory = workFactory,
        embedderFactory = { modelFiles ->
            val modelFile = modelFiles.open(EmbeddingModelCatalog.MODEL) ?: throw SemanticModelMissingException()
            EmbeddingGemma(appContext, modelFile)
        },
    )
}
