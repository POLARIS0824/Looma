package com.example.looma.desktop

import com.example.looma.core.model.NoteId
import com.example.looma.core.note.NoteStore
import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SupportedMarkdownExtensions = setOf("md", "markdown")

fun filterImportableMarkdownFiles(files: List<File>): List<File> =
    files.filter { file ->
        file.isFile &&
            file.canRead() &&
            file.extension.lowercase() in SupportedMarkdownExtensions
    }

suspend fun importMarkdownFiles(
    files: List<File>,
    noteStore: NoteStore,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<NoteId> = withContext(ioDispatcher) {
    val importable = filterImportableMarkdownFiles(files)
    val imported = mutableListOf<NoteId>()
    for (file in importable) {
        val title = file.nameWithoutExtension.ifBlank { "Imported Note" }
        val content = file.readText(Charsets.UTF_8)
        val created = noteStore.create(title = title, content = content)
        imported += created.id
    }
    imported
}

fun installMarkdownDropTarget(
    component: Component,
    onFilesDropped: (List<File>) -> Unit,
): () -> Unit {
    val previous = component.dropTarget
    val listener = object : DropTargetAdapter() {
        override fun drop(event: DropTargetDropEvent) {
            if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                event.rejectDrop()
                return
            }
            event.acceptDrop(DnDConstants.ACTION_COPY)
            val dropped = runCatching {
                val raw = event.transferable.getTransferData(DataFlavor.javaFileListFlavor)
                (raw as? List<*>)?.filterIsInstance<File>().orEmpty()
            }.getOrDefault(emptyList())
            val importable = filterImportableMarkdownFiles(dropped)
            if (importable.isNotEmpty()) {
                onFilesDropped(importable)
                event.dropComplete(true)
            } else {
                event.dropComplete(false)
            }
        }
    }
    val target = DropTarget(component, DnDConstants.ACTION_COPY, listener, true)
    component.dropTarget = target
    return {
        if (component.dropTarget === target) {
            component.dropTarget = previous
        }
    }
}
