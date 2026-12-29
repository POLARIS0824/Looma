package com.example.looma.feature.agent.data.local

import com.example.looma.core.ui.picker.PickedDocumentHandle
import java.io.File

interface LocalModelManagementPort {
    suspend fun releaseIfUsing(file: File?)

    suspend fun importFromDocument(document: PickedDocumentHandle)
}
