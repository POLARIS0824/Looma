package com.example.looma

import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.home.HomeModule
import com.example.looma.feature.imagebed.ImageBedModule
import com.example.looma.feature.note.NoteModule
import com.example.looma.feature.search.SearchModule
import com.example.looma.feature.settings.SettingsModule
import com.example.looma.feature.sync.SyncModule

interface AgentFeatureContainer {
    fun agentViewModelFactory(): ViewModelProvider.Factory

    fun modelProvidersViewModelFactory(): ViewModelProvider.Factory

    fun modelProviderEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory
}

interface LoomaAppContainer {
    val vaults: VaultRepository
    val vaultStorage: VaultStorageAccess
    val noteIndex: NoteIndex
    val home: HomeModule
    val note: NoteModule
    val settings: SettingsModule
    val search: SearchModule
    val imageBed: ImageBedModule
    val sync: SyncModule
    val agent: AgentFeatureContainer
}
