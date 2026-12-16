package com.example.looma.feature.note.ui

import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.looma.core.index.IndexChange
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.ConflictCopy
import com.example.looma.core.note.NoteChangedExternallyException
import com.example.looma.core.note.NoteTooLargeException
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.RelocationStalledException
import com.example.looma.core.note.UnsupportedNoteEncoding
import com.example.looma.core.note.VaultFileException
import com.example.looma.core.note.VaultFileFailure
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.NoteWikiPort
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteSnapshot
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.domain.titleEditFor
import com.example.looma.feature.note.ui.editor.NoteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NoteViewModel(
    private val notes: NoteStoragePort,
    private val index: NoteWikiPort,
    private val prefs: Flow<NoteEditorPrefs>,
    private val images: ImageInserter,
    initialId: NoteId,
    isNewNote: Boolean,
    passage: PassageAnchor? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val onMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
) : ViewModel(), NoteWeaveHost {
    private var currentId: NoteId = savedStateHandle.get<String>(CURRENT_NOTE_PATH)
        ?.let { NoteId(initialId.vaultId, NotePath(it)) }
        ?: initialId

    override val currentNoteId: NoteId
        get() = currentId

    private val _state = MutableStateFlow(
        NoteUiState(
            noteId = currentId,
            isNewNote = isNewNote && !savedStateHandle.contains(CURRENT_NOTE_PATH),
        ),
    )

    val uiState: StateFlow<NoteUiState> = combine(_state, prefs) { state, editorPrefs ->
        state.copy(
            showInlineTitle = editorPrefs.showInlineTitle,
            toolbarOrder = editorPrefs.toolbarOrder,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), _state.value)

    private data class SaveRequest(val content: String, val mode: NoteWriteMode)

    private enum class TitleCommitResult { Accepted, Rejected, SaveBlocked }

    private val draft = NoteDraft()
    internal val buffer: NoteBuffer get() = draft.buffer

    private var pendingPassage: PassageAnchor? = passage
    private var restoredSelection = savedStateHandle.get<Bundle>(EDITOR_SELECTION)
        ?.getIntArray(EDITOR_SELECTION)
        ?.takeIf { it.size == 2 }
    private val writeQueue = WriteQueue()
    private var titleCommit: Deferred<TitleCommitResult>? = null
    private var loadJob: Job? = null
    private var wikiRefreshJob: Job? = null
    private var lastConflictCopy: ConflictCopy? = null
    private var suppressBufferObserver = false
    private var suppressedVersion = -1L
    private val scheduler = SaveScheduler(viewModelScope, onSave = { saveFromScheduler() })

    init {
        savedStateHandle.setSavedStateProvider(EDITOR_SELECTION) {
            val selection = buffer.selection
            Bundle().apply {
                putIntArray(EDITOR_SELECTION, restoredSelection ?: intArrayOf(selection.start, selection.end))
            }
        }
        viewModelScope.launch {
            draft.mutations.collect { version ->
                if (suppressBufferObserver || version == suppressedVersion) return@collect
                val state = _state.value
                if (state.load == NoteLoad.Ready) {
                    if (draft.isDirty) {
                        _state.update { it.afterEditorEdit() }
                        scheduler.onEdit()
                    } else if (state.persist == NotePersist.Dirty) {
                        _state.update { it.copy(persist = NotePersist.Clean) }
                    }
                }
            }
        }
        viewModelScope.launch {
            index.changes.collect { change ->
                if (change is IndexChange.Updated && change.vault.id == currentId.vaultId) {
                    refreshWiki()
                }
            }
        }
        load()
    }

    fun load() {
        if (draft.isDirty || loadJob?.isActive == true) return
        loadJob = enqueue { epoch ->
            if (draft.isDirty) return@enqueue
            _state.update { it.copy(load = NoteLoad.Loading) }
            try {
                val doc = notes.document(currentId, requireUtf8 = true)
                if (epoch != writeQueue.epoch) return@enqueue
                if (draft.isDirty) {
                    _state.update { it.copy(load = NoteLoad.Ready) }
                    return@enqueue
                }
                lastConflictCopy = null
                val selection = restoredSelection?.let { (start, end) ->
                    TextRange(start.coerceIn(0, doc.content.length), end.coerceIn(0, doc.content.length))
                } ?: TextRange.Zero
                draft.replaceFromDisk(doc.content, doc.revision, selection)
                restoredSelection = null
                val anchor = pendingPassage
                pendingPassage = null
                var passageStart: Int? = null
                var passageChanged = false
                if (anchor != null) {
                    if (anchor.matches(doc.revision, doc.content)) {
                        passageStart = anchor.start
                    } else {
                        passageChanged = true
                    }
                }
                _state.update { state ->
                    state.copy(
                        noteId = currentId,
                        load = NoteLoad.Ready,
                        persist = NotePersist.Clean,
                        saveProblem = null,
                        exceedsSizeLimit = false,
                        wiki = WikiContext.Empty,
                        imageContext = null,
                        conflictCopy = null,
                        passageStart = passageStart,
                        notices = if (passageChanged) state.notices + NoteNotice.PassageChanged else state.notices,
                    )
                }
                refreshWiki()
                val id = currentId
                viewModelScope.launch {
                    val imageContext = try {
                        notes.imageContext(id)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    }
                    if (id == currentId && epoch == writeQueue.epoch) {
                        _state.update { it.copy(imageContext = imageContext) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnsupportedNoteEncoding) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(load = NoteLoad.ReadOnly(e.preview)) }
                }
            } catch (_: NoteTooLargeException) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(load = NoteLoad.TooLarge, exceedsSizeLimit = true) }
                }
            } catch (e: VaultFileException) {
                if (epoch == writeQueue.epoch) {
                    val nextLoad = if (e.failure == VaultFileFailure.NOT_FOUND) NoteLoad.Missing else NoteLoad.Failed
                    _state.update { it.copy(load = nextLoad) }
                }
            } catch (_: Exception) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(load = NoteLoad.Failed) }
                }
            }
        }
    }

    fun onStart() {
        if (loadJob?.isActive == true) return
        enqueue {
            try {
                if (canRefreshDraft()) {
                    val disk = notes.document(currentId, requireUtf8 = true)
                    if (disk.revision != draft.revision && canRefreshDraft()) {
                        draft.replaceFromDisk(disk.content, disk.revision)
                        _state.update { it.copy(noteId = currentId, persist = NotePersist.Clean) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: UnsupportedNoteEncoding) {
                if (canRefreshDraft()) {
                    _state.update { it.copy(load = NoteLoad.ReadOnly(error.preview)) }
                }
            } catch (_: NoteTooLargeException) {
                if (canRefreshDraft()) {
                    _state.update { it.copy(load = NoteLoad.TooLarge, exceedsSizeLimit = true) }
                }
            } catch (e: VaultFileException) {
                if (canRefreshDraft()) {
                    val nextLoad = if (e.failure == VaultFileFailure.NOT_FOUND) NoteLoad.Missing else NoteLoad.Failed
                    _state.update { it.copy(load = nextLoad) }
                }
            } catch (_: Exception) {
                if (canRefreshDraft()) {
                    _state.update { it.copy(load = NoteLoad.Failed) }
                }
            }
            refreshWiki()
        }
    }

    fun refreshWiki() {
        if (_state.value.load != NoteLoad.Ready) return
        val id = currentId
        val epoch = writeQueue.epoch
        wikiRefreshJob?.cancel()
        wikiRefreshJob = viewModelScope.launch {
            try {
                val wiki = index.wikiContext(id)
                if (id == currentId && epoch == writeQueue.epoch && _state.value.load == NoteLoad.Ready) {
                    _state.update { it.copy(wiki = wiki) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun insertImage(uri: Uri, onInserted: () -> Unit = {}) {
        val current = _state.value
        if (current.isInsertingImage || current.load != NoteLoad.Ready) return
        _state.update { it.copy(isInsertingImage = true) }
        val id = currentId
        val startedEpoch = writeQueue.epoch
        viewModelScope.launch {
            val result = try {
                images.insert(uri, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ImageInsertResult.Failed(ImageInsertFailure.Unknown)
            }
            var inserted = false
            val executed = writeQueue.enqueue {
                if (startedEpoch != writeQueue.epoch) {
                    _state.update { it.copy(isInsertingImage = false) }
                    return@enqueue
                }
                when (result) {
                    is ImageInsertResult.Inserted -> {
                        if (_state.value.load == NoteLoad.Ready) {
                            buffer.insertAtSelection(result.snippet)
                            inserted = true
                        }
                        _state.update { it.copy(isInsertingImage = false) }
                    }
                    is ImageInsertResult.Failed -> {
                        _state.update {
                            it.copy(
                                isInsertingImage = false,
                                notices = it.notices + NoteNotice.ImageFailed(result.failure, result.detail),
                            )
                        }
                    }
                }
            }
            if (executed == null) {
                _state.update { it.copy(isInsertingImage = false) }
            } else if (inserted) {
                onInserted()
            }
        }
    }

    fun onNoticeShown(notice: NoteNotice) {
        _state.update { it.copy(notices = it.notices - notice) }
    }

    fun commitTitle(raw: String) {
        val commit = CompletableDeferred<TitleCommitResult>()
        titleCommit = commit
        val job = enqueue { epoch ->
            commit.complete(renameTitle(raw, epoch))
        }
        job.invokeOnCompletion { commit.complete(TitleCommitResult.Rejected) }
    }

    private suspend fun renameTitle(raw: String, epoch: Long): TitleCommitResult {
        val state = _state.value
        if (state.load != NoteLoad.Ready) return TitleCommitResult.Rejected
        val name = titleEditFor(raw, state.fileName).renameTo
            ?: return TitleCommitResult.Accepted
        if (state.saveProblem != null || state.persist == NotePersist.SaveFailed || state.persist == NotePersist.Conflict) {
            _state.update { it.copy(notices = it.notices + NoteNotice.TitleFailed(NoteTitleError.Blocked)) }
            return TitleCommitResult.SaveBlocked
        }
        _state.update { it.copy(isRenaming = true) }
        val error = try {
            scheduler.cancel()
            if (epoch != writeQueue.epoch) return TitleCommitResult.Rejected
            val previousId = currentId
            val outcome = notes.renameNote(previousId, name)
            currentId = outcome.note.id
            savedStateHandle[CURRENT_NOTE_PATH] = currentId.path.relativePath
            val imageContext = runCatching { notes.imageContext(currentId) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            val conflict = draft.rebaseAfterRename(outcome.note)
            _state.update {
                it.copy(
                    noteId = currentId,
                    isNewNote = false,
                    imageContext = imageContext,
                    persist = when {
                        conflict != null -> NotePersist.Conflict
                        draft.isDirty -> NotePersist.Dirty
                        else -> NotePersist.Clean
                    },
                    saveProblem = conflict,
                    notices = it.notices + NoteNotice.Renamed(outcome.linksUpdated, outcome.linksFailed),
                )
            }
            onMoved(previousId, currentId)
            when {
                conflict != null -> writeConflictCopy()
                draft.isDirty -> scheduler.onEdit()
            }
            refreshWiki()
            return TitleCommitResult.Accepted
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultFileException) {
            e.toTitleError()
        } catch (_: RelocationStalledException) {
            NoteTitleError.Stalled
        } catch (_: Exception) {
            NoteTitleError.Failed
        } finally {
            _state.update { it.copy(isRenaming = false) }
        }
        _state.update { it.copy(notices = it.notices + NoteNotice.TitleFailed(error)) }
        return TitleCommitResult.Rejected
    }

    fun prepareToOpenLinkedNote(onReady: () -> Unit) {
        val current = _state.value
        if (current.isRenaming || current.leave == NoteLeave.Saving) return
        val pendingTitle = titleCommit?.takeUnless { it.isCompleted }
        val epoch = writeQueue.epoch
        scheduler.cancel()
        viewModelScope.launch {
            var ready = false
            val titleResult = pendingTitle?.await()
            writeQueue.enqueue {
                if (epoch != writeQueue.epoch) return@enqueue
                if (titleResult == TitleCommitResult.Rejected || titleResult == TitleCommitResult.SaveBlocked) {
                    return@enqueue
                }
                val state = _state.value
                if (state.load == NoteLoad.Ready && (draft.isDirty || state.saveProblem != null)) {
                    if (state.saveProblem != null) writeConflictCopy()
                    if (!state.isConflict) ready = saveCurrent(epoch)
                } else {
                    ready = true
                }
            }
            if (ready) onReady()
        }
    }

    override fun snapshot(): NoteSnapshot = NoteSnapshot(
        content = draft.content,
        draftVersion = buffer.version,
        epoch = writeQueue.epoch,
        noteId = currentId,
    )

    override suspend fun commit(base: NoteSnapshot, insertion: NoteInsertion): WeaveResult =
        withContext(viewModelScope.coroutineContext) {
            val preState = _state.value
            if (
                preState.load != NoteLoad.Ready ||
                preState.saveProblem != null ||
                preState.persist == NotePersist.SaveFailed ||
                preState.persist == NotePersist.Conflict
            ) {
                return@withContext WeaveResult.NotReady
            }
            if (
                base.epoch != writeQueue.epoch ||
                base.noteId != currentId ||
                base.draftVersion != buffer.version ||
                base.content != draft.content
            ) {
                return@withContext WeaveResult.Stale
            }
            var result: WeaveResult = WeaveResult.Stale
            val executed = writeQueue.enqueue {
                val state = _state.value
                if (
                    state.load != NoteLoad.Ready ||
                    state.saveProblem != null ||
                    state.persist == NotePersist.SaveFailed ||
                    state.persist == NotePersist.Conflict
                ) {
                    result = WeaveResult.NotReady
                    return@enqueue
                }
                if (
                    base.epoch != writeQueue.epoch ||
                    base.noteId != currentId ||
                    base.draftVersion != buffer.version ||
                    base.content != draft.content
                ) {
                    result = WeaveResult.Stale
                    return@enqueue
                }
                val epoch = writeQueue.epoch
                scheduler.cancel()
                val at = insertion.at.coerceIn(0, buffer.length)
                val previousSelection = buffer.selection
                buffer.replaceRange(at, at, insertion.text)
                if (!saveCurrent(epoch)) {
                    suppressBufferObserver = true
                    try {
                        buffer.undo()
                        buffer.setSelection(previousSelection)
                        suppressedVersion = buffer.version
                    } finally {
                        suppressBufferObserver = false
                    }
                    result = WeaveResult.SaveFailed
                } else {
                    result = WeaveResult.Applied
                }
            }
            if (executed == null) WeaveResult.Stale else result
        }

    fun retrySave() {
        scheduler.cancel()
        enqueue { epoch ->
            if (_state.value.load == NoteLoad.Ready) saveCurrent(epoch)
        }
    }

    fun overwrite() {
        if (_state.value.load != NoteLoad.Ready) return
        val request = overwriteRequest()
        scheduler.cancel()
        enqueue { epoch -> saveCurrent(epoch, request) }
    }

    fun reloadFromDisk() {
        val nextEpoch = writeQueue.advanceEpoch()
        scheduler.cancel()
        _state.update { it.copy(load = NoteLoad.Loading, leave = NoteLeave.Idle) }
        loadJob = enqueue { epoch ->
            if (epoch != nextEpoch) return@enqueue
            try {
                val doc = notes.document(currentId, requireUtf8 = true)
                if (epoch != writeQueue.epoch) return@enqueue
                val copy = lastConflictCopy
                lastConflictCopy = null
                draft.replaceFromDisk(doc.content, doc.revision)
                if (copy != null) {
                    runCatching { notes.discardConflictCopy(currentId, copy) }
                        .onFailure { if (it is CancellationException) throw it }
                }
                _state.update {
                    it.copy(
                        noteId = currentId,
                        load = NoteLoad.Ready,
                        persist = NotePersist.Clean,
                        saveProblem = null,
                        exceedsSizeLimit = false,
                        conflictCopy = null,
                    )
                }
                refreshWiki()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnsupportedNoteEncoding) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(load = NoteLoad.ReadOnly(e.preview)) }
                }
            } catch (_: NoteTooLargeException) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(load = NoteLoad.TooLarge, exceedsSizeLimit = true) }
                }
            } catch (e: VaultFileException) {
                if (epoch == writeQueue.epoch) {
                    val nextLoad = if (e.failure == VaultFileFailure.NOT_FOUND) NoteLoad.Missing else NoteLoad.Failed
                    _state.update { it.copy(load = nextLoad) }
                }
            } catch (_: Exception) {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.afterSaveFailure().copy(load = NoteLoad.Ready) }
                }
            }
        }
    }

    fun onBackground() {
        scheduler.cancel()
        enqueue { epoch ->
            val state = _state.value
            if (state.load == NoteLoad.Ready && (draft.isDirty || state.saveProblem != null)) {
                if (state.saveProblem != null) writeConflictCopy()
                if (!state.isConflict) saveCurrent(epoch)
            }
        }
    }

    fun requestLeave(clearFocus: () -> Unit, onLeft: () -> Unit) {
        val previousCommit = titleCommit
        val pendingCommit = previousCommit?.takeUnless { it.isCompleted }
        clearFocus()
        val commit = titleCommit?.takeUnless { it === previousCommit } ?: pendingCommit
        if (commit == null && !requiresSaveBeforeLeaving(_state.value)) {
            _state.update { it.copy(leave = NoteLeave.Left) }
            onLeft()
        } else {
            saveThenLeave(force = false, titleCommit = commit, onLeft = onLeft)
        }
    }

    fun saveThenLeave(force: Boolean = false, onLeft: () -> Unit) {
        saveThenLeave(force = force, titleCommit = null, onLeft = onLeft)
    }

    fun dismissLeaveBlocked() {
        _state.update { if (it.leave == NoteLeave.Blocked) it.copy(leave = NoteLeave.Idle) else it }
    }

    fun discardAndLeave(onLeft: () -> Unit) {
        writeQueue.advanceEpoch()
        scheduler.cancel()
        viewModelScope.launch {
            writeQueue.enqueue {
                val copy = lastConflictCopy
                lastConflictCopy = null
                if (copy != null) {
                    runCatching { notes.discardConflictCopy(currentId, copy) }
                        .onFailure { if (it is CancellationException) throw it }
                }
                _state.update { it.copy(leave = NoteLeave.Left, conflictCopy = null) }
            }
            onLeft()
        }
    }

    private fun saveThenLeave(
        force: Boolean,
        titleCommit: Deferred<TitleCommitResult>?,
        onLeft: () -> Unit,
    ) {
        val current = _state.value
        if (current.load != NoteLoad.Ready || current.leave == NoteLeave.Saving) return
        val epoch = writeQueue.epoch
        val request = if (force) overwriteRequest() else null
        _state.update { it.copy(leave = NoteLeave.Saving) }
        scheduler.cancel()
        viewModelScope.launch {
            var left = false
            var outcome = NoteLeave.Idle
            try {
                val titleResult = titleCommit?.await()
                val keepEmptyNotes = prefs.first().keepEmptyNotes
                writeQueue.enqueue {
                    if (epoch != writeQueue.epoch) return@enqueue
                    val state = _state.value
                    when (titleResult) {
                        TitleCommitResult.Rejected -> return@enqueue
                        TitleCommitResult.SaveBlocked -> {
                            if (state.isConflict) writeConflictCopy()
                            if (state.saveProblem != null) outcome = NoteLeave.Blocked
                            return@enqueue
                        }
                        TitleCommitResult.Accepted, null -> Unit
                    }
                    val saved = if (request == null && state.shouldDiscardEmpty(buffer.content, keepEmptyNotes)) {
                        discardEmpty()
                    } else {
                        saveCurrent(epoch, request)
                    }
                    if (!saved && _state.value.isConflict) writeConflictCopy()
                    if (saved) {
                        outcome = NoteLeave.Left
                        left = true
                    } else {
                        outcome = NoteLeave.Blocked
                    }
                }
            } finally {
                if (epoch == writeQueue.epoch) {
                    _state.update { it.copy(leave = outcome) }
                }
            }
            if (left) onLeft()
        }
    }

    private fun canRefreshDraft(): Boolean = _state.value.canRefreshDraft(draft.isDirty)

    private fun requiresSaveBeforeLeaving(state: NoteUiState): Boolean =
        state.load == NoteLoad.Ready && (
            state.leave != NoteLeave.Idle ||
                state.isRenaming ||
                state.saveProblem != null ||
                state.persist != NotePersist.Clean ||
                draft.isDirty ||
                (state.isNewNote && buffer.isEmpty) ||
                writeQueue.activeJobs > 0
            )

    private fun overwriteRequest(): SaveRequest {
        val state = _state.value
        val conflict = state.saveProblem as? NoteSaveProblem.Conflict
        return SaveRequest(
            draft.content,
            NoteWriteMode.Overwrite(conflict?.actualRevision ?: draft.revision),
        )
    }

    private suspend fun saveFromScheduler() {
        enqueue { epoch ->
            val state = _state.value
            if (state.load != NoteLoad.Ready) return@enqueue
            when {
                state.isConflict -> writeConflictCopy()
                draft.isDirty -> saveCurrent(epoch)
            }
        }
    }

    private fun enqueue(action: suspend (Long) -> Unit): Job {
        val epoch = writeQueue.epoch
        return viewModelScope.launch {
            writeQueue.enqueue {
                if (epoch == writeQueue.epoch) action(epoch)
            }
        }
    }

    private suspend fun saveCurrent(epoch: Long, request: SaveRequest? = null): Boolean {
        if (request != null && !persistOnce(request)) return false
        while (epoch == writeQueue.epoch) {
            val state = _state.value
            if (state.isConflict) return false
            if (!draft.isDirty && state.saveProblem == null) return true
            if (!persistOnce(SaveRequest(draft.content, NoteWriteMode.Checked(draft.revision)))) return false
        }
        return false
    }

    private suspend fun persistOnce(request: SaveRequest): Boolean {
        _state.update { it.whenSaveStarts() }
        try {
            val updated = notes.save(currentId, request.content, request.mode)
            val copy = lastConflictCopy
            lastConflictCopy = null
            draft.markWritten(request.content, updated.revision)
            if (copy != null) {
                try {
                    notes.discardConflictCopy(currentId, copy)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            _state.update {
                it.copy(
                    persist = if (draft.isDirty) NotePersist.Dirty else NotePersist.Clean,
                    saveProblem = null,
                    conflictCopy = null,
                    exceedsSizeLimit = false,
                )
            }
            refreshWiki()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordFailure(e)
            writeConflictCopy()
            return false
        }
        return true
    }

    private suspend fun writeConflictCopy() {
        if (!draft.isDirty) return
        val content = draft.content
        try {
            val copy = notes.saveConflictCopy(currentId, content, lastConflictCopy)
            lastConflictCopy = copy
            _state.update { it.copy(conflictCopy = copy.id.path) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun discardEmpty(): Boolean = try {
        notes.discardNote(currentId, draft.revision)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoteChangedExternallyException) {
        true
    } catch (e: VaultFileException) {
        if (e.failure == VaultFileFailure.NOT_FOUND) {
            true
        } else {
            recordFailure(e)
            false
        }
    } catch (e: Exception) {
        recordFailure(e)
        false
    }

    private fun recordFailure(error: Exception) {
        _state.update {
            it.afterSaveFailure((error as? NoteChangedExternallyException)?.actualRevision)
                .copy(exceedsSizeLimit = error is NoteTooLargeException, conflictCopy = null)
        }
    }

    companion object {
        private const val EDITOR_SELECTION = "note-editor-selection"
        private const val CURRENT_NOTE_PATH = "current_note_path"
    }
}

private fun VaultFileException.toTitleError(): NoteTitleError = when (failure) {
    VaultFileFailure.INVALID_NAME -> NoteTitleError.InvalidName
    VaultFileFailure.NAME_TAKEN -> NoteTitleError.NameTaken
    else -> NoteTitleError.Failed
}
