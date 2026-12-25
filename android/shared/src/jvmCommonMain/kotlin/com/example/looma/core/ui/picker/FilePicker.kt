package com.example.looma.core.ui.picker

import androidx.compose.runtime.Composable
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

data class PickedFileContent(
    val bytes: ByteArray,
    val displayName: String? = null,
    val mimeType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PickedFileContent) return false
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

interface PickedDocumentHandle {
    val displayName: String?
    suspend fun copyTo(target: File)
}

sealed interface SaveDocumentResult {
    data object Saved : SaveDocumentResult
    data object Cancelled : SaveDocumentResult
    data class Failed(val message: String? = null) : SaveDocumentResult
}

@Composable
expect fun rememberImagePicker(
    maxBytes: Int = 12 * 1024 * 1024,
    onPicked: (PickedFileContent) -> Unit,
    onTooLarge: () -> Unit = {},
    onError: (String?) -> Unit = {},
): () -> Unit

@Composable
expect fun rememberDocumentSaver(
    mimeType: String = "text/markdown",
    onResult: (SaveDocumentResult) -> Unit,
): (suggestedFileName: String, content: String) -> Unit

@Composable
expect fun rememberDocumentPicker(
    mimeTypes: List<String> = listOf("*/*"),
    onPicked: (PickedDocumentHandle) -> Unit,
): () -> Unit

@Composable
expect fun rememberDirectoryPicker(
    storage: VaultStorageAccess,
    onPicked: (File?) -> Unit,
): () -> Unit
