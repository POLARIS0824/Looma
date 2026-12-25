package com.example.looma.feature.imagebed.api

import com.example.looma.core.model.NoteId

data class PickedMedia(
    val bytes: ByteArray,
    val displayName: String? = null,
    val mimeType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PickedMedia) return false
        return bytes.contentEquals(other.bytes) &&
            displayName == other.displayName &&
            mimeType == other.mimeType
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + (mimeType?.hashCode() ?: 0)
        return result
    }
}

interface ImageInserter {
    suspend fun insert(media: PickedMedia, note: NoteId): ImageInsertResult
}
