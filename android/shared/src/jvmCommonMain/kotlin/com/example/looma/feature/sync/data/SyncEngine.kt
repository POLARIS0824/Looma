package com.example.looma.feature.sync.data

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.ExternalTrashResult
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.s3.S3Client
import com.example.looma.core.s3.S3EndpointConfig
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.core.s3.S3PutCondition
import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.core.vault.VaultWriteCoordinator
import com.example.looma.feature.sync.domain.LocalFileSnapshot
import com.example.looma.feature.sync.domain.RemoteObjectSnapshot
import com.example.looma.feature.sync.domain.RemotePrefix
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.example.looma.feature.sync.domain.SyncBaseline
import com.example.looma.feature.sync.domain.SyncFileFilter
import com.example.looma.feature.sync.domain.SyncPhase
import com.example.looma.feature.sync.domain.SyncPlan
import com.example.looma.feature.sync.domain.SyncPlanItem
import com.example.looma.feature.sync.domain.SyncPlanner
import com.example.looma.feature.sync.domain.SyncRelativePath
import com.example.looma.feature.sync.domain.SyncRunOutcome
import com.example.looma.feature.sync.domain.SyncSkipReason
import com.example.looma.feature.sync.domain.SyncSkippedItem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SyncPreview(
    val vaultId: VaultId,
    val targetKey: String,
    val plan: SyncPlan,
)

data class SyncRunSummary(
    val outcome: SyncRunOutcome,
    val uploaded: Int,
    val downloaded: Int,
    val deletedLocal: Int,
    val deletedRemote: Int,
    val conflicts: Int,
    val failed: Int,
    val skipped: Int,
    val mutatedLocal: Boolean,
    val errorMessage: String?,
)

class SyncStalledRelocationException(
    val stalled: StalledRelocation,
) : IOException("Stalled relocation prevents sync: ${stalled.journalId}")

class SyncNotConfiguredException : IOException("Vault sync is not configured")

fun S3SyncConfig.toEndpointConfig(): S3EndpointConfig = S3EndpointConfig(
    endpoint = endpoint,
    region = region,
    bucket = bucket,
    accessKey = accessKey,
    secretKey = secretKey,
    pathStyle = pathStyle,
)

fun S3EndpointConfig.targetKey(prefix: RemotePrefix): String {
    val normalizedEndpoint = runCatching {
        val parsed = S3RequestSigner.parseEndpoint(endpoint)
        val portPart = if (parsed.effectivePort > 0) ":${parsed.effectivePort}" else ""
        "${parsed.scheme.lowercase(Locale.ROOT)}://${parsed.host.lowercase(Locale.ROOT)}$portPart${parsed.basePath}"
    }.getOrElse {
        endpoint.trim().trimEnd('/').lowercase(Locale.ROOT)
    }
    val canonical = "$normalizedEndpoint\n${bucket.trim()}\n${prefix.value}"
    return S3RequestSigner.sha256Hex(canonical.toByteArray(Charsets.UTF_8))
}

interface SyncNoteAccess {
    suspend fun prepareForSync(vault: Vault): StalledRelocation?

    suspend fun trashNoteIfUnchanged(
        vault: Vault,
        path: NotePath,
        expectedLocalSha256: String,
    ): LocalDeleteResult

    suspend fun applyExternalChanges(
        vault: Vault,
        changedNotes: List<NotePath>,
        removedNotes: List<NotePath>,
        attachmentsChanged: Boolean,
    )
}

class NoteStoreSyncAccess(
    private val notes: NoteStore,
) : SyncNoteAccess {
    override suspend fun prepareForSync(vault: Vault): StalledRelocation? =
        notes.recoverPending(vault, retryStalled = true)

    override suspend fun trashNoteIfUnchanged(
        vault: Vault,
        path: NotePath,
        expectedLocalSha256: String,
    ): LocalDeleteResult {
        val outcome = notes.trashIf(vault, path, notifyIndex = false) { file ->
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile) return@trashIf false
            val digests = SyncLocalStore.computeFileSha256(file) {}
            digests.sha256.equals(expectedLocalSha256, ignoreCase = true)
        }
        return when (outcome) {
            ExternalTrashResult.Trashed -> LocalDeleteResult.Deleted
            ExternalTrashResult.Missing -> LocalDeleteResult.AlreadyDeleted
            ExternalTrashResult.Skipped -> LocalDeleteResult.LocalModifiedAbort
        }
    }

    override suspend fun applyExternalChanges(
        vault: Vault,
        changedNotes: List<NotePath>,
        removedNotes: List<NotePath>,
        attachmentsChanged: Boolean,
    ) {
        notes.applyExternalChanges(
            vault = vault,
            changed = changedNotes,
            removed = removedNotes,
            attachmentsChanged = attachmentsChanged,
        )
    }
}

class SyncEngine(
    private val s3Client: S3Client,
    private val syncStateDao: SyncStateDao,
    private val noteAccess: SyncNoteAccess,
    private val transferConcurrency: Int = DEFAULT_TRANSFER_CONCURRENCY,
) {
    init {
        require(transferConcurrency in 1..MAX_TRANSFER_CONCURRENCY) {
            "transferConcurrency must be in 1..$MAX_TRANSFER_CONCURRENCY"
        }
    }

    private class BaselineWriteBuffer(
        private val vaultId: String,
        private val targetKey: String,
        private val syncStateDao: SyncStateDao,
        private val flushThreshold: Int = BASELINE_FLUSH_THRESHOLD,
    ) {
        private val mutex = Mutex()
        private val pendingUpserts = LinkedHashMap<String, SyncEntryEntity>()
        private val pendingDeletes = LinkedHashSet<String>()

        suspend fun hasPending(): Boolean = mutex.withLock {
            pendingUpserts.isNotEmpty() || pendingDeletes.isNotEmpty()
        }

        suspend fun upsert(entry: SyncEntryEntity) {
            mutex.withLock {
                pendingDeletes.remove(entry.path)
                pendingUpserts[entry.path] = entry
                if (pendingUpserts.size + pendingDeletes.size >= flushThreshold) {
                    flushLocked()
                }
            }
        }

        suspend fun delete(path: String) {
            mutex.withLock {
                pendingUpserts.remove(path)
                pendingDeletes += path
                if (pendingUpserts.size + pendingDeletes.size >= flushThreshold) {
                    flushLocked()
                }
            }
        }

        suspend fun flush() {
            mutex.withLock {
                flushLocked()
            }
        }

        private suspend fun flushLocked() {
            if (pendingUpserts.isEmpty() && pendingDeletes.isEmpty()) return
            val upserts = if (pendingUpserts.isEmpty()) emptyList() else pendingUpserts.values.toList()
            val deletes = if (pendingDeletes.isEmpty()) emptyList() else pendingDeletes.toList()
            syncStateDao.applyBaselineDelta(
                vaultId = vaultId,
                targetKey = targetKey,
                upserts = upserts,
                deletes = deletes,
            )
            pendingUpserts.clear()
            pendingDeletes.clear()
        }
    }

    private data class PlannedSync(
        val targetKey: String,
        val endpointConfig: S3EndpointConfig,
        val prefix: RemotePrefix,
        val root: File,
        val previousState: SyncVaultStateEntity?,
        val plan: SyncPlan,
    )

    suspend fun preview(
        vault: Vault,
        config: S3SyncConfig,
        checkActive: () -> Unit,
    ): SyncPreview = withContext(Dispatchers.IO) {
        val planned = preparePlan(
            vault = vault,
            config = config,
            cleanTemp = false,
            checkActiveSync = {
                coroutineContext.ensureActive()
                checkActive()
            },
            checkActiveBlocking = checkActive,
            onPhase = {},
        )
        SyncPreview(
            vaultId = vault.id,
            targetKey = planned.targetKey,
            plan = planned.plan,
        )
    }

    suspend fun sync(
        vault: Vault,
        config: S3SyncConfig,
        checkVaultStillActive: suspend () -> Unit,
        onProgress: suspend (SyncPhase, Int, Int) -> Unit,
        onLocalMutated: () -> Unit = {},
        formatError: (Throwable) -> String = {
            it.message?.takeIf { msg -> msg.isNotBlank() } ?: it::class.simpleName.orEmpty()
        },
    ): SyncRunSummary = withContext(Dispatchers.IO) {
        val callerContext = coroutineContext
        val planned = preparePlan(
            vault = vault,
            config = config,
            cleanTemp = true,
            checkActiveSync = checkVaultStillActive,
            checkActiveBlocking = { callerContext.ensureActive() },
            onPhase = { phase -> onProgress(phase, 0, 0) },
        )

        val root = planned.root
        val targetKey = planned.targetKey
        val endpointConfig = planned.endpointConfig
        val prefix = planned.prefix
        val plan = planned.plan

        val stateMutex = Mutex()
        var uploaded = 0
        var downloaded = 0
        var deletedLocal = 0
        var deletedRemote = 0
        var conflicts = 0
        var failed = 0
        var consecutiveTransientErrors = 0
        var firstErrorMessage: String? = null
        val changedLocalPaths = LinkedHashSet<SyncRelativePath>()
        val removedLocalPaths = LinkedHashSet<SyncRelativePath>()
        var mutatedNonMarkdown = false
        var mutatedAnyMarkdown = false
        var completedItems = 0
        var aborted = true
        val baselineBuffer = BaselineWriteBuffer(
            vaultId = vault.id.value,
            targetKey = targetKey,
            syncStateDao = syncStateDao,
        )

        suspend fun markLocalChanged(path: SyncRelativePath) {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    if (SyncFileFilter.isMarkdownPath(path)) {
                        removedLocalPaths.remove(path)
                        changedLocalPaths += path
                        mutatedAnyMarkdown = true
                    } else {
                        mutatedNonMarkdown = true
                    }
                }
            }
        }

        suspend fun markLocalRemoved(path: SyncRelativePath, alreadyIndexed: Boolean = false) {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    if (SyncFileFilter.isMarkdownPath(path)) {
                        changedLocalPaths.remove(path)
                        mutatedAnyMarkdown = true
                        if (!alreadyIndexed) {
                            removedLocalPaths += path
                        }
                    } else {
                        mutatedNonMarkdown = true
                    }
                }
            }
        }

        fun recordFailureLocked(message: String) {
            failed++
            if (firstErrorMessage == null) {
                firstErrorMessage = message
            }
        }

        suspend fun recordFailure(message: String) {
            stateMutex.withLock {
                recordFailureLocked(message)
            }
        }

        try {
            val totalItems = plan.items.size
            onProgress(SyncPhase.SYNCING, 0, totalItems)
            val workerCount = minOf(transferConcurrency, totalItems)
            if (workerCount > 0) {
                val nextIndex = AtomicInteger(0)
                coroutineScope {
                    val scope = this
                    repeat(workerCount) {
                        launch {
                            val workerContext = coroutineContext
                            try {
                                while (true) {
                                    val index = nextIndex.getAndIncrement()
                                    if (index >= totalItems) break
                                    val item = plan.items[index]
                                    workerContext.ensureActive()
                                    checkVaultStillActive()
                                    try {
                                        executePlanItem(
                                            item = item,
                                            vault = vault,
                                            root = root,
                                            targetKey = targetKey,
                                            endpointConfig = endpointConfig,
                                            prefix = prefix,
                                            baselineBuffer = baselineBuffer,
                                            checkActive = { workerContext.ensureActive() },
                                            markLocalChanged = ::markLocalChanged,
                                            markLocalRemoved = ::markLocalRemoved,
                                            onUploaded = { stateMutex.withLock { uploaded++ } },
                                            onDownloaded = { stateMutex.withLock { downloaded++ } },
                                            onDeletedLocal = { stateMutex.withLock { deletedLocal++ } },
                                            onDeletedRemote = { stateMutex.withLock { deletedRemote++ } },
                                            onConflict = { stateMutex.withLock { conflicts++ } },
                                            onFailed = ::recordFailure,
                                        )
                                        stateMutex.withLock {
                                            consecutiveTransientErrors = 0
                                            completedItems++
                                            onProgress(SyncPhase.SYNCING, completedItems, totalItems)
                                        }
                                    } catch (t: Throwable) {
                                        if (isFatalError(t)) throw t
                                        if (t is IOException) {
                                            val isTransient = t !is S3Exception || t.kind in TRANSIENT_S3_ERROR_KINDS
                                            stateMutex.withLock {
                                                if (isTransient) {
                                                    consecutiveTransientErrors++
                                                    if (consecutiveTransientErrors >= MAX_CONSECUTIVE_TRANSIENT_ERRORS) {
                                                        throw t
                                                    }
                                                }
                                                recordFailureLocked(formatError(t))
                                                completedItems++
                                                onProgress(SyncPhase.SYNCING, completedItems, totalItems)
                                            }
                                        } else {
                                            throw t
                                        }
                                    }
                                }
                            } catch (e: CancellationException) {
                                if (scope.isActive) {
                                    scope.cancel(e)
                                }
                                throw e
                            }
                        }
                    }
                }
            }

            baselineBuffer.flush()
            aborted = false
        } finally {
            val pendingExternalChanges = changedLocalPaths.isNotEmpty() ||
                removedLocalPaths.isNotEmpty() ||
                mutatedNonMarkdown
            val mutatedLocal = pendingExternalChanges || mutatedAnyMarkdown
            withContext(NonCancellable) {
                val hasPendingBaselines = baselineBuffer.hasPending()
                if (hasPendingBaselines) {
                    runCatching { baselineBuffer.flush() }
                }
                if (mutatedLocal) {
                    val vaultStillMatches = runCatching {
                        checkVaultStillActive()
                        true
                    }.getOrDefault(false)
                    if (vaultStillMatches) {
                        if (pendingExternalChanges) {
                            if (!aborted) {
                                runCatching { onProgress(SyncPhase.UPDATING_INDEX, 0, 0) }
                            }
                            val changedNotes = changedLocalPaths
                                .sortedBy { it.value }
                                .map { NotePath(it.value) }
                            val removedNotes = removedLocalPaths
                                .sortedBy { it.value }
                                .map { NotePath(it.value) }
                            runCatching {
                                noteAccess.applyExternalChanges(
                                    vault = vault,
                                    changedNotes = changedNotes,
                                    removedNotes = removedNotes,
                                    attachmentsChanged = mutatedNonMarkdown,
                                )
                            }
                        }
                        onLocalMutated()
                    }
                }
            }
        }

        val mutatedLocal = changedLocalPaths.isNotEmpty() ||
            removedLocalPaths.isNotEmpty() ||
            mutatedNonMarkdown ||
            mutatedAnyMarkdown
        val anyActionableTransferred = uploaded > 0 || downloaded > 0 || deletedLocal > 0 || deletedRemote > 0 || conflicts > 0
        val hasActionableItems = plan.items.any {
            it !is SyncPlanItem.ClearBaseline &&
                it !is SyncPlanItem.RefreshBaselineStats &&
                it !is SyncPlanItem.AdoptMatched
        }
        val outcome = when {
            failed > 0 && !anyActionableTransferred && hasActionableItems -> SyncRunOutcome.FAILED
            failed > 0 -> SyncRunOutcome.PARTIAL
            conflicts > 0 -> SyncRunOutcome.SUCCEEDED_WITH_CONFLICTS
            else -> SyncRunOutcome.SUCCEEDED
        }
        val previousCompleted = planned.previousState?.hasCompletedInitialSync == true
        syncStateDao.upsertVaultState(
            SyncVaultStateEntity(
                vaultId = vault.id.value,
                targetKey = targetKey,
                hasCompletedInitialSync = previousCompleted || (failed == 0),
                lastSyncAtMillis = System.currentTimeMillis(),
                lastOutcome = outcome.name,
                lastUploaded = uploaded,
                lastDownloaded = downloaded,
                lastDeletedLocal = deletedLocal,
                lastDeletedRemote = deletedRemote,
                lastConflicts = conflicts,
                lastFailed = failed,
                lastSkipped = plan.skipped.size,
                lastErrorMessage = firstErrorMessage,
            ),
        )

        SyncRunSummary(
            outcome = outcome,
            uploaded = uploaded,
            downloaded = downloaded,
            deletedLocal = deletedLocal,
            deletedRemote = deletedRemote,
            conflicts = conflicts,
            failed = failed,
            skipped = plan.skipped.size,
            mutatedLocal = mutatedLocal,
            errorMessage = firstErrorMessage,
        )
    }

    private suspend fun preparePlan(
        vault: Vault,
        config: S3SyncConfig,
        cleanTemp: Boolean,
        checkActiveSync: suspend () -> Unit,
        checkActiveBlocking: () -> Unit,
        onPhase: suspend (SyncPhase) -> Unit,
    ): PlannedSync {
        if (!config.isConfigured) throw SyncNotConfiguredException()
        val prefix = RemotePrefix.normalizeOrNull(config.remotePrefix)
            ?: throw S3Exception(kind = S3ErrorKind.InvalidConfig, message = "Invalid remote prefix")
        val endpointConfig = config.toEndpointConfig()
        val targetKey = endpointConfig.targetKey(prefix)

        checkActiveSync()
        val stalled = noteAccess.prepareForSync(vault)
        if (stalled != null) throw SyncStalledRelocationException(stalled)

        val root = File(vault.rootPath).canonicalFile
        if (cleanTemp) {
            VaultWriteCoordinator.write(vault) {
                SyncLocalStore.cleanStaleTempFiles(root)
            }
        }
        checkActiveSync()

        onPhase(SyncPhase.SCANNING_LOCAL)
        val localScan = SyncLocalStore.scanLocalFiles(root, checkActiveBlocking)
        if (!localScan.complete) {
            throw IOException("Local vault scan did not complete")
        }

        val baselines = syncStateDao.entriesFor(vault.id.value, targetKey).associate { entity ->
            val path = SyncRelativePath(entity.path)
            path to entity.toBaseline()
        }
        val previousState = syncStateDao.getVaultState(vault.id.value, targetKey)
        val isInitialSync = previousState?.hasCompletedInitialSync != true

        checkActiveSync()
        onPhase(SyncPhase.LISTING_REMOTE)
        val rawRemoteObjects = s3Client.listAllObjects(endpointConfig, prefix.value)
        checkActiveSync()

        val remoteObjects = LinkedHashMap<SyncRelativePath, RemoteObjectSnapshot>(rawRemoteObjects.size)
        val remoteSkipped = mutableListOf<SyncSkippedItem>()
        for (summary in rawRemoteObjects) {
            checkActiveBlocking()
            val key = summary.key
            if (!key.startsWith(prefix.value)) continue
            val relativeRaw = key.removePrefix(prefix.value)
            if (relativeRaw.isEmpty() || relativeRaw.endsWith('/')) continue
            if (prefix.isUnderHiddenDirectory(key)) continue
            val relPath = prefix.fromObjectKey(key)
            if (relPath == null) {
                remoteSkipped += SyncSkippedItem(relativeRaw, SyncSkipReason.InvalidPath)
                continue
            }
            if (summary.sizeBytes > SyncFileFilter.MAX_SYNC_FILE_BYTES) {
                remoteSkipped += SyncSkippedItem(relPath.value, SyncSkipReason.FileTooLarge)
                continue
            }
            remoteObjects[relPath] = RemoteObjectSnapshot(
                path = relPath,
                objectKey = key,
                etag = summary.etag,
                sizeBytes = summary.sizeBytes,
                lastModifiedMillis = summary.lastModifiedMillis,
            )
        }

        val hashedLocalFiles = LinkedHashMap<SyncRelativePath, LocalFileSnapshot>(localScan.files.size)
        for ((path, local) in localScan.files) {
            checkActiveBlocking()
            val remote = remoteObjects[path]
            val baseline = baselines[path]
            if (SyncPlanner.needsLocalHash(local, remote, baseline)) {
                val targetFile = SyncLocalStore.resolveSafeTarget(root, path)
                val needsMd5 = remote != null && remote.isPlainMd5Etag && local.sizeBytes == remote.sizeBytes
                hashedLocalFiles[path] = if (needsMd5) {
                    val digests = SyncLocalStore.computeFileDigests(targetFile, checkActiveBlocking)
                    local.copy(
                        sizeBytes = digests.sizeBytes,
                        modifiedAtMillis = digests.modifiedAtMillis,
                        sha256 = digests.sha256,
                        md5 = digests.md5,
                    )
                } else {
                    val digest = SyncLocalStore.computeFileSha256(targetFile, checkActiveBlocking)
                    local.copy(
                        sizeBytes = digest.sizeBytes,
                        modifiedAtMillis = digest.modifiedAtMillis,
                        sha256 = digest.sha256,
                        md5 = null,
                    )
                }
            } else {
                hashedLocalFiles[path] = local
            }
        }

        val extraSkipped = (localScan.skipped + remoteSkipped).sortedBy { it.rawPath }
        val plan = SyncPlanner.plan(
            isInitialSync = isInitialSync,
            localFiles = hashedLocalFiles,
            remoteObjects = remoteObjects,
            baselines = baselines,
            extraSkipped = extraSkipped,
        )

        return PlannedSync(
            targetKey = targetKey,
            endpointConfig = endpointConfig,
            prefix = prefix,
            root = root,
            previousState = previousState,
            plan = plan,
        )
    }

    private suspend fun downloadAndCommit(
        vault: Vault,
        root: File,
        targetKey: String,
        endpointConfig: S3EndpointConfig,
        prefix: RemotePrefix,
        path: SyncRelativePath,
        remote: RemoteObjectSnapshot,
        baselineBuffer: BaselineWriteBuffer,
        commit: (stagedFile: File, downloadedSha256: String) -> LocalCommitResult,
        markLocalChanged: suspend (SyncRelativePath) -> Unit,
        onDownloaded: suspend () -> Unit,
        onConflict: suspend () -> Unit,
        onConflictUploaded: suspend () -> Unit,
    ) {
        val stagedFile = VaultWriteCoordinator.write(vault) {
            SyncLocalStore.createStagingFile(root)
        }
        try {
            val download = s3Client.downloadToFile(
                config = endpointConfig,
                objectKey = remote.objectKey,
                destinationFile = stagedFile,
                maxBytes = SyncFileFilter.MAX_SYNC_FILE_BYTES,
                expectedEtag = remote.etag,
            )
            val commitResult = VaultWriteCoordinator.write(vault) {
                commit(stagedFile, download.sha256)
            }
            handleCommitResult(
                vault = vault,
                targetKey = targetKey,
                endpointConfig = endpointConfig,
                prefix = prefix,
                path = path,
                remote = remote,
                downloadSha256 = download.sha256,
                downloadEtag = download.etag,
                downloadSizeBytes = download.sizeBytes,
                downloadLastModifiedMillis = download.lastModifiedMillis,
                commitResult = commitResult,
                baselineBuffer = baselineBuffer,
                markLocalChanged = markLocalChanged,
                onDownloaded = onDownloaded,
                onConflict = onConflict,
                onConflictUploaded = onConflictUploaded,
            )
        } finally {
            withContext(NonCancellable) {
                runCatching { Files.deleteIfExists(stagedFile.toPath()) }
            }
        }
    }

    private suspend fun handleCommitResult(
        vault: Vault,
        targetKey: String,
        endpointConfig: S3EndpointConfig,
        prefix: RemotePrefix,
        path: SyncRelativePath,
        remote: RemoteObjectSnapshot,
        downloadSha256: String,
        downloadEtag: String,
        downloadSizeBytes: Long,
        downloadLastModifiedMillis: Long,
        commitResult: LocalCommitResult,
        baselineBuffer: BaselineWriteBuffer,
        markLocalChanged: suspend (SyncRelativePath) -> Unit,
        onDownloaded: suspend () -> Unit,
        onConflict: suspend () -> Unit,
        onConflictUploaded: suspend () -> Unit,
    ) {
        val effectiveEtag = downloadEtag.ifBlank { remote.etag }
        val effectiveRemoteModified = if (downloadLastModifiedMillis > 0L) downloadLastModifiedMillis else remote.lastModifiedMillis
        when (commitResult) {
            is LocalCommitResult.Committed -> {
                markLocalChanged(path)
                onDownloaded()
                if (effectiveEtag.isNotBlank()) {
                    saveBaseline(
                        baselineBuffer = baselineBuffer,
                        vaultId = vault.id,
                        targetKey = targetKey,
                        path = path,
                        localSha256 = downloadSha256,
                        localSizeBytes = commitResult.sizeBytes,
                        localModifiedAtMillis = commitResult.modifiedAtMillis,
                        remoteEtag = effectiveEtag,
                        remoteSizeBytes = downloadSizeBytes,
                        remoteModifiedAtMillis = effectiveRemoteModified,
                    )
                }
            }
            is LocalCommitResult.AlreadyIdentical -> {
                if (effectiveEtag.isNotBlank()) {
                    saveBaseline(
                        baselineBuffer = baselineBuffer,
                        vaultId = vault.id,
                        targetKey = targetKey,
                        path = path,
                        localSha256 = downloadSha256,
                        localSizeBytes = commitResult.sizeBytes,
                        localModifiedAtMillis = commitResult.modifiedAtMillis,
                        remoteEtag = effectiveEtag,
                        remoteSizeBytes = downloadSizeBytes,
                        remoteModifiedAtMillis = effectiveRemoteModified,
                    )
                }
            }
            is LocalCommitResult.CommittedWithConflictCopy -> {
                markLocalChanged(path)
                markLocalChanged(commitResult.conflictPath)
                onDownloaded()
                onConflict()
                if (effectiveEtag.isNotBlank()) {
                    saveBaseline(
                        baselineBuffer = baselineBuffer,
                        vaultId = vault.id,
                        targetKey = targetKey,
                        path = path,
                        localSha256 = downloadSha256,
                        localSizeBytes = commitResult.sizeBytes,
                        localModifiedAtMillis = commitResult.modifiedAtMillis,
                        remoteEtag = effectiveEtag,
                        remoteSizeBytes = downloadSizeBytes,
                        remoteModifiedAtMillis = effectiveRemoteModified,
                    )
                }
                if (bestEffortUploadConflictCopy(
                        vaultId = vault.id,
                        targetKey = targetKey,
                        endpointConfig = endpointConfig,
                        prefix = prefix,
                        conflictPath = commitResult.conflictPath,
                        conflictFile = commitResult.conflictFile,
                        baselineBuffer = baselineBuffer,
                    )
                ) {
                    onConflictUploaded()
                }
            }
        }
    }

    private suspend fun bestEffortUploadConflictCopy(
        vaultId: VaultId,
        targetKey: String,
        endpointConfig: S3EndpointConfig,
        prefix: RemotePrefix,
        conflictPath: SyncRelativePath,
        conflictFile: File,
        baselineBuffer: BaselineWriteBuffer,
    ): Boolean {
        val callerContext = coroutineContext
        return try {
            val digest = SyncLocalStore.computeFileSha256(conflictFile) { callerContext.ensureActive() }
            if (digest.sizeBytes > SyncFileFilter.MAX_SYNC_FILE_BYTES) return false
            val putResult = s3Client.uploadFile(
                config = endpointConfig,
                objectKey = prefix.toObjectKey(conflictPath),
                file = conflictFile,
                contentType = SyncFileFilter.inferContentType(conflictPath),
                maxBytes = SyncFileFilter.MAX_SYNC_FILE_BYTES,
                condition = S3PutCondition.IfNotExists,
                mtimeMillis = digest.modifiedAtMillis,
                precomputedSha256 = digest.sha256,
                expectedSizeBytes = digest.sizeBytes,
            )
            val changedDuringUpload = !conflictFile.isFile ||
                conflictFile.length() != digest.sizeBytes ||
                conflictFile.lastModified() != digest.modifiedAtMillis ||
                putResult.sizeBytes != digest.sizeBytes ||
                !putResult.sha256.equals(digest.sha256, ignoreCase = true)
            val persistedModified = if (changedDuringUpload) 0L else digest.modifiedAtMillis
            if (putResult.etag.isNotBlank()) {
                saveBaseline(
                    baselineBuffer = baselineBuffer,
                    vaultId = vaultId,
                    targetKey = targetKey,
                    path = conflictPath,
                    localSha256 = putResult.sha256,
                    localSizeBytes = putResult.sizeBytes,
                    localModifiedAtMillis = persistedModified,
                    remoteEtag = putResult.etag,
                    remoteSizeBytes = putResult.sizeBytes,
                    remoteModifiedAtMillis = System.currentTimeMillis(),
                )
            }
            true
        } catch (t: Throwable) {
            if (isFatalError(t)) throw t
            false
        }
    }

    private suspend fun saveBaseline(
        baselineBuffer: BaselineWriteBuffer,
        vaultId: VaultId,
        targetKey: String,
        path: SyncRelativePath,
        localSha256: String,
        localSizeBytes: Long,
        localModifiedAtMillis: Long,
        remoteEtag: String,
        remoteSizeBytes: Long,
        remoteModifiedAtMillis: Long,
    ) {
        baselineBuffer.upsert(
            SyncEntryEntity(
                vaultId = vaultId.value,
                targetKey = targetKey,
                path = path.value,
                localSha256 = localSha256,
                localSizeBytes = localSizeBytes,
                localModifiedAtMillis = localModifiedAtMillis,
                remoteEtag = remoteEtag,
                remoteSizeBytes = remoteSizeBytes,
                remoteModifiedAtMillis = remoteModifiedAtMillis,
                syncedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private fun SyncEntryEntity.toBaseline(): SyncBaseline = SyncBaseline(
        path = SyncRelativePath(path),
        localSha256 = localSha256,
        localSizeBytes = localSizeBytes,
        localModifiedAtMillis = localModifiedAtMillis,
        remoteEtag = remoteEtag,
        remoteSizeBytes = remoteSizeBytes,
        remoteModifiedAtMillis = remoteModifiedAtMillis,
        syncedAtMillis = syncedAtMillis,
    )

    private suspend fun executePlanItem(
        item: SyncPlanItem,
        vault: Vault,
        root: File,
        targetKey: String,
        endpointConfig: S3EndpointConfig,
        prefix: RemotePrefix,
        baselineBuffer: BaselineWriteBuffer,
        checkActive: () -> Unit,
        markLocalChanged: suspend (SyncRelativePath) -> Unit,
        markLocalRemoved: suspend (SyncRelativePath, Boolean) -> Unit,
        onUploaded: suspend () -> Unit,
        onDownloaded: suspend () -> Unit,
        onDeletedLocal: suspend () -> Unit,
        onDeletedRemote: suspend () -> Unit,
        onConflict: suspend () -> Unit,
        onFailed: suspend (String) -> Unit,
    ) {
        when (item) {
            is SyncPlanItem.ClearBaseline -> {
                baselineBuffer.delete(item.path.value)
            }
            is SyncPlanItem.RefreshBaselineStats -> {
                val sha256 = item.local.sha256 ?: item.baseline.localSha256
                saveBaseline(
                    baselineBuffer = baselineBuffer,
                    vaultId = vault.id,
                    targetKey = targetKey,
                    path = item.path,
                    localSha256 = sha256,
                    localSizeBytes = item.local.sizeBytes,
                    localModifiedAtMillis = item.local.modifiedAtMillis,
                    remoteEtag = item.baseline.remoteEtag,
                    remoteSizeBytes = item.baseline.remoteSizeBytes,
                    remoteModifiedAtMillis = item.baseline.remoteModifiedAtMillis,
                )
            }
            is SyncPlanItem.AdoptMatched -> {
                val sha256 = item.local.sha256 ?: SyncLocalStore.computeFileSha256(
                    SyncLocalStore.resolveSafeTarget(root, item.path),
                ) { checkActive() }.sha256
                saveBaseline(
                    baselineBuffer = baselineBuffer,
                    vaultId = vault.id,
                    targetKey = targetKey,
                    path = item.path,
                    localSha256 = sha256,
                    localSizeBytes = item.local.sizeBytes,
                    localModifiedAtMillis = item.local.modifiedAtMillis,
                    remoteEtag = item.remote.etag,
                    remoteSizeBytes = item.remote.sizeBytes,
                    remoteModifiedAtMillis = item.remote.lastModifiedMillis,
                )
            }
            is SyncPlanItem.UploadNew, is SyncPlanItem.UploadUpdate -> {
                val localFile = SyncLocalStore.resolveSafeTarget(root, item.path)
                val plannedSizeBytes: Long
                val plannedModifiedAtMillis: Long?
                val plannedSha256: String?
                val condition: S3PutCondition
                when (item) {
                    is SyncPlanItem.UploadNew -> {
                        plannedSizeBytes = item.sizeBytes
                        plannedModifiedAtMillis = item.modifiedAtMillis
                        plannedSha256 = item.sha256
                        condition = S3PutCondition.IfNotExists
                    }
                    is SyncPlanItem.UploadUpdate -> {
                        plannedSizeBytes = item.sizeBytes
                        plannedModifiedAtMillis = item.modifiedAtMillis
                        plannedSha256 = item.sha256
                        condition = S3PutCondition.IfMatch(item.expectedRemoteEtag)
                    }
                }
                if (Files.isSymbolicLink(localFile.toPath()) || !localFile.isFile) {
                    throw IOException("Not a regular file: ${localFile.name}")
                }
                val beforeDigest = if (
                    plannedSha256 != null &&
                    plannedModifiedAtMillis != null &&
                    localFile.length() == plannedSizeBytes &&
                    localFile.lastModified() == plannedModifiedAtMillis
                ) {
                    FileSha256(
                        sha256 = plannedSha256,
                        sizeBytes = plannedSizeBytes,
                        modifiedAtMillis = plannedModifiedAtMillis,
                    )
                } else {
                    SyncLocalStore.computeFileSha256(localFile) { checkActive() }
                }
                if (beforeDigest.sizeBytes > SyncFileFilter.MAX_SYNC_FILE_BYTES) {
                    throw S3Exception(
                        kind = S3ErrorKind.FileTooLarge,
                        message = "File exceeds max sync size (${SyncFileFilter.MAX_SYNC_FILE_BYTES} bytes)",
                    )
                }
                val putResult = s3Client.uploadFile(
                    config = endpointConfig,
                    objectKey = prefix.toObjectKey(item.path),
                    file = localFile,
                    contentType = SyncFileFilter.inferContentType(item.path),
                    maxBytes = SyncFileFilter.MAX_SYNC_FILE_BYTES,
                    condition = condition,
                    mtimeMillis = beforeDigest.modifiedAtMillis,
                    precomputedSha256 = beforeDigest.sha256,
                    expectedSizeBytes = beforeDigest.sizeBytes,
                )
                val changedDuringUpload = !localFile.isFile ||
                    localFile.length() != beforeDigest.sizeBytes ||
                    localFile.lastModified() != beforeDigest.modifiedAtMillis ||
                    putResult.sizeBytes != beforeDigest.sizeBytes ||
                    !putResult.sha256.equals(beforeDigest.sha256, ignoreCase = true)
                val persistedModified = if (changedDuringUpload) 0L else beforeDigest.modifiedAtMillis
                onUploaded()
                if (putResult.etag.isNotBlank()) {
                    saveBaseline(
                        baselineBuffer = baselineBuffer,
                        vaultId = vault.id,
                        targetKey = targetKey,
                        path = item.path,
                        localSha256 = putResult.sha256,
                        localSizeBytes = putResult.sizeBytes,
                        localModifiedAtMillis = persistedModified,
                        remoteEtag = putResult.etag,
                        remoteSizeBytes = putResult.sizeBytes,
                        remoteModifiedAtMillis = System.currentTimeMillis(),
                    )
                }
            }
            is SyncPlanItem.DownloadNew -> {
                downloadAndCommit(
                    vault = vault,
                    root = root,
                    targetKey = targetKey,
                    endpointConfig = endpointConfig,
                    prefix = prefix,
                    path = item.path,
                    remote = item.remote,
                    baselineBuffer = baselineBuffer,
                    commit = { stagedFile, downloadedSha256 ->
                        SyncLocalStore.commitDownloadedNew(
                            root = root,
                            path = item.path,
                            stagedFile = stagedFile,
                            downloadedSha256 = downloadedSha256,
                        )
                    },
                    markLocalChanged = markLocalChanged,
                    onDownloaded = onDownloaded,
                    onConflict = onConflict,
                    onConflictUploaded = onUploaded,
                )
            }
            is SyncPlanItem.DownloadUpdate -> {
                downloadAndCommit(
                    vault = vault,
                    root = root,
                    targetKey = targetKey,
                    endpointConfig = endpointConfig,
                    prefix = prefix,
                    path = item.path,
                    remote = item.remote,
                    baselineBuffer = baselineBuffer,
                    commit = { stagedFile, downloadedSha256 ->
                        SyncLocalStore.commitDownloadedUpdate(
                            root = root,
                            path = item.path,
                            stagedFile = stagedFile,
                            downloadedSha256 = downloadedSha256,
                            expectedLocalSha256 = item.expectedLocalSha256,
                        )
                    },
                    markLocalChanged = markLocalChanged,
                    onDownloaded = onDownloaded,
                    onConflict = onConflict,
                    onConflictUploaded = onUploaded,
                )
            }
            is SyncPlanItem.ResolveConflict -> {
                downloadAndCommit(
                    vault = vault,
                    root = root,
                    targetKey = targetKey,
                    endpointConfig = endpointConfig,
                    prefix = prefix,
                    path = item.path,
                    remote = item.remote,
                    baselineBuffer = baselineBuffer,
                    commit = { stagedFile, downloadedSha256 ->
                        SyncLocalStore.commitConflictResolution(
                            root = root,
                            path = item.path,
                            stagedRemoteFile = stagedFile,
                            downloadedSha256 = downloadedSha256,
                        )
                    },
                    markLocalChanged = markLocalChanged,
                    onDownloaded = onDownloaded,
                    onConflict = onConflict,
                    onConflictUploaded = onUploaded,
                )
            }
            is SyncPlanItem.DeleteLocal -> {
                val isMarkdown = SyncFileFilter.isMarkdownPath(item.path)
                val deleteResult = if (isMarkdown) {
                    noteAccess.trashNoteIfUnchanged(
                        vault = vault,
                        path = NotePath(item.path.value),
                        expectedLocalSha256 = item.expectedLocalSha256,
                    ).also { result ->
                        if (result == LocalDeleteResult.Deleted) {
                            VaultWriteCoordinator.write(vault) {
                                SyncLocalStore.pruneEmptyParentsForPath(root, item.path)
                            }
                        }
                    }
                } else {
                    VaultWriteCoordinator.write(vault) {
                        SyncLocalStore.deleteNonMarkdownIfUnchanged(
                            root = root,
                            path = item.path,
                            expectedLocalSha256 = item.expectedLocalSha256,
                        )
                    }
                }
                when (deleteResult) {
                    LocalDeleteResult.Deleted -> {
                        markLocalRemoved(item.path, false)
                        onDeletedLocal()
                        baselineBuffer.delete(item.path.value)
                    }
                    LocalDeleteResult.AlreadyDeleted -> {
                        baselineBuffer.delete(item.path.value)
                    }
                    LocalDeleteResult.LocalModifiedAbort -> {
                        onFailed("Local file modified before delete: ${item.path.value}")
                    }
                }
            }
            is SyncPlanItem.DeleteRemote -> {
                val localTarget = SyncLocalStore.resolveSafeTarget(root, item.path)
                val stillAbsent = !Files.exists(localTarget.toPath(), NOFOLLOW_LINKS)
                if (!stillAbsent) {
                    onFailed("Local file reappeared before remote delete: ${item.path.value}")
                } else {
                    s3Client.deleteObject(
                        config = endpointConfig,
                        objectKey = item.objectKey,
                        expectedEtag = item.expectedRemoteEtag,
                    )
                    onDeletedRemote()
                    baselineBuffer.delete(item.path.value)
                }
            }
        }
    }

    private fun isFatalError(error: Throwable): Boolean = when (error) {
        is CancellationException,
        is SyncVaultChangedException,
        is SyncStalledRelocationException,
        -> true
        is S3Exception -> error.kind == S3ErrorKind.InvalidConfig ||
            error.kind == S3ErrorKind.AuthFailed ||
            error.kind == S3ErrorKind.BucketNotFound ||
            error.kind == S3ErrorKind.ClockSkew
        else -> false
    }

    companion object {
        const val DEFAULT_TRANSFER_CONCURRENCY = 4
        const val MAX_TRANSFER_CONCURRENCY = 5
        const val BASELINE_FLUSH_THRESHOLD = 100
        private const val MAX_CONSECUTIVE_TRANSIENT_ERRORS = 3
        private val TRANSIENT_S3_ERROR_KINDS = setOf(
            S3ErrorKind.Network,
            S3ErrorKind.RateLimited,
            S3ErrorKind.ServerError,
        )
    }
}
