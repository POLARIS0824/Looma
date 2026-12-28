package com.example.looma.feature.note.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.example.looma.core.ui.picker.SaveDocumentResult
import com.example.looma.core.ui.picker.rememberDocumentSaver
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_export_failed
import com.example.looma.shared.resources.editor_exported
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

@Composable
fun rememberDraftExport(
    onResult: (message: String, success: Boolean) -> Unit,
): (String, String) -> Unit {
    val currentOnResult by rememberUpdatedState(onResult)
    val scope = rememberCoroutineScope()
    val saver = rememberDocumentSaver(mimeType = "text/markdown") { result ->
        when (result) {
            SaveDocumentResult.Saved -> scope.launch {
                currentOnResult(getString(Res.string.editor_exported), true)
            }
            is SaveDocumentResult.Failed -> scope.launch {
                currentOnResult(getString(Res.string.editor_export_failed), false)
            }
            SaveDocumentResult.Cancelled -> Unit
        }
    }
    return remember(saver) {
        { title, text ->
            saver("$title (copy).md", text)
        }
    }
}
