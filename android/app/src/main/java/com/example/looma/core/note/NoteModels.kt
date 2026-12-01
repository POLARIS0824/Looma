package com.example.looma.core.note

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NoteRevision
import java.io.IOException
import java.time.Instant

data class Note(
    val id: NoteId,
    val title: String,
    val content: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val revision: NoteRevision,
)

data class NoteDocument(
    val id: NoteId,
    val content: String,
    val revision: NoteRevision,
    val modifiedAt: Instant,
)

data class ConflictCopy(
    val id: NoteId,
    val revision: NoteRevision,
)

sealed interface NoteWriteMode {
    data class Checked(val revision: NoteRevision) : NoteWriteMode
    data class Overwrite(val revision: NoteRevision) : NoteWriteMode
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
