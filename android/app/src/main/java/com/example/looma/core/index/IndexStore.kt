package com.example.looma.core.index

import androidx.room.withTransaction
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.index.db.IndexedNoteEntity
import com.example.looma.core.index.db.NoteTagEntity
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 描述一次索引的增量更新，包含需要新增/更新的笔记列表（upserts）和需要删除的笔记路径（removed）
 */
internal data class IndexDelta(
    val vaultId: VaultId,
    val upserts: List<IndexedNote> = emptyList(),
    val removed: List<NotePath> = emptyList(),
)

internal class IndexStore(private val database: IndexDatabase) {
    private val dao = database.dao()
    private val writeMutex = Mutex()
    private val versions = mutableMapOf<VaultId, Long>()

    suspend fun load(vaultId: VaultId): List<IndexedNote> {
        val key = vaultId.value
        // 保证快照一致性
        return database.withTransaction {
            val tagsByPath = dao.tags(key).groupBy { it.notePath }
            dao.notes(key).map { note ->
                IndexedNote(
                    id = NoteId(vaultId, NotePath(note.path)),
                    title = note.title,
                    snippet = note.snippet,
                    coverPath = note.coverPath,
                    modifiedAt = Instant.ofEpochMilli(note.modifiedAt),
                    fingerprint = FileFingerprint(note.sizeBytes, note.modifiedAt),
                    tags = tagsByPath[note.path].orEmpty().map { it.tag },
                )
            }
        }
    }

    // 基于版本号的乐观锁
    suspend fun version(vaultId: VaultId): Long = writeMutex.withLock { versions[vaultId] ?: 0L }

    suspend fun applyIfVersion(delta: IndexDelta, expectedVersion: Long): Boolean =
        writeMutex.withLock {
            val current = versions[delta.vaultId] ?: 0L
            if (current != expectedVersion) return@withLock false
            if (delta.upserts.isNotEmpty() || delta.removed.isNotEmpty()) {
                write(delta)
                versions[delta.vaultId] = current + 1
            }
            true
        }

    private suspend fun write(delta: IndexDelta) {
        database.withTransaction {
            val vaultId = delta.vaultId.value
            val upsertPaths = delta.upserts.map { it.id.path.relativePath }
            if (upsertPaths.isNotEmpty()) {
                upsertPaths.chunked(MAX_SQL_PATHS).forEach { dao.deleteTags(vaultId, it) }
                dao.upsertNotes(delta.upserts.map { it.toEntity(vaultId) })
                val tags = delta.upserts.flatMap { note ->
                    val path = note.id.path.relativePath
                    note.tags.mapIndexed { index, tag -> NoteTagEntity(vaultId, path, tag, index) }
                }
                if (tags.isNotEmpty()) dao.insertTags(tags)
            }
            if (delta.removed.isNotEmpty()) {
                delta.removed.map { it.relativePath }.chunked(MAX_SQL_PATHS).forEach { dao.deleteNotes(vaultId, it) }
            }
        }
    }

    private fun IndexedNote.toEntity(vaultId: String) = IndexedNoteEntity(
        vaultId = vaultId,
        path = id.path.relativePath,
        title = title,
        snippet = snippet,
        coverPath = coverPath,
        modifiedAt = modifiedAt.toEpochMilli(),
        sizeBytes = fingerprint.sizeBytes,
    )

    private companion object {
        const val MAX_SQL_PATHS = 500
    }
}