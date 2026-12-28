package com.example.looma.feature.note

import android.net.Uri
import com.example.looma.core.index.IndexChange
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.ImageContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.parentFolder
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.ConflictCopy
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.MAX_MARKDOWN_BYTES
import com.example.looma.core.note.Note
import com.example.looma.core.note.NoteChangedExternallyException
import com.example.looma.core.note.NoteDocument
import com.example.looma.core.note.NoteTooLargeException
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.RelocationOutcome
import com.example.looma.core.note.UnsupportedNoteEncoding
import com.example.looma.core.note.VaultFileException
import com.example.looma.core.note.VaultFileFailure
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.api.PickedMedia
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

class FakeNoteStore : NoteStoragePort {
    data class SaveCall(
        val id: NoteId,
        val content: String,
        val mode: NoteWriteMode,
    )

    private data class StoredEntry(
        val content: String,
        val revision: NoteRevision,
        val modifiedAt: Instant,
        val unsupportedEncodingPreview: String? = null,
        val tooLargeMaxBytes: Long? = null,
    )

    private val notes = linkedMapOf<NoteId, StoredEntry>()
    private var conflictCounter = 0

    var documentError: Throwable? = null
    var saveError: Throwable? = null
    var conflictCopyError: Throwable? = null
    var discardError: Throwable? = null
    var renameError: Throwable? = null
    var imageContextError: Throwable? = null
    var renameRewritesContent: ((newId: NoteId, oldContent: String) -> String)? = null

    val saveCalls = mutableListOf<SaveCall>()
    val conflictCopies = linkedMapOf<NoteId, String>()
    val discardedCopies = mutableListOf<ConflictCopy>()
    val discardedNotes = mutableListOf<NoteId>()
    val renameCalls = mutableListOf<Pair<NoteId, String>>()

    fun seed(
        id: NoteId,
        content: String,
        revision: NoteRevision = revisionFor(content),
        modifiedAt: Instant = Instant.EPOCH,
    ) {
        notes[id] = StoredEntry(content = content, revision = revision, modifiedAt = modifiedAt)
    }

    fun seedUnsupportedEncoding(id: NoteId, preview: String = "invalid-utf8") {
        notes[id] = StoredEntry(
            content = preview,
            revision = revisionFor(preview),
            modifiedAt = Instant.EPOCH,
            unsupportedEncodingPreview = preview,
        )
    }

    fun seedTooLarge(id: NoteId, maxBytes: Long = MAX_MARKDOWN_BYTES) {
        notes[id] = StoredEntry(
            content = "",
            revision = NoteRevision.Unknown,
            modifiedAt = Instant.EPOCH,
            tooLargeMaxBytes = maxBytes,
        )
    }

    fun setExternalContent(
        id: NoteId,
        content: String,
        revision: NoteRevision = revisionFor(content),
        modifiedAt: Instant = Instant.EPOCH,
    ) {
        notes[id] = StoredEntry(content = content, revision = revision, modifiedAt = modifiedAt)
    }

    fun deleteExternally(id: NoteId) {
        notes.remove(id)
    }

    fun contentOf(id: NoteId): String? = notes[id]?.content

    fun revisionOf(id: NoteId): NoteRevision? = notes[id]?.revision

    fun exists(id: NoteId): Boolean = id in notes

    override suspend fun document(id: NoteId, requireUtf8: Boolean): NoteDocument {
        documentError?.let { throw it }
        val entry = notes[id] ?: throw VaultFileException(VaultFileFailure.NOT_FOUND)
        entry.tooLargeMaxBytes?.let { throw NoteTooLargeException(id.path.relativePath, it) }
        if (requireUtf8) {
            entry.unsupportedEncodingPreview?.let { throw UnsupportedNoteEncoding(it) }
        }
        return NoteDocument(
            id = id,
            content = entry.content,
            revision = entry.revision,
            modifiedAt = entry.modifiedAt,
        )
    }

    override suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding,
    ): Note {
        saveCalls += SaveCall(id = id, content = content, mode = mode)
        saveError?.let { throw it }
        val existing = notes[id]
        if (mode is NoteWriteMode.Checked) {
            if (existing == null) throw VaultFileException(VaultFileFailure.NOT_FOUND)
            if (mode.revision != NoteRevision.Unknown && existing.revision != mode.revision) {
                throw NoteChangedExternallyException(existing.revision)
            }
        }
        val newRevision = revisionFor(content)
        val modifiedAt = existing?.modifiedAt ?: Instant.EPOCH
        notes[id] = StoredEntry(content = content, revision = newRevision, modifiedAt = modifiedAt)
        return Note(
            id = id,
            title = id.path.relativePath.substringAfterLast('/').removeSuffix(".md"),
            content = content,
            modifiedAt = modifiedAt,
            tags = emptySet(),
            revision = newRevision,
            lineEnding = lineEnding,
        )
    }

    override suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding,
    ): ConflictCopy {
        conflictCopyError?.let { throw it }
        val copyId = previous?.id ?: NoteId(
            vaultId = id.vaultId,
            path = NotePath("${id.path.relativePath}.conflict-${++conflictCounter}"),
        )
        val revision = revisionFor(content)
        conflictCopies[copyId] = content
        return ConflictCopy(id = copyId, revision = revision)
    }

    override suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy) {
        conflictCopies.remove(copy.id)
        discardedCopies += copy
    }

    override suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision) {
        discardError?.let { throw it }
        val existing = notes[id] ?: throw VaultFileException(VaultFileFailure.NOT_FOUND)
        if (expectedRevision != NoteRevision.Unknown && existing.revision != expectedRevision) {
            throw NoteChangedExternallyException(existing.revision)
        }
        notes.remove(id)
        discardedNotes += id
    }

    override suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome {
        renameCalls += id to newName
        renameError?.let { throw it }
        val existing = notes[id] ?: throw VaultFileException(VaultFileFailure.NOT_FOUND)
        val folder = id.path.parentFolder()
        val newPath = if (folder == FolderPath.Root) {
            NotePath("$newName.md")
        } else {
            NotePath("${folder.relativePath}/$newName.md")
        }
        val newId = NoteId(id.vaultId, newPath)
        if (newId != id && newId in notes) {
            throw VaultFileException(VaultFileFailure.NAME_TAKEN)
        }
        val updatedContent = renameRewritesContent?.invoke(newId, existing.content) ?: existing.content
        val updatedRevision = if (updatedContent == existing.content) {
            existing.revision
        } else {
            revisionFor(updatedContent)
        }
        notes.remove(id)
        notes[newId] = StoredEntry(
            content = updatedContent,
            revision = updatedRevision,
            modifiedAt = existing.modifiedAt,
        )
        return RelocationOutcome(
            note = Note(
                id = newId,
                title = newName,
                content = updatedContent,
                modifiedAt = existing.modifiedAt,
                tags = emptySet(),
                revision = updatedRevision,
            ),
            linksUpdated = if (updatedContent != existing.content) 1 else 0,
            linksFailed = 0,
        )
    }

    override suspend fun imageContext(id: NoteId): ImageContext {
        imageContextError?.let { throw it }
        return ImageContext(
            vaultRoot = "/fake-vault",
            noteFile = "/fake-vault/${id.path.relativePath}",
        )
    }

    companion object {
        fun revisionFor(content: String): NoteRevision = NoteRevision.of(content.toByteArray(Charsets.UTF_8))
    }
}

class FakeNoteIndex : NoteWikiPort {
    private val _changes = MutableSharedFlow<IndexChange>(extraBufferCapacity = 16)
    override val changes: Flow<IndexChange> = _changes

    var defaultWikiContext: WikiContext = WikiContext()
    private val contexts = mutableMapOf<NoteId, WikiContext>()

    fun setWikiContext(id: NoteId, context: WikiContext) {
        contexts[id] = context
    }

    suspend fun emitChange(change: IndexChange) {
        _changes.emit(change)
    }

    override suspend fun wikiContext(id: NoteId): WikiContext = contexts[id] ?: defaultWikiContext
}

class FakeImageInserter : ImageInserter {
    data class Request(
        val media: PickedMedia,
        val note: NoteId,
        val deferred: CompletableDeferred<ImageInsertResult> = CompletableDeferred(),
    )

    var nextResult: ImageInsertResult = ImageInsertResult.Inserted("![image](img.png)")
    var autoComplete: Boolean = true
    val requests = mutableListOf<Request>()

    override suspend fun insert(media: PickedMedia, note: NoteId): ImageInsertResult {
        val request = Request(media = media, note = note)
        if (autoComplete) {
            request.deferred.complete(nextResult)
        }
        requests += request
        return request.deferred.await()
    }

    fun completeLatest(result: ImageInsertResult = nextResult) {
        requests.last().deferred.complete(result)
    }

    fun failLatest(failure: ImageInsertFailure, detail: String? = null) {
        requests.last().deferred.complete(ImageInsertResult.Failed(failure, detail))
    }
}
