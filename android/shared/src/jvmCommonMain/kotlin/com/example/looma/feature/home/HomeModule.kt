package com.example.looma.feature.home

import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.home.trash.TrashViewModel

class HomeModule(
    private val notes: NoteStore,
    private val index: NoteIndex,
    val storage: VaultStorageAccess,
) {
    val homeViewModelFactory: ViewModelProvider.Factory
        get() = HomeViewModel.factory(notes, index)

    val trashViewModelFactory: ViewModelProvider.Factory
        get() = TrashViewModel.factory(notes)
}
