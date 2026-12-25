package com.example.looma.feature.search.data.semantic

import android.content.Context
import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import com.example.looma.core.note.isInside
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.domain.SemanticChunk
import com.example.looma.feature.search.domain.SemanticResult
import com.example.looma.feature.search.domain.cappedForModel
import com.example.looma.feature.search.domain.semanticChunks
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface SemanticEmbedder : Closeable {
    suspend fun document(text: String, title: String = "none"): FloatArray
    suspend fun query(text: String): FloatArray
}

class SemanticSearchRepository(
    private val context: Context,
    private val vaults: VaultRepository,
    private val noteIndex: NoteIndex,
    private val files: NoteFiles,
    private val session: LocalModelSession,
    scope: CoroutineScope,
    workFactory: (ModelFileDownloader, PassageVectorStore) -> SemanticWorkPort = { downloader, vectorStore ->
        SemanticSearchWork(context, vaults, downloader, vectorStore)
    },
) : SemanticSearchPort {
    private val directory = context.noBackupFilesDir.resolve("semantic-search")
    private val modelFiles = ModelFileDownloader(directory)

    internal val store = PassageVectorStore(
        context,
        directory.resolve("passages-" + EmbeddingModelCatalog.VECTOR_SPACE_ID + ".db"),
    )
    private val work: SemanticWorkPort = workFactory(modelFiles, store)
    private val indexMutex = Mutex()
    private var model: SemanticEmbedder? = null
    internal var modelAvailable: () -> Boolean = { modelFiles.exists(EmbeddingModelCatalog.MODEL) }
    internal var embedderFactory: suspend () -> SemanticEmbedder = { openEmbeddingModel() }

    override val supported: Boolean get() = work.supported
    override val modelState: Flow<SemanticWorkState> by lazy { work.modelState }
    override val indexState: Flow<SemanticWorkState> = work.indexState
    override val hasIndex: Flow<Boolean> = work.hasIndex

    init {
        scope.launch {
            noteIndex.changes.collect { change ->
                if (change is IndexChange.Updated) onIndexUpdated(change)
            }
        }
        scope.launch {
            var lastVaultId: VaultId? = null
            vaults.currentVault.collect { vault ->
                val nextId = vault?.id
                if (lastVaultId != null && lastVaultId != nextId) {
                    store.evictCache()
                }
                lastVaultId = nextId
            }
        }
    }

    fun evictCache() = store.evictCache()

    suspend fun enqueueModelDownload() = work.enqueueDownload()

    suspend fun cancelModelDownload() = work.cancelDownload()

    suspend fun deleteModel() {
        work.cancelDownload()
        work.cancelIndex()
        releaseModel()
        withContext(Dispatchers.IO) {
            modelFiles.delete(EmbeddingModelCatalog.MODEL)
        }
        work.notifyModelChanged()
    }

    suspend fun enqueueIndex() = work.enqueueIndex()

    suspend fun cancelIndex() = work.cancelIndex()

    suspend fun cancelIndex(vaultId: VaultId) = work.cancelIndex(vaultId)

    suspend fun downloadModel(onProgress: suspend (Int) -> Unit) = withContext(Dispatchers.IO) {
        modelFiles.download(EmbeddingModelCatalog.MODEL, onProgress)
    }

    override suspend fun releaseModel() = withContext(Dispatchers.IO) {
        session.release(LocalModelSession.Model.Embedding)
    }

    private fun closeModel() {
        val closing = model
        model = null
        closing?.close()
    }

    private suspend fun onIndexUpdated(change: IndexChange.Updated) {
        if (!supported) return
        val paths = (change.removed + change.upserts.map { it.id.path }).distinct()
        if (paths.isEmpty()) return
        val shouldEnqueue = withContext(Dispatchers.IO) {
            if (!store.enabled(change.vault.id)) return@withContext false
            store.mark(change.vault.id, paths)
            store.hasPending(change.vault.id)
        }
        if (!shouldEnqueue) return
        if (!modelAvailable()) return
        work.enqueueUpdates(change.vault)
    }

    suspend fun rebuildIndex(
        target: SemanticVaultTarget,
        incremental: Boolean = false,
        onProgress: suspend (completed: Int, total: Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        coroutineScope {
            val watcher = launch {
                vaults.currentVault.first { !target.matches(it) }
                throw SemanticVaultChangedException()
            }
            try {
                indexMutex.withLock {
                    val vault = vaults.currentVault.first()?.takeIf(target::matches)
                        ?: throw SemanticVaultChangedException()
                    val rootDir = File(vault.rootPath).canonicalFile
                    try {
                        if (incremental && store.initialized(vault.id)) {
                            updatePending(vault, rootDir, onProgress)
                        } else {
                            rebuildIndex(vault, rootDir, onProgress)
                        }
                    } finally {
                        withContext(NonCancellable) { session.release(LocalModelSession.Model.Embedding) }
                    }
                }
            } finally {
                watcher.cancel()
            }
        }
    }

    private suspend fun rebuildIndex(vault: Vault, rootDir: File, onProgress: suspend (Int, Int) -> Unit) {
        if (!modelAvailable()) throw SemanticModelMissingException()
        val tree = files.scan(vault)
        val candidates = tree.notes.entries.map { (path, fingerprint) -> NoteId(vault.id, path) to fingerprint }
        val existingFingerprints = store.fingerprints(vault.id)
        val checkActive = coroutineContext::ensureActive
        onProgress(0, candidates.size)
        for ((index, entry) in candidates.withIndex()) {
            checkActive()
            val (id, fingerprint) = entry
            if (existingFingerprints[id.path] != fingerprint || store.isSkipped(id)) {
                try {
                    updateNote(id, vault, rootDir, fingerprint, checkActive)
                } catch (_: SemanticIndexIncompleteException) {
                    store.mark(vault.id, listOf(id.path))
                }
            }
            onProgress(index + 1, candidates.size)
        }
        if (!SemanticVaultTarget(vault).matches(vaults.currentVault.first())) throw SemanticVaultChangedException()
        checkActive()
        if (tree.complete) {
            store.prune(vault.id, candidates.map { it.first }.toSet(), checkActive)
        }
        store.setPartial(vault.id, !tree.complete)
        updatePending(vault, rootDir, onProgress)
        store.complete(vault.id)
        store.markInitialized(vault.id)
    }

    private suspend fun updatePending(vault: Vault, rootDir: File, onProgress: suspend (Int, Int) -> Unit) {
        val checkActive = coroutineContext::ensureActive
        val dirty = store.dirty(vault.id)
        for ((index, entry) in dirty.entries.withIndex()) {
            checkActive()
            val id = NoteId(vault.id, entry.key)
            try {
                updateNote(id, vault, rootDir, expected = null, checkActive = checkActive)
                store.clearDirty(id, entry.value)
            } catch (_: SemanticIndexIncompleteException) {
                store.mark(vault.id, listOf(id.path))
            }
            onProgress(index + 1, dirty.size)
        }
    }

    private suspend fun updateNote(
        id: NoteId,
        vault: Vault,
        rootDir: File,
        expected: FileFingerprint?,
        checkActive: () -> Unit,
    ) {
        when (val outcome = readNote(id, vault, rootDir, expected)) {
            ReadOutcome.Missing -> {
                if (!SemanticVaultTarget(vault).matches(vaults.currentVault.first())) {
                    throw SemanticVaultChangedException()
                }
                store.remove(id)
                store.markSkipped(id, false)
            }
            ReadOutcome.Unreadable -> {
                store.remove(id)
                store.markSkipped(id, File(rootDir, id.path.relativePath).exists())
            }
            ReadOutcome.Changed -> throw SemanticIndexIncompleteException()
            is ReadOutcome.Loaded -> {
                val note = outcome.note
                if (!store.current(id, note.revision)) {
                    val chunks = semanticChunks(note.content, checkActive)
                    val title = id.path.relativePath.substringAfterLast('/').removeMarkdownSuffix().cappedForModel(128)
                    fun prompt(chunk: SemanticChunk): String {
                        val text = note.content.substring(chunk.start, chunk.end)
                        return if (chunk.section.isEmpty()) text else "${chunk.section}\n$text"
                    }
                    val hasher = MessageDigest.getInstance("SHA-256")
                    store.replace(
                        id = id,
                        revision = note.revision,
                        fingerprint = note.fingerprint,
                        chunks = chunks,
                        key = { chunk ->
                            val input = EmbeddingGemma.documentInput(prompt(chunk), title)
                            hasher.digest(input.toByteArray(Charsets.UTF_8)).toHex()
                        },
                        vector = { chunk, _ ->
                            withModel { embedder ->
                                embedder.document(prompt(chunk), title)
                            }
                        },
                        checkActive = checkActive,
                        verify = {
                            checkActive()
                            val latest = readNote(id, vault, rootDir)
                            if (latest !is ReadOutcome.Loaded || latest.note.revision != note.revision) {
                                throw SemanticIndexIncompleteException()
                            }
                        },
                    )
                }
                store.markSkipped(id, false)
            }
        }
    }

    override suspend fun search(
        query: String,
        candidates: List<NoteEntry>,
        limit: Int,
    ): List<SemanticResult> =
        withContext(Dispatchers.IO) {
            if (candidates.isEmpty()) return@withContext emptyList()
            val effectiveLimit = limit.coerceIn(1, SemanticSearchPort.MAX_RESULTS)
            val vault = vaults.requireCurrentVault()
            if (!store.hasDocuments(vault.id)) throw SemanticIndexMissingException()
            val ids = candidates.asSequence().map { it.id }.filter { it.vaultId == vault.id }.toSet()
            if (ids.isEmpty()) return@withContext emptyList()
            val queryVector = withModel(releaseWhenIdle = true) { embedder ->
                embedder.query(query.cappedForModel(1024))
            }
            check(queryVector.size == EmbeddingGemma.DIMENSIONS && queryVector.all { it.isFinite() })

            val checkActive = coroutineContext::ensureActive
            val stale = mutableListOf<NoteId>()
            val rootDir = File(vault.rootPath).canonicalFile
            val remainingIds = ids.toMutableSet()
            val results = ArrayList<SemanticResult>(effectiveLimit)
            var checkedMissing = false

            while (results.size < effectiveLimit && remainingIds.isNotEmpty()) {
                checkActive()
                val needed = effectiveLimit - results.size
                val rankLimit = minOf(remainingIds.size, maxOf(needed * 2, needed + OVERFETCH_BUFFER))
                val ranked = store.rank(
                    vaultId = vault.id,
                    query = queryVector,
                    ids = remainingIds,
                    limit = rankLimit,
                    checkActive = checkActive,
                )
                if (!checkedMissing) {
                    checkedMissing = true
                    if (store.initialized(vault.id)) {
                        stale += store.missing(vault.id, ids, checkActive).filterNot(store::isSkipped)
                    }
                }
                if (ranked.isEmpty()) break
                for (passage in ranked) {
                    if (results.size == effectiveLimit) break
                    checkActive()
                    remainingIds.remove(passage.id)
                    val note = (readNote(passage.id, vault, rootDir) as? ReadOutcome.Loaded)?.note ?: continue
                    if (!passage.anchor.matches(note.revision, note.content)) {
                        stale += passage.id
                        continue
                    }
                    results.add(
                        SemanticResult(
                            id = passage.id,
                            anchor = passage.anchor,
                            section = passage.section,
                            excerpt = note.content.substring(passage.anchor.start, passage.anchor.end),
                            similarity = passage.score,
                        ),
                    )
                }
                if (ranked.size < rankLimit) break
            }
            if (!SemanticVaultTarget(vault).matches(vaults.currentVault.first())) return@withContext emptyList()
            if (stale.isNotEmpty()) {
                store.mark(vault.id, stale.map { it.path }, replaceTicket = false)
                work.enqueueUpdates(vault)
            }
            results
        }

    private suspend fun <T> withModel(releaseWhenIdle: Boolean = false, block: suspend (SemanticEmbedder) -> T): T =
        session.use(
            LocalModelSession.Model.Embedding,
            if (releaseWhenIdle) 15_000 else null,
            ::closeModel,
            waitForGeneration = !releaseWhenIdle,
        ) {
            val active = model ?: embedderFactory().also { model = it }
            coroutineContext.ensureActive()
            block(active)
        }

    private suspend fun readNote(
        id: NoteId,
        vault: Vault,
        rootDir: File,
        expected: FileFingerprint? = null,
    ): ReadOutcome {
        val file = File(rootDir, id.path.relativePath)
        if (!file.isInside(rootDir)) {
            return ReadOutcome.Missing
        }
        val fingerprint = expected ?: file.fingerprint()
        return when (val read = files.readStable(vault, id.path, fingerprint)) {
            is StableRead.Read -> {
                val revision = NoteRevision.of(read.text.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
                ReadOutcome.Loaded(LoadedNote(read.text, revision, read.fingerprint))
            }
            StableRead.Missing -> ReadOutcome.Missing
            StableRead.Changed -> ReadOutcome.Changed
            StableRead.Unreadable -> ReadOutcome.Unreadable
        }
    }

    private suspend fun openEmbeddingModel(): SemanticEmbedder {
        val modelFile = modelFiles.open(EmbeddingModelCatalog.MODEL) ?: throw SemanticModelMissingException()
        return EmbeddingGemmaAdapter(EmbeddingGemma(context, modelFile))
    }

    private class EmbeddingGemmaAdapter(private val delegate: EmbeddingGemma) : SemanticEmbedder {
        override suspend fun document(text: String, title: String): FloatArray = delegate.document(text, title)
        override suspend fun query(text: String): FloatArray = delegate.query(text)
        override fun close() = delegate.close()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private data class LoadedNote(
        val content: String,
        val revision: NoteRevision.Known,
        val fingerprint: FileFingerprint,
    )

    private sealed interface ReadOutcome {
        data class Loaded(val note: LoadedNote) : ReadOutcome
        data object Missing : ReadOutcome
        data object Changed : ReadOutcome
        data object Unreadable : ReadOutcome
    }

    private companion object {
        const val OVERFETCH_BUFFER = 8
    }
}
