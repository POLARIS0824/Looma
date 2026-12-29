package com.example.looma.desktop

import com.example.looma.core.model.NoteId
import com.example.looma.core.note.ImportMarkdownOutcome
import com.example.looma.core.note.NoteStore
import com.example.looma.core.ui.picker.readBoundedFile
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.MAX_IMAGE_BYTES
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.note.ui.editor.EditorMediaPasteItem
import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SupportedMarkdownExtensions = setOf("md", "markdown")
private val SupportedImageExtensions = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

enum class DesktopDropKind {
    Markdown,
    Image,
    Mixed,
    Generic,
}

sealed interface DesktopDragOverlayState {
    data object Hidden : DesktopDragOverlayState
    data class Active(val kind: DesktopDropKind) : DesktopDragOverlayState
}

data class ClassifiedDroppedFiles(
    val markdownFiles: List<File>,
    val imageFiles: List<File>,
    val unsupportedFiles: List<File>,
) {
    val hasSupportedFiles: Boolean
        get() = markdownFiles.isNotEmpty() || imageFiles.isNotEmpty()

    val dropKind: DesktopDropKind?
        get() = when {
            markdownFiles.isNotEmpty() && imageFiles.isNotEmpty() -> DesktopDropKind.Mixed
            markdownFiles.isNotEmpty() -> DesktopDropKind.Markdown
            imageFiles.isNotEmpty() -> DesktopDropKind.Image
            else -> null
        }
}

data class MarkdownImportResult(
    val imported: List<NoteId>,
    val skippedExisting: List<NoteId>,
)

fun classifyDroppedFiles(files: List<File>): ClassifiedDroppedFiles {
    val markdown = mutableListOf<File>()
    val images = mutableListOf<File>()
    val unsupported = mutableListOf<File>()
    for (file in files) {
        if (!file.isFile || !file.canRead()) {
            unsupported += file
            continue
        }
        when (file.extension.lowercase(Locale.ROOT)) {
            in SupportedMarkdownExtensions -> markdown += file
            in SupportedImageExtensions -> images += file
            else -> unsupported += file
        }
    }
    return ClassifiedDroppedFiles(
        markdownFiles = markdown,
        imageFiles = images,
        unsupportedFiles = unsupported,
    )
}

fun filterImportableMarkdownFiles(files: List<File>): List<File> =
    classifyDroppedFiles(files).markdownFiles

fun filterImportableImageFiles(files: List<File>): List<File> =
    classifyDroppedFiles(files).imageFiles

suspend fun importMarkdownFilesDetailed(
    files: List<File>,
    noteStore: NoteStore,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): MarkdownImportResult = withContext(ioDispatcher) {
    val importable = filterImportableMarkdownFiles(files)
    val imported = mutableListOf<NoteId>()
    val skippedExisting = mutableListOf<NoteId>()
    for (file in importable) {
        val title = file.nameWithoutExtension.ifBlank { "Imported Note" }
        val content = file.readText(Charsets.UTF_8)
        when (val outcome = noteStore.importMarkdown(title = title, content = content, sourceFile = file)) {
            is ImportMarkdownOutcome.Created -> imported += outcome.note.id
            is ImportMarkdownOutcome.AlreadyExists -> skippedExisting += outcome.existingId
        }
    }
    MarkdownImportResult(
        imported = imported,
        skippedExisting = skippedExisting,
    )
}

suspend fun importMarkdownFiles(
    files: List<File>,
    noteStore: NoteStore,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<NoteId> = importMarkdownFilesDetailed(files, noteStore, ioDispatcher).imported

suspend fun readDroppedImageFiles(
    files: List<File>,
    maxImageBytes: Int = MAX_IMAGE_BYTES,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<EditorMediaPasteItem> = withContext(ioDispatcher) {
    files.map { file ->
        if (!file.isFile) {
            EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported, file.name)
        } else if (!file.canRead()) {
            EditorMediaPasteItem.Failed(ImageInsertFailure.Storage, file.name)
        } else if (file.extension.lowercase(Locale.ROOT) !in SupportedImageExtensions) {
            EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported, file.name)
        } else {
            try {
                val content = readBoundedFile(file, maxImageBytes)
                if (content == null) {
                    EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge, file.name)
                } else {
                    EditorMediaPasteItem.Media(
                        PickedMedia(
                            bytes = content.bytes,
                            displayName = content.displayName,
                            mimeType = content.mimeType,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                EditorMediaPasteItem.Failed(ImageInsertFailure.Storage, e.message)
            } catch (e: Exception) {
                EditorMediaPasteItem.Failed(ImageInsertFailure.Unknown, e.message)
            }
        }
    }
}

internal class UnifiedDropController(
    private val onDragStateChanged: (DesktopDragOverlayState) -> Unit = {},
    private val onUnsupportedDrop: (List<File>) -> Unit = {},
    private val onFilesDropped: (ClassifiedDroppedFiles) -> Unit,
) {
    fun handleDrag(
        isFileListSupported: Boolean,
        readFiles: () -> List<File>?,
        acceptDrag: () -> Unit,
        rejectDrag: () -> Unit,
    ) {
        if (!isFileListSupported) {
            rejectDrag()
            onDragStateChanged(DesktopDragOverlayState.Hidden)
            return
        }
        val files = runCatching(readFiles).getOrNull()
        if (files != null && files.isNotEmpty()) {
            val kind = classifyDroppedFiles(files).dropKind
            if (kind == null) {
                rejectDrag()
                onDragStateChanged(DesktopDragOverlayState.Hidden)
                return
            }
            acceptDrag()
            onDragStateChanged(DesktopDragOverlayState.Active(kind))
            return
        }
        acceptDrag()
        onDragStateChanged(DesktopDragOverlayState.Active(DesktopDropKind.Generic))
    }

    fun handleDragExit() {
        onDragStateChanged(DesktopDragOverlayState.Hidden)
    }

    fun handleDrop(
        isFileListSupported: Boolean,
        readFiles: () -> List<File>,
        acceptDrop: () -> Unit,
        rejectDrop: () -> Unit,
        dropComplete: (Boolean) -> Unit,
    ) {
        try {
            if (!isFileListSupported) {
                rejectDrop()
                return
            }
            acceptDrop()
            val dropped = runCatching(readFiles).getOrDefault(emptyList())
            val classified = classifyDroppedFiles(dropped)
            if (classified.hasSupportedFiles) {
                onFilesDropped(classified)
                dropComplete(true)
            } else {
                onUnsupportedDrop(classified.unsupportedFiles)
                dropComplete(false)
            }
        } finally {
            onDragStateChanged(DesktopDragOverlayState.Hidden)
        }
    }
}

internal class UnifiedDropTargetListener(
    onDragStateChanged: (DesktopDragOverlayState) -> Unit = {},
    onUnsupportedDrop: (List<File>) -> Unit = {},
    onFilesDropped: (ClassifiedDroppedFiles) -> Unit,
) : DropTargetAdapter() {
    private val controller = UnifiedDropController(
        onDragStateChanged = onDragStateChanged,
        onUnsupportedDrop = onUnsupportedDrop,
        onFilesDropped = onFilesDropped,
    )

    override fun dragEnter(event: DropTargetDragEvent) {
        delegateDrag(event)
    }

    override fun dragOver(event: DropTargetDragEvent) {
        delegateDrag(event)
    }

    override fun dragExit(event: DropTargetEvent) {
        controller.handleDragExit()
    }

    override fun drop(event: DropTargetDropEvent) {
        controller.handleDrop(
            isFileListSupported = event.isDataFlavorSupported(DataFlavor.javaFileListFlavor),
            readFiles = {
                val raw = event.transferable.getTransferData(DataFlavor.javaFileListFlavor)
                (raw as? List<*>)?.filterIsInstance<File>().orEmpty()
            },
            acceptDrop = { event.acceptDrop(DnDConstants.ACTION_COPY) },
            rejectDrop = { event.rejectDrop() },
            dropComplete = { success -> event.dropComplete(success) },
        )
    }

    private fun delegateDrag(event: DropTargetDragEvent) {
        controller.handleDrag(
            isFileListSupported = event.isDataFlavorSupported(DataFlavor.javaFileListFlavor),
            readFiles = {
                val raw = event.transferable.getTransferData(DataFlavor.javaFileListFlavor)
                (raw as? List<*>)?.filterIsInstance<File>()
            },
            acceptDrag = { event.acceptDrag(DnDConstants.ACTION_COPY) },
            rejectDrag = { event.rejectDrag() },
        )
    }
}

fun installUnifiedDropTarget(
    component: Component,
    onDragStateChanged: (DesktopDragOverlayState) -> Unit = {},
    onUnsupportedDrop: (List<File>) -> Unit = {},
    onFilesDropped: (ClassifiedDroppedFiles) -> Unit,
): () -> Unit {
    val previous = component.dropTarget
    val listener = UnifiedDropTargetListener(
        onDragStateChanged = onDragStateChanged,
        onUnsupportedDrop = onUnsupportedDrop,
        onFilesDropped = onFilesDropped,
    )
    val target = DropTarget(component, DnDConstants.ACTION_COPY, listener, true)
    component.dropTarget = target
    return {
        onDragStateChanged(DesktopDragOverlayState.Hidden)
        if (component.dropTarget === target) {
            component.dropTarget = previous
        }
    }
}
