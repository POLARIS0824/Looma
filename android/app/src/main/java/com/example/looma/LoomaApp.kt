package com.example.looma

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.NoteId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.ui.image.createImageLoader
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.home.HomeModule
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.note.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(this, vaultStorage, appScope) }

    private val noteFiles by lazy { NoteFiles() }
    private val indexStore by lazy { IndexStore(IndexDatabase.build(this), noteFiles) }
    val notes by lazy { NoteStore(vaults, indexStore) }
    val noteIndex by lazy { NoteIndex(indexStore, noteFiles, vaults, notes, appScope) }

    private val unavailableImageInserter = object : ImageInserter {
        override suspend fun insert(image: Uri, note: NoteId): ImageInsertResult =
            ImageInsertResult.Failed(ImageInsertFailure.NotConfigured)
    }

    val home by lazy { HomeModule(notes, noteIndex, vaultStorage) }
    val note by lazy { NoteModule(this, notes, noteIndex, unavailableImageInserter) }

    val httpClient by lazy { createLoomaHttpClient() }
    val s3Client by lazy { S3Client(httpClient) }
    val localModels = LocalModelSession(lowMemory = ::isLowMemoryDevice)

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) localModels.releaseIdle()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = createImageLoader(context)

    private fun isLowMemoryDevice(): Boolean {
        val manager = getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || info.totalMem < LOW_MEMORY_BYTES
    }

    private companion object {
        const val LOW_MEMORY_BYTES = 6_000_000_000L
    }
}
