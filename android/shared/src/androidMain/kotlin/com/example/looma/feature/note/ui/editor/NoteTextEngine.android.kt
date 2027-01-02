package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentListener
import io.github.rosemoe.sora.text.UndoManager

internal class SoraTextEngine(initialText: String) : NoteTextEngine {
    val content: Content = Content(initialText)

    private var onMutated: ((TextEditDelta?) -> Unit)? = null
    private var isolateNextEdit: Boolean = false

    init {
        content.addContentListener(object : ContentListener {
            override fun beforeReplace(content: Content) = Unit

            override fun afterInsert(
                content: Content,
                startLine: Int,
                startColumn: Int,
                endLine: Int,
                endColumn: Int,
                insertedContent: CharSequence,
            ) {
                val start = content.indexer.getCharIndex(startLine, startColumn)
                onMutated?.invoke(
                    TextEditDelta(
                        start = start,
                        deletedLength = 0,
                        insertedText = insertedContent.toString(),
                    ),
                )
            }

            override fun afterDelete(
                content: Content,
                startLine: Int,
                startColumn: Int,
                endLine: Int,
                endColumn: Int,
                deletedContent: CharSequence,
            ) {
                val start = content.indexer.getCharIndex(startLine, startColumn)
                onMutated?.invoke(
                    TextEditDelta(
                        start = start,
                        deletedLength = deletedContent.length,
                        insertedText = "",
                    ),
                )
            }
        })
    }

    override val length: Int get() = content.length
    override val canUndo: Boolean get() = content.canUndo()
    override val canRedo: Boolean get() = content.canRedo()

    override fun snapshot(): String = content.toString()

    override fun substring(start: Int, end: Int): String {
        val from = minOf(start, end).coerceIn(0, content.length)
        val to = maxOf(start, end).coerceIn(0, content.length)
        if (from == to) return ""
        return content.subSequence(from, to).toString()
    }

    override fun charAt(index: Int): Char = content[index]

    override fun replace(start: Int, end: Int, replacement: String, isolateUndo: Boolean) {
        val from = minOf(start, end).coerceIn(0, content.length)
        val to = maxOf(start, end).coerceIn(0, content.length)
        val shouldBreakMerge = isolateUndo || isolateNextEdit
        if (!shouldBreakMerge) {
            content.replace(from, to, replacement)
            return
        }
        val previousMergeLimit = UndoManager.getMergeTimeLimit()
        UndoManager.setMergeTimeLimit(0L)
        if (isolateUndo) {
            content.beginBatchEdit()
        }
        try {
            content.replace(from, to, replacement)
        } finally {
            if (isolateUndo) {
                content.endBatchEdit()
            }
            UndoManager.setMergeTimeLimit(previousMergeLimit)
            isolateNextEdit = isolateUndo
        }
    }

    override fun undo(): Boolean {
        if (!content.canUndo()) return false
        content.undo()
        return true
    }

    override fun redo(): Boolean {
        if (!content.canRedo()) return false
        content.redo()
        return true
    }

    override fun readSelection(): TextRange =
        TextRange(content.cursor.left, content.cursor.right)

    override fun applySelection(range: TextRange) {
        applyCursorSelection(content, range)
    }

    override fun setOnMutated(listener: ((TextEditDelta?) -> Unit)?) {
        onMutated = listener
    }
}

actual fun createNoteTextEngine(initialText: String): NoteTextEngine =
    SoraTextEngine(initialText)

internal fun applyCursorSelection(content: Content, range: TextRange) {
    val from = minOf(range.start, range.end).coerceIn(0, content.length)
    val to = maxOf(range.start, range.end).coerceIn(0, content.length)
    val left = content.indexer.getCharPosition(from)
    val right = content.indexer.getCharPosition(to)
    content.cursor.setLeft(left.line, left.column)
    content.cursor.setRight(right.line, right.column)
}
