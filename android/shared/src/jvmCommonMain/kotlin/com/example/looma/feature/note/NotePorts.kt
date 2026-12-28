package com.example.looma.feature.note

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.ImageContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.ConflictCopy
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.Note
import com.example.looma.core.note.NoteDocument
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.RelocationOutcome
import kotlinx.coroutines.flow.Flow

interface NoteStoragePort {
    suspend fun document(id: NoteId, requireUtf8: Boolean = true): NoteDocument
    suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding = LineEnding.LF,
    ): Note
    suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding = LineEnding.LF,
    ): ConflictCopy
    suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy)
    suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision)
    suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome
    suspend fun imageContext(id: NoteId): ImageContext
}

interface NoteWikiPort {
    val changes: Flow<IndexChange>
    suspend fun wikiContext(id: NoteId): WikiContext
}

fun NoteStore.asStoragePort(): NoteStoragePort = object : NoteStoragePort {
    override suspend fun document(id: NoteId, requireUtf8: Boolean): NoteDocument =
        this@asStoragePort.document(id, requireUtf8)

    override suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding,
    ): Note = this@asStoragePort.save(id, content, mode, lineEnding)

    override suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding,
    ): ConflictCopy = this@asStoragePort.saveConflictCopy(id, content, previous, lineEnding)

    override suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy) =
        this@asStoragePort.discardConflictCopy(id, copy)

    override suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision) =
        this@asStoragePort.discardNote(id, expectedRevision)

    override suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome =
        this@asStoragePort.renameNote(id, newName)

    override suspend fun imageContext(id: NoteId): ImageContext =
        this@asStoragePort.imageContext(id)
}

fun NoteIndex.asWikiPort(): NoteWikiPort = object : NoteWikiPort {
    override val changes: Flow<IndexChange>
        get() = this@asWikiPort.changes

    override suspend fun wikiContext(id: NoteId): WikiContext =
        this@asWikiPort.wikiContext(id)
}
