package com.example.looma.feature.sync

import androidx.lifecycle.ViewModelProvider
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.ui.SyncSettingsViewModel

class SyncModule(
    val repository: SyncRepository,
) {
    fun settingsViewModelFactory(): ViewModelProvider.Factory =
        SyncSettingsViewModel.factory(repository)
}
