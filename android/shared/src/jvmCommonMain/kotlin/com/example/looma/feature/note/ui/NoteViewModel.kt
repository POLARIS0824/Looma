package com.example.looma.feature.note.ui

import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.NoteWikiPort
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteSnapshot
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.ui.editor.EditorMediaPasteItem
import com.example.looma.feature.note.ui.editor.NoteBuffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class NoteViewModel(
    notes: NoteStoragePort,
    index: NoteWikiPort,
    prefs: Flow<NoteEditorPrefs>,
    private val images: ImageInserter,
    initialId: NoteId,
    isNewNote: Boolean,
    passage: PassageAnchor? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    onMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
) : ViewModel(), NoteWeaveHost {
    private val initialRestoredSelection: TextRange? = readSavedEditorSelection(savedStateHandle)

    private val restoredNoteId: NoteId = savedStateHandle.get<String>(CURRENT_NOTE_PATH)
        ?.let { NoteId(initialId.vaultId, NotePath(it)) }
        ?: initialId

    private val session = NoteSession(
        scope = viewModelScope,
        notes = notes,
        index = index,
        prefs = prefs,
        initialId = restoredNoteId,
        isNewNote = isNewNote && !savedStateHandle.contains(CURRENT_NOTE_PATH),
        passage = passage,
        initialRestoredSelection = initialRestoredSelection,
        onPathUpdated = { relativePath -> savedStateHandle[CURRENT_NOTE_PATH] = relativePath },
        onMoved = onMoved,
    )

    override val currentNoteId: NoteId
        get() = session.currentNoteId

    val uiState: StateFlow<NoteUiState>
        get() = session.uiState

    val buffer: NoteBuffer
        get() = session.buffer

    init {
        registerEditorSelectionSaver(savedStateHandle, session::currentSavedSelection)
    }

    fun load() = session.load()

    fun onStart() = session.onStart()

    fun refreshWiki() = session.refreshWiki()

    fun insertImage(media: PickedMedia, onInserted: () -> Unit = {}) {
        session.insertImageWith(
            insert = { noteId -> images.insert(media, noteId) },
            onInserted = onInserted,
        )
    }

    fun reportImageInsertFailure(failure: ImageInsertFailure, detail: String? = null) {
        session.insertImageWith(
            insert = { ImageInsertResult.Failed(failure, detail) },
        )
    }

    fun insertMediaBatch(items: List<EditorMediaPasteItem>, onInserted: () -> Unit = {}) {
        if (items.isEmpty()) return
        session.insertImagesWith(
            inserts = items.map { item ->
                when (item) {
                    is EditorMediaPasteItem.Media -> { noteId -> images.insert(item.media, noteId) }
                    is EditorMediaPasteItem.Failed -> { _ -> ImageInsertResult.Failed(item.failure, item.detail) }
                }
            },
            onInserted = onInserted,
        )
    }

    fun onNoticeShown(notice: NoteNotice) = session.onNoticeShown(notice)

    fun commitTitle(raw: String) = session.commitTitle(raw)

    fun prepareToOpenLinkedNote(onReady: () -> Unit) = session.prepareToOpenLinkedNote(onReady)

    override fun snapshot(): NoteSnapshot = session.snapshot()

    override suspend fun commit(base: NoteSnapshot, insertion: NoteInsertion): WeaveResult =
        session.commit(base, insertion)

    fun retrySave() = session.retrySave()

    fun overwrite() = session.overwrite()

    fun reloadFromDisk() = session.reloadFromDisk()

    fun onBackground() = session.onBackground()

    fun requestLeave(clearFocus: () -> Unit, onLeft: () -> Unit) = session.requestLeave(clearFocus, onLeft)

    fun saveThenLeave(force: Boolean = false, onLeft: () -> Unit) = session.saveThenLeave(force, onLeft)

    fun dismissLeaveBlocked() = session.dismissLeaveBlocked()

    fun discardAndLeave(onLeft: () -> Unit) = session.discardAndLeave(onLeft)

    companion object {
        private const val CURRENT_NOTE_PATH = "current_note_path"
    }
}
