package com.example.looma.core.index.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "indexed_note", primaryKeys = ["vaultId", "path"])
internal data class IndexedNoteEntity(
    val vaultId: String,
    val path: String,
    val title: String,
    val snippet: String,
    val coverPath: String?,
    val modifiedAt: Long,
    val sizeBytes: Long,
)

@Entity(
    tableName = "note_tag",
    primaryKeys = ["vaultId", "notePath", "tag"],
    foreignKeys = [
        ForeignKey(
            entity = IndexedNoteEntity::class,
            parentColumns = ["vaultId", "path"],
            childColumns = ["vaultId", "notePath"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId", "notePath", "ordinal")],
)
internal data class NoteTagEntity(
    val vaultId: String,
    val notePath: String,
    val tag: String,
    val ordinal: Int,
)

@Entity(
    tableName = "note_link",
    primaryKeys = ["vaultId", "notePath", "ordinal"],
    foreignKeys = [
        ForeignKey(
            entity = IndexedNoteEntity::class,
            parentColumns = ["vaultId", "path"],
            childColumns = ["vaultId", "notePath"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId", "notePath")],
)
internal data class NoteLinkEntity(
    val vaultId: String,
    val notePath: String,
    val ordinal: Int,
    val target: String,
)