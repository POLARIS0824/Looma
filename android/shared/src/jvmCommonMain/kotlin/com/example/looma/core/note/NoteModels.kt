package com.example.looma.core.note

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.removeMarkdownSuffix
import java.io.IOException
import java.time.Instant

data class Note(
    val id: NoteId,
    val title: String,
    val content: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val revision: NoteRevision,
    val lineEnding: LineEnding = LineEnding.LF,
)

data class NoteDocument(
    val id: NoteId,
    val content: String,
    val revision: NoteRevision,
    val modifiedAt: Instant,
    val lineEnding: LineEnding = LineEnding.LF,
)

data class ConflictCopy(
    val id: NoteId,
    val revision: NoteRevision,
)

sealed interface NoteWriteMode {
    val revision: NoteRevision
    data class Checked(override val revision: NoteRevision) : NoteWriteMode
    data class Overwrite(override val revision: NoteRevision) : NoteWriteMode
}

enum class VaultFileFailure {
    INVALID_PATH,
    INVALID_NAME,
    NAME_TAKEN,
    NOT_FOUND,
    ALREADY_EXISTS,
    RESTORE_CONFLICT,
    IO,
}

class VaultFileException(
    val failure: VaultFileFailure,
    cause: Throwable? = null,
) : IOException(failure.name, cause)

class NoteChangedExternallyException(val actualRevision: NoteRevision) :
    IOException("note changed outside the app")

class NoteBackupFailedException(cause: IOException) :
    IOException("could not back up note before overwrite", cause)

class UnsupportedNoteEncoding(val preview: String) :
    IOException("Invalid UTF-8")

/** 属性弹窗展示的统计数据 */
data class NoteProperties(
    val path: NotePath,
    val sizeBytes: Long,
    val modifiedAt: Instant,
    val words: Int,
    val characters: Int,
    val checkboxesDone: Int,
    val checkboxesTotal: Int,
)

/** 回收站列表条目 */
data class TrashedNote(
    val trashId: String,
    val originalPath: NotePath,
    val deletedAt: Instant,
) {
    val title: String
        get() = originalPath.relativePath
            .substringAfterLast('/')
            .removeMarkdownSuffix()
            .ifBlank { originalPath.relativePath }
}

/** 批量回收站操作结果 */
data class TrashBulkOutcome(val succeeded: Int, val failed: Int) {
    val isFullSuccess: Boolean get() = failed == 0
    val total: Int get() = succeeded + failed
}

data class TrashRestoreOutcome(
    val restored: List<NoteId>,
    val outcome: TrashBulkOutcome,
)

data class TrashNotesOutcome(
    val trashed: List<TrashedNote>,
    val failed: Int,
)

/** 删除文件夹后的结果 */
data class FolderDeleteOutcome(
    val trashIds: List<String>,
    val failed: Int,
    val directoryRemoved: Boolean,
)

/** 给后续 Sync 用的条件移入回收站结果 */
sealed interface ExternalTrashResult {
    data object Trashed : ExternalTrashResult
    data object Missing : ExternalTrashResult
    data object Skipped : ExternalTrashResult
}

data class StalledRelocation(
    val journalId: String,
    val sourcePath: String,
    val destinationPath: String,
)

data class RelocationOutcome(
    val note: Note,
    val linksUpdated: Int,
    val linksFailed: Int,
)

class RelocationStalledException(
    val stalled: StalledRelocation,
    cause: Throwable? = null,
) : IOException("relocation stalled: ${stalled.journalId}", cause)
