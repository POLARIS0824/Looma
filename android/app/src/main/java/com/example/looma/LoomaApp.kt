package com.example.looma

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.AndroidSystemMemoryMonitor
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.image.createImageLoader
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.AgentModule
import com.example.looma.feature.home.HomeModule
import com.example.looma.feature.imagebed.ImageBedModule
import com.example.looma.feature.note.NoteModule
import com.example.looma.feature.search.SearchModule
import com.example.looma.feature.settings.SettingsModule
import com.example.looma.feature.sync.SyncModule
import io.ktor.client.HttpClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val appPaths by lazy { AppPaths(this) }
    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(appPaths, vaultStorage, appScope) }

    val graph by lazy {
        LoomaGraph.create(
            object : LoomaPlatformBindings {
                override val appScope: CoroutineScope get() = this@LoomaApp.appScope
                override val vaults: VaultProvider get() = this@LoomaApp.vaults
                override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort =
                    IndexStore(IndexDatabase.build(appPaths), noteFiles)
            },
        )
    }

    private val noteFiles: NoteFiles get() = graph.noteFiles
    val notes: NoteStore get() = graph.notes
    val noteIndex: NoteIndex get() = graph.noteIndex

    val httpClient: HttpClient get() = graph.httpClient
    val s3Client: S3Client get() = graph.s3Client
    val imageBed by lazy { ImageBedModule(this, notes, s3Client) }
    val sync by lazy { SyncModule(this, vaults, notes, s3Client) }

    val home by lazy { HomeModule(notes, noteIndex, vaultStorage) }
    val note by lazy { NoteModule(this, notes, noteIndex, imageBed.inserter) }
    val settings by lazy { SettingsModule(this, vaults, vaultStorage) }

    val memoryMonitor by lazy { AndroidSystemMemoryMonitor(this) }
    val localModels by lazy {
        LocalModelSession(lowMemory = memoryMonitor::isLowMemoryDevice).also { session ->
            memoryMonitor.registerPressureListener(session::releaseIdle)
        }
    }
    private val searchLazy = lazy {
        SearchModule(
            context = this,
            vaults = vaults,
            noteIndex = noteIndex,
            noteFiles = noteFiles,
            localModels = localModels,
            appScope = appScope,
        )
    }
    val search: SearchModule by searchLazy
    val agent by lazy {
        AgentModule(
            context = this,
            notes = notes,
            noteIndex = noteIndex,
            vaults = vaults,
            search = search.noteSearch,
            localModels = localModels,
            httpClient = httpClient,
            appScope = appScope,
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryMonitor.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            if (searchLazy.isInitialized()) search.evictVectorCache()
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        createImageLoader(context, File(appPaths.cacheSubdirPath("image_cache")))
}
