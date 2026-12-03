package com.example.looma.feature.imagebed.api

import android.net.Uri
import com.example.looma.core.model.NoteId

enum class ImageInsertFailure {
    NotConfigured,
    Unsupported,
    ImageTooLarge,
    Storage,
    Network,
    Rejected,
    Unknown,
}

sealed interface ImageInsertResult {
    data class Inserted(val snippet: String) : ImageInsertResult
    data class Failed(val failure: ImageInsertFailure, val detail: String? = null) : ImageInsertResult
}

interface ImageInserter {
    suspend fun insert(image: Uri, note: NoteId): ImageInsertResult
}
