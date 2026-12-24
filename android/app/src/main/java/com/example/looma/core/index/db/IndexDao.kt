package com.example.looma.core.index.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert

internal data class LinkHintNoteRow(
    val path: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val coverPath: String?,
)

internal data class WikiNoteRow(
    val path: String,
    val title: String,
)

internal data class NoteLinkTargetRow(
    val notePath: String,
    val target: String,
)

@Dao
internal interface IndexDao {
    @Query("SELECT * FROM indexed_note WHERE vaultId = :vaultId")
    suspend fun notes(vaultId: String): List<IndexedNoteEntity>

    @Query("SELECT path, sizeBytes, modifiedAt, coverPath FROM indexed_note WHERE vaultId = :vaultId")
    suspend fun linkHintNotes(vaultId: String): List<LinkHintNoteRow>

    @Query("SELECT path, title FROM indexed_note WHERE vaultId = :vaultId")
    suspend fun wikiNotes(vaultId: String): List<WikiNoteRow>

    @Query("SELECT * FROM note_tag WHERE vaultId = :vaultId ORDER BY notePath, ordinal")
    suspend fun tags(vaultId: String): List<NoteTagEntity>

    @Query("SELECT * FROM note_link WHERE vaultId = :vaultId ORDER BY notePath, ordinal")
    suspend fun links(vaultId: String): List<NoteLinkEntity>

    @Query("SELECT notePath, target FROM note_link WHERE vaultId = :vaultId ORDER BY notePath, ordinal")
    suspend fun linkTargets(vaultId: String): List<NoteLinkTargetRow>

    @Upsert
    suspend fun upsertNotes(notes: List<IndexedNoteEntity>)

    @Query("DELETE FROM note_tag WHERE vaultId = :vaultId AND notePath IN (:paths)")
    suspend fun deleteTags(vaultId: String, paths: List<String>)

    @Query("DELETE FROM note_link WHERE vaultId = :vaultId AND notePath IN (:paths)")
    suspend fun deleteLinks(vaultId: String, paths: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(tags: List<NoteTagEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLinks(links: List<NoteLinkEntity>)

    @Query("DELETE FROM indexed_note WHERE vaultId = :vaultId AND path IN (:paths)")
    suspend fun deleteNotes(vaultId: String, paths: List<String>)
}