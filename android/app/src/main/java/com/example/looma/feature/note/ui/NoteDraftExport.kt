package com.example.looma.feature.note.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.looma.R
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberDraftExport(): (String, String) -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pendingExportFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf(false) }
    fun cleanupStage(stage: File) {
        stage.delete()
    }
    fun report(success: Boolean) {
        Toast.makeText(
            context,
            if (success) R.string.editor_exported else R.string.editor_export_failed,
            Toast.LENGTH_LONG,
        ).show()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val name = pendingExportFileName ?: return@rememberLauncherForActivityResult
        val stage = File(context.noBackupFilesDir, name)
        pendingExportFileName = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    try {
                        if (uri != null) {
                            stage.inputStream().use { input ->
                                val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                                output.use { input.copyTo(it) }
                            }
                        }
                    } finally {
                        cleanupStage(stage)
                    }
                }
                if (uri != null) report(true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                report(false)
            }
        }
    }
    return { title, text ->
        if (!preparing && pendingExportFileName == null) {
            preparing = true
            scope.launch {
                val stage = File(context.noBackupFilesDir, "export-" + UUID.randomUUID() + ".md")
                try {
                    withContext(Dispatchers.IO) {
                        stage.outputStream().use { stream ->
                            val writer = stream.bufferedWriter(Charsets.UTF_8)
                            writer.write(text)
                            writer.flush()
                            stream.fd.sync()
                        }
                    }
                    pendingExportFileName = stage.name
                    picker.launch("$title (copy).md")
                } catch (cancel: CancellationException) {
                    cleanupStage(stage)
                    throw cancel
                } catch (_: Exception) {
                    cleanupStage(stage)
                    pendingExportFileName = null
                    report(false)
                } finally {
                    preparing = false
                }
            }
        }
    }
}
