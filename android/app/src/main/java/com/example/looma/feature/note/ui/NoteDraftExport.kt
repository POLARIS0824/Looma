package com.example.looma.feature.note.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.example.looma.core.ui.picker.SaveDocumentResult
import com.example.looma.core.ui.picker.rememberDocumentSaver
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_export_failed
import com.example.looma.shared.resources.editor_exported
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

@Composable
internal fun rememberDraftExport(): (String, String) -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val saver = rememberDocumentSaver(mimeType = "text/markdown") { result ->
        when (result) {
            SaveDocumentResult.Saved -> scope.launch { reportExportResult(context, true) }
            is SaveDocumentResult.Failed -> scope.launch { reportExportResult(context, false) }
            SaveDocumentResult.Cancelled -> Unit
        }
    }
    return remember(saver) {
        { title, text ->
            saver("$title (copy).md", text)
        }
    }
}

private suspend fun reportExportResult(context: Context, success: Boolean) {
    val message = getString(if (success) Res.string.editor_exported else Res.string.editor_export_failed)
    Toast.makeText(
        context,
        message,
        Toast.LENGTH_LONG,
    ).show()
}
