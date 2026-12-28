package com.example.looma.feature.agent.data.local

import com.example.looma.core.localmodel.ModelDownloadWorkPort
import com.example.looma.core.localmodel.ModelDownloadWorkState
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.note.moveAtomicallyWithRetry
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.domain.LocalModelEntry
import com.example.looma.feature.agent.domain.LocalModelState
import java.io.File
import java.nio.file.CopyOption
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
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

data class InstalledLocalModel(
    val id: String,
    val name: String?,
    val file: File,
    val spec: GenerationModelSpec?,
)

class LocalModelRepository(
    private val directoryProvider: () -> File,
    private val legacyFileProvider: () -> File,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val catalog: GenerationModelCatalog,
    private val workPort: ModelDownloadWorkPort,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(
        appPaths: AppPaths,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        catalog: GenerationModelCatalog,
        workPort: ModelDownloadWorkPort,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        directoryProvider = { File(appPaths.noBackupSubdirPath("generation")) },
        legacyFileProvider = { File(appPaths.noBackupSubdirPath(LEGACY_FILE_NAME)) },
        scope = scope,
        catalog = catalog,
        workPort = workPort,
        ioDispatcher = ioDispatcher,
    )

    private val directory by lazy { directoryProvider() }
    private val downloader by lazy { ModelFileDownloader(directory) }
    val importedFile: File by lazy { File(directory, IMPORTED_FILE_NAME) }
    private val version = MutableStateFlow(0)
    private val migrationLock = Any()

    internal var fileMover: (Path, Path, Array<out CopyOption>) -> Path = { s, t, opts ->
        Files.move(s, t, *opts)
    }
    internal var retrySleeper: (Long) -> Unit = Thread::sleep

    @Volatile
    internal var legacyMigrated = false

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
        workPort.enqueueDownload(spec.id)
    }

    suspend fun cancelDownload(id: String) {
        val spec = specFor(id) ?: return
        workPort.cancelDownload(spec.id)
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

    internal fun ensureLegacyMigrated() {
        if (legacyMigrated) return
        synchronized(migrationLock) {
            if (legacyMigrated) return
            val legacy = legacyFileProvider()
            if (!legacy.isFile || importedFile.exists()) {
                legacyMigrated = true
                return
            }
            directory.mkdirs()
            try {
                moveAtomicallyWithRetry(
                    source = legacy.toPath(),
                    target = importedFile.toPath(),
                    replaceExisting = false,
                    sleeper = retrySleeper,
                    mover = fileMover,
                )
                legacyMigrated = true
            } catch (_: FileAlreadyExistsException) {
                legacyMigrated = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun entriesFlow(): Flow<List<LocalModelEntry>> = flow {
        ensureLegacyMigrated()
        val workFlows = catalog.models.map { spec ->
            workPort.observeDownload(spec.id).map { state ->
                spec.id to state
            }
        }
        val works: Flow<Map<String, ModelDownloadWorkState>> = if (workFlows.isEmpty()) {
            MutableStateFlow(emptyMap())
        } else {
            combine(workFlows) { pairs -> pairs.toMap() }
        }
        emitAll(combine(works, version) { states, _ -> currentEntries(states) })
    }.flowOn(ioDispatcher)

    private fun currentEntries(works: Map<String, ModelDownloadWorkState>): List<LocalModelEntry> {
        ensureLegacyMigrated()
        return buildList {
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
                val workState = works[spec.id] ?: ModelDownloadWorkState.Idle
                val state = when (workState) {
                    is ModelDownloadWorkState.Running -> LocalModelState.Downloading(
                        workState.progress / 100f,
                    )
                    ModelDownloadWorkState.Queued -> LocalModelState.Downloading(
                        downloader.partialProgress(spec.file) / 100f,
                    )
                    else -> when {
                        downloader.exists(spec.file) -> LocalModelState.Ready
                        workState == ModelDownloadWorkState.Failed -> LocalModelState.Failed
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

    companion object {
        const val IMPORTED_MODEL_ID = "local"
        const val CATALOG_PREFIX = "local:"
        private const val IMPORTED_FILE_NAME = "imported.litertlm"
        const val LEGACY_FILE_NAME = "answer-model.litertlm"
    }
}
