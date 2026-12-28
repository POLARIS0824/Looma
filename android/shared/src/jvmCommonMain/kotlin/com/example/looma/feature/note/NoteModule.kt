package com.example.looma.feature.note

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.note.data.NoteEditorPreferences
import com.example.looma.feature.note.ui.NoteViewModel
import com.example.looma.feature.note.ui.settings.NoteEditorSettingsViewModel

class NoteModule(
    appPaths: AppPaths,
    private val notes: NoteStore,
    private val index: NoteIndex,
    private val images: ImageInserter,
) {
    private val prefs = NoteEditorPreferences(appPaths)

    fun noteViewModelFactory(
        id: NoteId,
        isNew: Boolean = false,
        passage: PassageAnchor? = null,
        onMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
    ): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            NoteViewModel(
                notes = notes.asStoragePort(),
                index = index.asWikiPort(),
                prefs = prefs.prefs,
                images = images,
                initialId = id,
                isNewNote = isNew,
                passage = passage,
                savedStateHandle = createSavedStateHandle(),
                onMoved = onMoved,
            )
        }
    }

    fun editorSettingsViewModelFactory(): ViewModelProvider.Factory =
        NoteEditorSettingsViewModel.factory(prefs)
}
