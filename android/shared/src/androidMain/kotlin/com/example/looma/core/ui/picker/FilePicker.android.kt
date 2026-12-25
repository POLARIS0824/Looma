package com.example.looma.core.ui.picker

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.looma.core.vault.VaultStorageAccess
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberImagePicker(
    maxBytes: Int,
    onPicked: (PickedFileContent) -> Unit,
    onTooLarge: () -> Unit,
    onError: (String?) -> Unit,
): () -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val currentMaxBytes by rememberUpdatedState(maxBytes)
    val currentOnPicked by rememberUpdatedState(onPicked)
    val currentOnTooLarge by rememberUpdatedState(onTooLarge)
    val currentOnError by rememberUpdatedState(onError)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                readPickedMediaFromUri(context, uri, currentMaxBytes)
            }
            when (result) {
                is ReadImageResult.Success -> currentOnPicked(result.content)
                ReadImageResult.TooLarge -> currentOnTooLarge()
                is ReadImageResult.Failed -> currentOnError(result.message)
            }
        }
    }

    return remember(launcher) {
        {
            launcher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }
    }
}

@Composable
actual fun rememberDocumentSaver(
    mimeType: String,
    onResult: (SaveDocumentResult) -> Unit,
): (suggestedFileName: String, content: String) -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)
    var pendingStageName by rememberSaveable { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(mimeType),
    ) { uri ->
        val name = pendingStageName ?: return@rememberLauncherForActivityResult
        val stage = File(context.noBackupFilesDir, name)
        pendingStageName = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    try {
                        if (uri != null) {
                            stage.inputStream().use { input ->
                                val output = context.contentResolver.openOutputStream(uri, "wt")
                                    ?: throw IOException()
                                output.use { input.copyTo(it) }
                            }
                        }
                    } finally {
                        stage.delete()
                    }
                }
                if (uri != null) {
                    currentOnResult(SaveDocumentResult.Saved)
                } else {
                    currentOnResult(SaveDocumentResult.Cancelled)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                currentOnResult(SaveDocumentResult.Failed(e.message))
            }
        }
    }
    val currentLauncher by rememberUpdatedState(launcher)

    return remember(context, scope) {
        { suggestedFileName, content ->
            if (!preparing && pendingStageName == null) {
                preparing = true
                scope.launch {
                    val stage = File(context.noBackupFilesDir, "export-" + UUID.randomUUID() + ".md")
                    try {
                        withContext(Dispatchers.IO) {
                            stage.outputStream().use { stream ->
                                val writer = stream.bufferedWriter(Charsets.UTF_8)
                                writer.write(content)
                                writer.flush()
                                stream.fd.sync()
                            }
                        }
                        pendingStageName = stage.name
                        currentLauncher.launch(suggestedFileName)
                    } catch (cancel: CancellationException) {
                        withContext(Dispatchers.IO + NonCancellable) {
                            stage.delete()
                        }
                        throw cancel
                    } catch (e: Exception) {
                        withContext(Dispatchers.IO + NonCancellable) {
                            stage.delete()
                        }
                        pendingStageName = null
                        currentOnResult(SaveDocumentResult.Failed(e.message))
                    } finally {
                        preparing = false
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberDocumentPicker(
    mimeTypes: List<String>,
    onPicked: (PickedDocumentHandle) -> Unit,
): () -> Unit {
    val context = LocalContext.current.applicationContext
    val currentMimeTypes by rememberUpdatedState(mimeTypes)
    val currentOnPicked by rememberUpdatedState(onPicked)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        currentOnPicked(AndroidPickedDocumentHandle(context, uri))
    }

    return remember(launcher) {
        {
            launcher.launch(currentMimeTypes.toTypedArray())
        }
    }
}

@Composable
actual fun rememberDirectoryPicker(
    storage: VaultStorageAccess,
    onPicked: (File?) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentStorage by rememberUpdatedState(storage)
    val currentOnPicked by rememberUpdatedState(onPicked)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val directory = withContext(Dispatchers.IO) {
                currentStorage.resolveVaultDirectory(uri)
            }
            currentOnPicked(directory)
        }
    }

    return remember(launcher) {
        { launcher.launch(null) }
    }
}

private sealed interface ReadImageResult {
    data class Success(val content: PickedFileContent) : ReadImageResult
    data object TooLarge : ReadImageResult
    data class Failed(val message: String?) : ReadImageResult
}

private fun readPickedMediaFromUri(
    context: Context,
    uri: Uri,
    maxBytes: Int,
): ReadImageResult {
    return try {
        val mimeType = context.contentResolver.getType(uri)
        val displayName = queryDisplayName(context, uri)
        val stream = context.contentResolver.openInputStream(uri)
            ?: return ReadImageResult.Failed(null)
        val bytes = stream.use { input ->
            val buffer = ByteArray(16 * 1024)
            val output = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    return ReadImageResult.TooLarge
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        ReadImageResult.Success(
            PickedFileContent(
                bytes = bytes,
                displayName = displayName,
                mimeType = mimeType,
            ),
        )
    } catch (e: Exception) {
        ReadImageResult.Failed(e.message)
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
        } else {
            null
        }
    }
}.getOrNull()

private class AndroidPickedDocumentHandle(
    private val context: Context,
    private val uri: Uri,
) : PickedDocumentHandle {
    override val displayName: String?
        get() = queryDisplayName(context, uri)

    override suspend fun copyTo(target: File) = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open URI")
        input.use { source ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
    }
}
