package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.example.looma.feature.note.domain.MarkdownCommand
import com.example.looma.feature.note.domain.MarkdownEditing
import com.example.looma.feature.note.domain.TextSelection
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentListener

// 草稿正文的唯一变更入口

internal interface EditorBinding {
    fun beforeExternalEdit()
    fun applySelection(range: TextRange)
    fun undo(): Boolean
    fun redo(): Boolean
}

@Stable
internal class NoteBuffer(
    initialText: String = "",
    initialSelection: TextRange = TextRange.Zero,
) {
    val content: Content = Content(initialText)

    var binding: EditorBinding? = null

    internal var onVersionChanged: ((Long) -> Unit)? = null

    var version by mutableLongStateOf(0L)
        private set

    private val _selection = mutableStateOf(clampedRange(initialSelection, initialText.length))
    val selection: TextRange get() = _selection.value

    var canUndo by mutableStateOf(false)
        private set

    var canRedo by mutableStateOf(false)
        private set

    var isEmpty by mutableStateOf(initialText.isEmpty())
        private set

    val length: Int get() = content.length

    private var cachedVersion: Long = 0L
    private var cachedText: String = initialText

    init {
        applyCursorSelection(content, selection)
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
                onContentMutated()
            }

            override fun afterDelete(
                content: Content,
                startLine: Int,
                startColumn: Int,
                endLine: Int,
                endColumn: Int,
                deletedContent: CharSequence,
            ) {
                onContentMutated()
            }
        })
    }

    fun snapshot(): String {
        if (cachedVersion != version) {
            cachedText = content.toString()
            cachedVersion = version
        }
        return cachedText
    }

    fun replaceRange(
        start: Int,
        end: Int,
        replacement: String,
        newSelection: TextRange? = null,
    ) {
        binding?.beforeExternalEdit()
        val from = minOf(start, end).coerceIn(0, content.length)
        val to = maxOf(start, end).coerceIn(0, content.length)
        content.replace(from, to, replacement)
        setSelection(newSelection ?: TextRange(from + replacement.length))
    }

    fun insertAtSelection(text: String) {
        val current = selection
        replaceRange(minOf(current.start, current.end), maxOf(current.start, current.end), text)
    }

    fun apply(command: MarkdownCommand) {
        val caret = selection
        val edit = MarkdownEditing.replacement(command, snapshot(), TextSelection(caret.start, caret.end))
        replaceRange(
            start = edit.from,
            end = edit.to,
            replacement = edit.replacement,
            newSelection = TextRange(edit.selection.start, edit.selection.end),
        )
    }

    fun setSelection(range: TextRange) {
        val target = clampedRange(range, content.length)
        _selection.value = target
        val currentBinding = binding
        if (currentBinding != null) {
            currentBinding.applySelection(target)
        } else {
            applyCursorSelection(content, target)
        }
    }

    fun onSelectionChanged(range: TextRange) {
        _selection.value = clampedRange(range, content.length)
    }

    fun undo() {
        if (!canUndo) return
        if (binding?.undo() != true) {
            content.undo()
        }
        syncFromContent()
    }

    fun redo() {
        if (!canRedo) return
        if (binding?.redo() != true) {
            content.redo()
        }
        syncFromContent()
    }

    private fun onContentMutated() {
        version++
        syncFromContent()
        onVersionChanged?.invoke(version)
    }

    private fun syncFromContent() {
        isEmpty = content.length == 0
        canUndo = content.canUndo()
        canRedo = content.canRedo()
        _selection.value = readCursorRange(content)
    }
}

private fun clampedRange(range: TextRange, length: Int): TextRange =
    TextRange(range.start.coerceIn(0, length), range.end.coerceIn(0, length))

private fun readCursorRange(content: Content): TextRange =
    TextRange(content.cursor.left, content.cursor.right)

internal fun applyCursorSelection(content: Content, range: TextRange) {
    val from = minOf(range.start, range.end).coerceIn(0, content.length)
    val to = maxOf(range.start, range.end).coerceIn(0, content.length)
    val left = content.indexer.getCharPosition(from)
    val right = content.indexer.getCharPosition(to)
    content.cursor.setLeft(left.line, left.column)
    content.cursor.setRight(right.line, right.column)
}
