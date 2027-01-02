package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingRuntime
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
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.search.domain.SemanticChunk
import com.example.looma.feature.search.domain.SemanticResult
import com.example.looma.feature.search.domain.cappedForModel
import com.example.looma.feature.search.domain.semanticChunks
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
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

typealias SemanticEmbedder = EmbeddingRuntime

data class VectorSpaceKey(
    val modelId: String,
    val dimensions: Int,
) {
    fun fileKey(): String {
        val normalizedModel = modelId.trim()
        val safeDimensions = dimensions.coerceAtLeast(1)
        val safePrefix = normalizedModel
            .lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "_")
            .trim('_', '.', '-')
            .take(32)
            .ifEmpty { "model" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$normalizedModel|$safeDimensions".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            .take(16)
        return "$safePrefix-d$safeDimensions-$digest"
    }
}

class SemanticSearchRepository(
    appPaths: AppPaths,
    private val vaults: VaultProvider,
    private val noteIndex: NoteIndex,
    private val files: NoteFiles,
    private val session: LocalModelSession,
    scope: CoroutineScope,
    workFactory: (ModelFileDownloader, PassageVectorStore) -> SemanticWorkPort,
    embedderFactory: suspend (ModelFileDownloader) -> EmbeddingRuntime,
    modelAvailable: (ModelFileDownloader) -> Boolean = { it.exists(EmbeddingModelCatalog.MODEL) },
    private val vectorSpaceId: () -> String = { EmbeddingModelCatalog.VECTOR_SPACE_ID },
    private val recoverFromDimensionMismatch: Boolean = false,
) : SemanticSearchPort, Closeable {
    private val directory = File(appPaths.noBackupSubdirPath("semantic-search"))
    private val modelFiles = ModelFileDownloader(directory)
    private val storeLock = ReentrantLock()
    private var currentSpaceId: String = resolveSpaceId()
    private var currentStore: PassageVectorStore = openStoreForSpace(currentSpaceId)

    val store: PassageVectorStore
        get() = activeStore()

    private val work: SemanticWorkPort = workFactory(modelFiles, currentStore)
    private val indexMutex = Mutex()
    private var model: SemanticEmbedder? = null
    var modelAvailable: () -> Boolean = { modelAvailable(modelFiles) }
    var embedderFactory: suspend () -> SemanticEmbedder = { embedderFactory(modelFiles) }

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
                    evictCache()
                }
                lastVaultId = nextId
                if (vault != null) {
                    resumePendingUpdatesIfNeeded(vault)
                }
            }
        }
    }

    override fun close() {
        closeModel()
        val closing = storeLock.withLock { currentStore }
        closing.close()
    }

    fun evictCache() {
        val active = storeLock.withLock { currentStore }
        active.evictCache()
    }

    suspend fun notifyModelChanged() {
        withContext(Dispatchers.IO) { activeStore() }
        releaseModel()
        work.notifyModelChanged()
        vaults.currentVault.first()?.let { resumePendingUpdatesIfNeeded(it) }
    }

    private fun resolveSpaceId(): String =
        vectorSpaceId().trim().ifEmpty { EmbeddingModelCatalog.VECTOR_SPACE_ID }

    private fun openStoreForSpace(spaceId: String): PassageVectorStore =
        PassageVectorStore(directory.resolve("passages-$spaceId.db"))

    private fun activeStore(): PassageVectorStore {
        val targetSpaceId = resolveSpaceId()
        val (active, previous) = storeLock.withLock {
            if (currentSpaceId == targetSpaceId) {
                currentStore to null
            } else {
                val old = currentStore
                val next = openStoreForSpace(targetSpaceId)
                currentSpaceId = targetSpaceId
                currentStore = next
                next to old
            }
        }
        if (previous != null) {
            runCatching { previous.close() }
        }
        return active
    }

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

    suspend fun enqueuePendingUpdates(vault: Vault) {
        resumePendingUpdatesIfNeeded(vault)
    }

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

    private suspend fun resumePendingUpdatesIfNeeded(vault: Vault) {
        if (!supported) return
        val shouldEnqueue = withContext(Dispatchers.IO) {
            val activeStore = activeStore()
            activeStore.enabled(vault.id) && activeStore.hasPending(vault.id)
        }
        if (!shouldEnqueue) return
        if (!modelAvailable()) return
        work.enqueueUpdates(vault)
    }

    private suspend fun onIndexUpdated(change: IndexChange.Updated) {
        if (!supported) return
        val paths = (change.removed + change.upserts.map { it.id.path }).distinct()
        if (paths.isEmpty()) return
        val shouldEnqueue = withContext(Dispatchers.IO) {
            val activeStore = activeStore()
            if (!activeStore.enabled(change.vault.id)) return@withContext false
            activeStore.mark(change.vault.id, paths)
            activeStore.hasPending(change.vault.id)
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
                    val activeStore = activeStore()
                    try {
                        if (incremental && activeStore.initialized(vault.id)) {
                            updatePending(activeStore, vault, rootDir, onProgress)
                        } else {
                            rebuildIndex(activeStore, vault, rootDir, onProgress)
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

    private suspend fun rebuildIndex(
        activeStore: PassageVectorStore,
        vault: Vault,
        rootDir: File,
        onProgress: suspend (Int, Int) -> Unit,
    ) {
        if (!modelAvailable()) throw SemanticModelMissingException()
        val tree = files.scan(vault)
        val candidates = tree.notes.entries.map { (path, fingerprint) -> NoteId(vault.id, path) to fingerprint }
        val existingFingerprints = activeStore.fingerprints(vault.id)
        val skippedPaths = activeStore.skippedPaths(vault.id)
        val checkActive = coroutineContext::ensureActive
        onProgress(0, candidates.size)
        for ((index, entry) in candidates.withIndex()) {
            checkActive()
            val (id, fingerprint) = entry
            if (existingFingerprints[id.path] != fingerprint || id.path in skippedPaths) {
                try {
                    updateNote(activeStore, id, vault, rootDir, fingerprint, checkActive)
                } catch (_: SemanticIndexIncompleteException) {
                    activeStore.mark(vault.id, listOf(id.path))
                }
            }
            onProgress(index + 1, candidates.size)
        }
        if (!SemanticVaultTarget(vault).matches(vaults.currentVault.first())) throw SemanticVaultChangedException()
        checkActive()
        if (tree.complete) {
            activeStore.prune(vault.id, candidates.map { it.first }.toSet(), checkActive)
        }
        activeStore.setPartial(vault.id, !tree.complete)
        updatePending(activeStore, vault, rootDir, onProgress)
        activeStore.complete(vault.id)
        activeStore.markInitialized(vault.id)
    }

    private suspend fun updatePending(
        activeStore: PassageVectorStore,
        vault: Vault,
        rootDir: File,
        onProgress: suspend (Int, Int) -> Unit,
    ) {
        val checkActive = coroutineContext::ensureActive
        val dirty = activeStore.dirty(vault.id)
        for ((index, entry) in dirty.entries.withIndex()) {
            checkActive()
            val id = NoteId(vault.id, entry.key)
            try {
                updateNote(activeStore, id, vault, rootDir, expected = null, checkActive = checkActive)
                activeStore.clearDirty(id, entry.value)
            } catch (_: SemanticIndexIncompleteException) {
                activeStore.mark(vault.id, listOf(id.path))
            }
            onProgress(index + 1, dirty.size)
        }
    }

    private suspend fun updateNote(
        activeStore: PassageVectorStore,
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
                activeStore.remove(id)
                activeStore.markSkipped(id, false)
            }
            ReadOutcome.Unreadable -> {
                activeStore.remove(id)
                activeStore.markSkipped(id, File(rootDir, id.path.relativePath).exists())
            }
            ReadOutcome.Changed -> throw SemanticIndexIncompleteException()
            is ReadOutcome.Loaded -> {
                val note = outcome.note
                if (!activeStore.current(id, note.revision)) {
                    val chunks = semanticChunks(note.content, checkActive)
                    val title = id.path.relativePath.substringAfterLast('/').removeMarkdownSuffix().cappedForModel(128)
                    fun prompt(chunk: SemanticChunk): String {
                        val text = note.content.substring(chunk.start, chunk.end)
                        return if (chunk.section.isEmpty()) text else "${chunk.section}\n$text"
                    }
                    val hasher = MessageDigest.getInstance("SHA-256")
                    val dimensions = if (chunks.isEmpty()) {
                        EmbeddingRuntime.DIMENSIONS
                    } else {
                        withModel { it.dimensions }
                    }
                    activeStore.replace(
                        id = id,
                        revision = note.revision,
                        fingerprint = note.fingerprint,
                        chunks = chunks,
                        key = { chunk ->
                            val input = EmbeddingRuntime.documentInput(prompt(chunk), title)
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
                        dimensions = dimensions,
                    )
                }
                activeStore.markSkipped(id, false)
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
            val activeStore = activeStore()
            if (!activeStore.hasDocuments(vault.id)) throw SemanticIndexMissingException()
            val ids = candidates.asSequence().map { it.id }.filter { it.vaultId == vault.id }.toSet()
            if (ids.isEmpty()) return@withContext emptyList()
            val (queryVector, expectedDimensions) = withModel(releaseWhenIdle = true) { embedder ->
                embedder.query(query.cappedForModel(1024)) to embedder.dimensions
            }
            check(expectedDimensions > 0 && queryVector.size == expectedDimensions && queryVector.all { it.isFinite() })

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
                val ranked = try {
                    activeStore.rank(
                        vaultId = vault.id,
                        query = queryVector,
                        ids = remainingIds,
                        limit = rankLimit,
                        checkActive = checkActive,
                    )
                } catch (e: VectorDimensionMismatchException) {
                    if (!recoverFromDimensionMismatch) throw e
                    activeStore.clearVault(vault.id)
                    if (supported && modelAvailable()) {
                        try {
                            work.enqueueIndex()
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                        }
                    }
                    throw SemanticIndexMissingException()
                }
                if (!checkedMissing) {
                    checkedMissing = true
                    if (activeStore.initialized(vault.id)) {
                        val missing = activeStore.missing(vault.id, ids, checkActive)
                        if (missing.isNotEmpty()) {
                            val skippedPaths = activeStore.skippedPaths(vault.id)
                            missing.filterTo(stale) { it.path !in skippedPaths }
                        }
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
                activeStore.mark(vault.id, stale.map { it.path }, replaceTicket = false)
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
