package com.example.looma.feature.note.ui

import com.example.looma.core.model.ImageContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.note.domain.ToolbarItem

sealed interface NoteLoad {
    data object Loading : NoteLoad
    data object Ready : NoteLoad
    data class ReadOnly(val preview: String) : NoteLoad
    data object TooLarge : NoteLoad
    data object Missing : NoteLoad
    data object Failed : NoteLoad
}

enum class NotePersist {
    Clean,
    Dirty,
    Saving,
    SaveFailed,
    Conflict,
}

sealed interface NoteSaveProblem {
    data object WriteFailed : NoteSaveProblem
    data class Conflict(
        val actualRevision: NoteRevision,
        val showBanner: Boolean = true,
    ) : NoteSaveProblem
}

enum class NoteLeave { Idle, Saving, Blocked, Left }

enum class NoteTitleError {
    InvalidName,
    NameTaken,
    Stalled,
    Blocked,
    Failed,
}

sealed interface NoteNotice {
    data object PassageChanged : NoteNotice
    data class Renamed(val linksUpdated: Int, val linksFailed: Int) : NoteNotice
    data class TitleFailed(val error: NoteTitleError) : NoteNotice
    data class ImageFailed(val failure: ImageInsertFailure, val detail: String? = null) : NoteNotice
}

data class NoteUiState(
    val noteId: NoteId,
    val isNewNote: Boolean = false,
    val load: NoteLoad = NoteLoad.Loading,
    val persist: NotePersist = NotePersist.Clean,
    val saveProblem: NoteSaveProblem? = null,
    val leave: NoteLeave = NoteLeave.Idle,
    val exceedsSizeLimit: Boolean = false,
    val wiki: WikiContext = WikiContext.Empty,
    val imageContext: ImageContext? = null,
    val conflictCopy: NotePath? = null,
    val passageStart: Int? = null,
    val showInlineTitle: Boolean = true,
    val toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
    val isInsertingImage: Boolean = false,
    val isRenaming: Boolean = false,
    val notices: List<NoteNotice> = emptyList(),
) {
    val fileName: String
        get() = noteId.path.relativePath.substringAfterLast('/').removeMarkdownSuffix()

    val isConflict: Boolean
        get() = persist == NotePersist.Conflict || saveProblem is NoteSaveProblem.Conflict

    val isSaving: Boolean
        get() = persist == NotePersist.Saving

    val hasEdits: Boolean
        get() = persist != NotePersist.Clean

    val isLeaveBlocked: Boolean
        get() = leave == NoteLeave.Blocked

    val showSaveBanner: Boolean
        get() = when {
            persist == NotePersist.SaveFailed -> true
            persist == NotePersist.Conflict -> (saveProblem as? NoteSaveProblem.Conflict)?.showBanner ?: true
            saveProblem is NoteSaveProblem.WriteFailed -> true
            saveProblem is NoteSaveProblem.Conflict -> saveProblem.showBanner
            else -> false
        }

    fun shouldDiscardEmpty(isEmpty: Boolean, keepEmptyNotes: Boolean): Boolean =
        load == NoteLoad.Ready &&
            isNewNote &&
            !keepEmptyNotes &&
            !isConflict &&
            !exceedsSizeLimit &&
            isEmpty

    fun shouldDiscardEmpty(content: CharSequence, keepEmptyNotes: Boolean): Boolean =
        shouldDiscardEmpty(content.isEmpty(), keepEmptyNotes)

    fun canRefreshDraft(hasEdits: Boolean): Boolean =
        load == NoteLoad.Ready &&
            !hasEdits &&
            persist == NotePersist.Clean &&
            saveProblem == null &&
            leave != NoteLeave.Blocked &&
            leave != NoteLeave.Left

    fun afterEditorEdit(): NoteUiState = when {
        persist == NotePersist.SaveFailed || saveProblem == NoteSaveProblem.WriteFailed ->
            copy(persist = NotePersist.Dirty, saveProblem = null)
        persist == NotePersist.Clean -> copy(persist = NotePersist.Dirty)
        else -> this
    }

    fun whenSaveStarts(): NoteUiState =
        copy(
            persist = NotePersist.Saving,
            saveProblem = (saveProblem as? NoteSaveProblem.Conflict)?.copy(showBanner = false),
        )

    fun afterSaveFailure(actualRevision: NoteRevision? = null): NoteUiState {
        val conflict = saveProblem as? NoteSaveProblem.Conflict
        val revision = actualRevision ?: conflict?.actualRevision
        val problem = revision?.let { NoteSaveProblem.Conflict(it) } ?: NoteSaveProblem.WriteFailed
        val nextPersist = if (revision != null) NotePersist.Conflict else NotePersist.SaveFailed
        return copy(persist = nextPersist, saveProblem = problem)
    }
}
