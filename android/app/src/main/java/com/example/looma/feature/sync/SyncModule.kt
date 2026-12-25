package com.example.looma.feature.sync

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.data.SyncPreferences
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.data.SyncWork
import com.example.looma.feature.sync.ui.SyncSettingsViewModel

class SyncModule(
    context: Context,
    private val vaults: VaultRepository,
    private val notes: NoteStore,
    private val s3Client: S3Client,
) {
    private val appContext = context.applicationContext
    private val appPaths by lazy { AppPaths(appContext) }
    private val preferences by lazy { SyncPreferences(appPaths) }
    private val database by lazy { SyncDatabase.build(appPaths) }

    val repository: SyncRepository by lazy {
        SyncRepository(
            work = SyncWork(appContext),
            vaults = vaults,
            preferences = preferences,
            notes = notes,
            syncStateDao = database.syncStateDao(),
            s3Client = s3Client,
        )
    }

    fun settingsViewModelFactory(): ViewModelProvider.Factory =
        SyncSettingsViewModel.factory(repository)
}
