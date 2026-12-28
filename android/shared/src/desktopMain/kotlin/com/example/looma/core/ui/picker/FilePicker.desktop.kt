package com.example.looma.core.ui.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.example.looma.core.note.moveAtomicallyWithRetry
import com.example.looma.core.vault.VaultStorageAccess
import java.awt.Dialog
import java.awt.FileDialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilenameFilter
import java.nio.file.Files
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val scope = rememberCoroutineScope()
    val currentMaxBytes by rememberUpdatedState(maxBytes)
    val currentOnPicked by rememberUpdatedState(onPicked)
    val currentOnTooLarge by rememberUpdatedState(onTooLarge)
    val currentOnError by rememberUpdatedState(onError)

    return remember(scope) {
        {
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    showOpenFileDialog(
                        title = "Select Image",
                        allowedExtensions = IMAGE_EXTENSIONS,
                    )
                } ?: return@launch
                try {
                    val content = withContext(Dispatchers.IO) {
                        readBoundedFile(file, currentMaxBytes)
                    }
                    if (content == null) {
                        currentOnTooLarge()
                    } else {
                        currentOnPicked(content)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    currentOnError(e.message)
                }
            }
        }
    }
}

@Composable
actual fun rememberDocumentSaver(
    mimeType: String,
    onResult: (SaveDocumentResult) -> Unit,
): (suggestedFileName: String, content: String) -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)

    return remember(scope) {
        { suggestedFileName, content ->
            scope.launch {
                val target = withContext(Dispatchers.IO) {
                    showSaveFileDialog(
                        title = "Export Document",
                        suggestedFileName = suggestedFileName,
                    )
                }
                if (target == null) {
                    currentOnResult(SaveDocumentResult.Cancelled)
                    return@launch
                }
                try {
                    withContext(Dispatchers.IO) {
                        val parent = target.absoluteFile.parentFile
                        if (parent != null && !parent.exists()) parent.mkdirs()
                        val temp = Files.createTempFile(parent.toPath(), ".looma-export-", ".tmp")
                        try {
                            temp.toFile().outputStream().use { stream ->
                                val writer = stream.bufferedWriter(Charsets.UTF_8)
                                writer.write(content)
                                writer.flush()
                                stream.fd.sync()
                            }
                            moveAtomicallyWithRetry(temp, target.toPath(), replaceExisting = true)
                        } catch (e: Exception) {
                            Files.deleteIfExists(temp)
                            throw e
                        }
                    }
                    currentOnResult(SaveDocumentResult.Saved)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    currentOnResult(SaveDocumentResult.Failed(e.message))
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
    val scope = rememberCoroutineScope()
    val currentMimeTypes by rememberUpdatedState(mimeTypes)
    val currentOnPicked by rememberUpdatedState(onPicked)

    return remember(scope) {
        {
            scope.launch {
                val allowedExtensions = mimeTypesToAllowedExtensions(currentMimeTypes)
                val file = withContext(Dispatchers.IO) {
                    showOpenFileDialog(title = "Select File", allowedExtensions = allowedExtensions)
                } ?: return@launch
                currentOnPicked(DesktopPickedDocumentHandle(file))
            }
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

    return remember(scope) {
        {
            scope.launch {
                val directory = withContext(Dispatchers.IO) {
                    currentStorage.pickVaultDirectory()
                }
                currentOnPicked(directory)
            }
        }
    }
}

internal val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

internal fun mimeTypesToAllowedExtensions(mimeTypes: List<String>): Set<String>? {
    if (mimeTypes.isEmpty()) return null
    val extensions = linkedSetOf<String>()
    for (raw in mimeTypes) {
        val normalized = raw.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty() || normalized == "*/*" || normalized == "*") {
            return null
        }
        val mapped = when (normalized) {
            "image/*" -> IMAGE_EXTENSIONS
            "image/png" -> setOf("png")
            "image/jpeg", "image/jpg" -> setOf("jpg", "jpeg")
            "image/webp" -> setOf("webp")
            "image/gif" -> setOf("gif")
            "image/bmp", "image/x-ms-bmp" -> setOf("bmp")
            "image/svg+xml" -> setOf("svg")
            "text/markdown", "text/x-markdown" -> setOf("md", "markdown")
            "text/plain" -> setOf("txt")
            "text/html" -> setOf("html", "htm")
            "text/csv" -> setOf("csv")
            "text/yaml", "application/yaml", "application/x-yaml" -> setOf("yaml", "yml")
            "text/xml", "application/xml" -> setOf("xml")
            "application/json" -> setOf("json")
            "application/pdf" -> setOf("pdf")
            "application/zip" -> setOf("zip")
            else -> return null
        }
        extensions.addAll(mapped)
    }
    return extensions.takeIf { it.isNotEmpty() }
}

internal fun <T> runOnSwingEdt(block: () -> T): T {
    if (SwingUtilities.isEventDispatchThread()) {
        return block()
    }
    var result: T? = null
    var failure: Throwable? = null
    SwingUtilities.invokeAndWait {
        try {
            result = block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
    @Suppress("UNCHECKED_CAST")
    return result as T
}

internal fun resolveActiveOwnerWindow(): Window? = runCatching {
    KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        ?: Window.getWindows().firstOrNull { it.isShowing && it.isDisplayable }
}.getOrNull()

internal fun shouldUseSwingFileChooser(
    osName: String = System.getProperty("os.name").orEmpty(),
    allowedExtensions: Set<String>?,
): Boolean = osName.lowercase(Locale.ROOT).contains("win") && !allowedExtensions.isNullOrEmpty()

internal fun createExtensionFilter(allowedExtensions: Set<String>): FileNameExtensionFilter {
    val sorted = allowedExtensions.map { it.lowercase(Locale.ROOT) }.sorted()
    val description = sorted.joinToString(", ") { "*.$it" }
    return FileNameExtensionFilter(description, *sorted.toTypedArray())
}

private fun createFileDialog(owner: Window?, title: String, mode: Int): FileDialog = when (owner) {
    is Dialog -> FileDialog(owner, title, mode)
    is Frame -> FileDialog(owner, title, mode)
    else -> FileDialog(null as Frame?, title, mode)
}

private fun showOpenFileDialog(title: String, allowedExtensions: Set<String>?): File? {
    if (GraphicsEnvironment.isHeadless()) return null
    return runOnSwingEdt {
        val owner = resolveActiveOwnerWindow()
        if (shouldUseSwingFileChooser(allowedExtensions = allowedExtensions)) {
            val extensions = allowedExtensions.orEmpty()
            val chooser = JFileChooser().apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.FILES_ONLY
                isAcceptAllFileFilterUsed = false
                fileFilter = createExtensionFilter(extensions)
            }
            if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile
            } else {
                null
            }
        } else {
            val dialog = createFileDialog(owner, title, FileDialog.LOAD)
            try {
                if (allowedExtensions != null) {
                    dialog.filenameFilter = FilenameFilter { _, name ->
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        ext in allowedExtensions
                    }
                }
                dialog.isVisible = true
                val dir = dialog.directory ?: return@runOnSwingEdt null
                val file = dialog.file ?: return@runOnSwingEdt null
                File(dir, file)
            } finally {
                dialog.dispose()
            }
        }
    }
}

private fun showSaveFileDialog(title: String, suggestedFileName: String): File? {
    if (GraphicsEnvironment.isHeadless()) return null
    return runOnSwingEdt {
        val owner = resolveActiveOwnerWindow()
        val dialog = createFileDialog(owner, title, FileDialog.SAVE)
        try {
            dialog.file = suggestedFileName
            dialog.isVisible = true
            val dir = dialog.directory ?: return@runOnSwingEdt null
            val file = dialog.file ?: return@runOnSwingEdt null
            File(dir, file)
        } finally {
            dialog.dispose()
        }
    }
}

internal fun readBoundedFile(file: File, maxBytes: Int): PickedFileContent? {
    if (file.length() > maxBytes.toLong()) return null
    val bytes = file.inputStream().use { input ->
        val buffer = ByteArray(16 * 1024)
        val output = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    }
    val ext = file.extension.lowercase(Locale.ROOT)
    val mimeType = when (ext) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> null
    }
    return PickedFileContent(
        bytes = bytes,
        displayName = file.name,
        mimeType = mimeType,
    )
}

internal class DesktopPickedDocumentHandle(
    private val file: File,
) : PickedDocumentHandle {
    override val displayName: String? get() = file.name

    override suspend fun copyTo(target: File) = withContext(Dispatchers.IO) {
        file.inputStream().use { source ->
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
