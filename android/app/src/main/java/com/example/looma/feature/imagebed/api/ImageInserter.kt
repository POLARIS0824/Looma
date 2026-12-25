package com.example.looma.feature.imagebed.api

import android.net.Uri
import com.example.looma.core.model.NoteId

interface ImageInserter {
    suspend fun insert(image: Uri, note: NoteId): ImageInsertResult
}
