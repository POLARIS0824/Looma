package com.example.looma.feature.agent.data.local

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.example.looma.core.localmodel.AndroidSystemMemoryMonitor
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.localmodel.selectWorkInfo
import com.example.looma.feature.agent.domain.LocalModelEntry
import com.example.looma.feature.agent.domain.LocalModelState
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class InstalledLocalModel(
    val id: String,
    val name: String?,
    val file: File,
    val spec: GenerationModelSpec?,
)

internal class LocalModelRepository(
    private val context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val catalog: GenerationModelCatalog = GenerationModelCatalog(AndroidSystemMemoryMonitor(context)),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val directory by lazy { File(context.noBackupFilesDir, "generation") }
    private val downloader by lazy { ModelFileDownloader(directory) }
    val importedFile: File by lazy { File(directory, IMPORTED_FILE_NAME) }
    private val manager by lazy { WorkManager.getInstance(context) }
    private val version = MutableStateFlow(0)
    private val migrationLock = Any()

    @Volatile
    private var legacyMigrated = false

    val entries: StateFlow<List<LocalModelEntry>> = entriesFlow()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val installed: StateFlow<List<InstalledLocalModel>> = entries
        .map { currentInstalled() }
        .flowOn(ioDispatcher)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun changed() = version.update { it + 1 }

    fun installedById(id: String): InstalledLocalModel? = installed.value.firstOrNull { it.id == id }

    fun fileForId(id: String): File? = when {
        id == IMPORTED_MODEL_ID -> importedFile.takeIf { it.isFile }
        else -> specFor(id)?.let { downloader.file(it.file) }?.takeIf { it.isFile }
    }

    suspend fun download(id: String) {
        val spec = specFor(id) ?: return
        val request = OneTimeWorkRequestBuilder<GenerationModelDownloadWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInputData(workDataOf(GenerationModelDownloadWorker.MODEL_ID to spec.id))
            .build()
        manager.enqueueUniqueWork(workName(spec), ExistingWorkPolicy.KEEP, request).await()
    }

    suspend fun cancelDownload(id: String) {
        val spec = specFor(id) ?: return
        manager.cancelUniqueWork(workName(spec)).await()
    }

    suspend fun delete(id: String): File? {
        val removed = withContext(Dispatchers.IO) {
            if (id == IMPORTED_MODEL_ID) {
                Files.deleteIfExists(importedFile.toPath())
                importedFile
            } else {
                specFor(id)?.let { spec ->
                    downloader.delete(spec.file)
                    downloader.file(spec.file)
                }
            }
        }
        changed()
        return removed
    }

    suspend fun runDownload(specId: String, onProgress: suspend (Int) -> Unit) {
        val spec = checkNotNull(catalog.spec(specId))
        downloader.download(spec.file, onProgress)
        changed()
    }

    fun stagingFile(): File {
        directory.mkdirs()
        return File.createTempFile("import-", ".litertlm", directory)
    }

    private fun specFor(id: String): GenerationModelSpec? = catalog.spec(id.removePrefix(CATALOG_PREFIX))

    private fun ensureLegacyMigrated() {
        if (legacyMigrated) return
        synchronized(migrationLock) {
            if (legacyMigrated) return
            val legacy = File(context.noBackupFilesDir, LEGACY_FILE_NAME)
            if (legacy.isFile && !importedFile.exists()) {
                directory.mkdirs()
                runCatching { Files.move(legacy.toPath(), importedFile.toPath(), StandardCopyOption.ATOMIC_MOVE) }
            }
            legacyMigrated = true
        }
    }

    private fun entriesFlow(): Flow<List<LocalModelEntry>> = flow {
        ensureLegacyMigrated()
        val workFlows = catalog.models.map { spec ->
            manager.getWorkInfosForUniqueWorkFlow(workName(spec)).map { list ->
                spec.id to selectWorkInfo(list) { info -> info.state }
            }
        }
        val works: Flow<Map<String, WorkInfo?>> = if (workFlows.isEmpty()) {
            MutableStateFlow(emptyMap())
        } else {
            combine(workFlows) { pairs -> pairs.toMap() }
        }
        emitAll(combine(works, version) { infos, _ -> currentEntries(infos) })
    }.flowOn(ioDispatcher)

    private fun currentEntries(works: Map<String, WorkInfo?>): List<LocalModelEntry> = buildList {
        if (importedFile.isFile) {
            add(
                LocalModelEntry(
                    id = IMPORTED_MODEL_ID,
                    name = "",
                    sizeBytes = importedFile.length(),
                    description = null,
                    recommended = false,
                    fitsDevice = true,
                    state = LocalModelState.Ready,
                ),
            )
        }
        for (spec in catalog.models) {
            val info = works[spec.id]
            val state = when (info?.state) {
                WorkInfo.State.RUNNING -> LocalModelState.Downloading(
                    info.progress.getInt(GenerationModelDownloadWorker.PROGRESS, 0) / 100f,
                )
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> LocalModelState.Downloading(
                    downloader.partialProgress(spec.file) / 100f,
                )
                else -> when {
                    downloader.exists(spec.file) -> LocalModelState.Ready
                    info?.state == WorkInfo.State.FAILED -> LocalModelState.Failed
                    else -> LocalModelState.NotDownloaded
                }
            }
            val fits = catalog.fitsDevice(spec)
            add(
                LocalModelEntry(
                    id = "$CATALOG_PREFIX${spec.id}",
                    name = spec.name,
                    sizeBytes = spec.bytes,
                    description = spec.localizedDescription(),
                    recommended = spec.recommended && fits,
                    fitsDevice = fits,
                    state = state,
                ),
            )
        }
    }

    private fun currentInstalled(): List<InstalledLocalModel> {
        ensureLegacyMigrated()
        return buildList {
            if (importedFile.isFile) add(InstalledLocalModel(IMPORTED_MODEL_ID, null, importedFile, null))
            for (spec in catalog.models) {
                if (downloader.exists(spec.file)) {
                    add(InstalledLocalModel("$CATALOG_PREFIX${spec.id}", spec.name, downloader.file(spec.file), spec))
                }
            }
        }
    }

    private fun workName(spec: GenerationModelSpec) = "generation-model-${spec.id}"

    companion object {
        const val IMPORTED_MODEL_ID = "local"
        const val CATALOG_PREFIX = "local:"
        private const val IMPORTED_FILE_NAME = "imported.litertlm"
        private const val LEGACY_FILE_NAME = "answer-model.litertlm"
    }
}
