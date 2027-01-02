package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.example.looma.core.note.normalizeLineEndings
import com.example.looma.feature.note.domain.MarkdownCommand
import com.example.looma.feature.note.domain.MarkdownEditing
import com.example.looma.feature.note.domain.TextEditRange
import com.example.looma.feature.note.domain.TextSelection
import com.example.looma.feature.note.domain.VersionedMarkdownTextSource

data class VersionedEditDelta(
    val fromVersion: Long,
    val toVersion: Long,
    val delta: TextEditDelta,
)

interface EditorBinding {
    fun beforeExternalEdit()
    fun applySelection(range: TextRange)
    fun undo(): Boolean
    fun redo(): Boolean
}

@Stable
class NoteBuffer(
    initialText: String = "",
    initialSelection: TextRange = TextRange.Zero,
    val engine: NoteTextEngine = createNoteTextEngine(normalizeLineEndings(initialText)),
) : VersionedMarkdownTextSource {
    var binding: EditorBinding? = null

    var onVersionChanged: ((Long) -> Unit)? = null

    override var version by mutableLongStateOf(0L)
        private set

    private val _selection = mutableStateOf(clampedRange(initialSelection, engine.length))
    val selection: TextRange get() = _selection.value

    var canUndo by mutableStateOf(false)
        private set

    var canRedo by mutableStateOf(false)
        private set

    var isEmpty by mutableStateOf(engine.length == 0)
        private set

    override val length: Int get() = engine.length

    private var cachedVersion: Long = if (initialText.isEmpty() && engine.length > 0) -1L else 0L
    private var cachedText: String = normalizeLineEndings(initialText)
    private val deltaHistory = ArrayDeque<VersionedEditDelta>()

    val lastDelta: VersionedEditDelta?
        get() = deltaHistory.lastOrNull()

    init {
        engine.applySelection(selection)
        engine.setOnMutated { delta -> onContentMutated(delta) }
    }

    fun snapshot(): String {
        if (cachedVersion != version) {
            cachedText = engine.snapshot()
            cachedVersion = version
        }
        return cachedText
    }

    override fun substring(start: Int, end: Int): String {
        val len = engine.length
        val from = minOf(start, end).coerceIn(0, len)
        val to = maxOf(start, end).coerceIn(0, len)
        if (from == to) return ""
        if (cachedVersion == version) {
            return cachedText.substring(from, to)
        }
        return engine.substring(from, to)
    }

    override fun charAt(index: Int): Char {
        if (cachedVersion == version) {
            return cachedText[index]
        }
        return engine.charAt(index)
    }

    override fun editRangesSince(sinceVersion: Long): List<TextEditRange>? =
        deltasSince(sinceVersion)?.map {
            TextEditRange(
                start = it.start,
                deletedLength = it.deletedLength,
                insertedLength = it.insertedText.length,
            )
        }

    fun deltasSince(sinceVersion: Long): List<TextEditDelta>? {
        val currentVersion = version
        if (sinceVersion == currentVersion) return emptyList()
        if (sinceVersion < 0L || sinceVersion > currentVersion) return null
        if (deltaHistory.isEmpty()) return null
        if (deltaHistory.first().fromVersion > sinceVersion) return null
        if (deltaHistory.last().toVersion != currentVersion) return null
        val result = ArrayList<TextEditDelta>((currentVersion - sinceVersion).toInt().coerceAtMost(MAX_DELTA_HISTORY))
        var expectedFrom = sinceVersion
        for (entry in deltaHistory) {
            if (entry.toVersion <= sinceVersion) continue
            if (entry.fromVersion != expectedFrom) return null
            result.add(entry.delta)
            expectedFrom = entry.toVersion
        }
        return if (expectedFrom == currentVersion) result else null
    }

    fun replaceRange(
        start: Int,
        end: Int,
        replacement: String,
        newSelection: TextRange? = null,
        isolateUndo: Boolean = false,
    ) {
        binding?.beforeExternalEdit()
        replaceRangeInternal(
            start = start,
            end = end,
            replacement = replacement,
            newSelection = newSelection,
            isolateUndo = isolateUndo,
        )
    }

    fun insertAtSelection(text: String, isolateUndo: Boolean = false) {
        binding?.beforeExternalEdit()
        val current = selection
        replaceRangeInternal(
            start = minOf(current.start, current.end),
            end = maxOf(current.start, current.end),
            replacement = text,
            isolateUndo = isolateUndo,
        )
    }

    fun apply(command: MarkdownCommand) {
        binding?.beforeExternalEdit()
        val caret = selection
        val edit = MarkdownEditing.replacement(command, snapshot(), TextSelection(caret.start, caret.end))
        replaceRangeInternal(
            start = edit.from,
            end = edit.to,
            replacement = edit.replacement,
            newSelection = TextRange(edit.selection.start, edit.selection.end),
            isolateUndo = true,
        )
    }

    private fun replaceRangeInternal(
        start: Int,
        end: Int,
        replacement: String,
        newSelection: TextRange? = null,
        isolateUndo: Boolean = false,
    ) {
        val normalized = normalizeLineEndings(replacement)
        val from = minOf(start, end).coerceIn(0, engine.length)
        val to = maxOf(start, end).coerceIn(0, engine.length)
        engine.replace(from, to, normalized, isolateUndo = isolateUndo)
        setSelection(newSelection ?: TextRange(from + normalized.length))
    }

    fun setSelection(range: TextRange) {
        val target = clampedRange(range, engine.length)
        _selection.value = target
        val currentBinding = binding
        if (currentBinding != null) {
            currentBinding.applySelection(target)
        } else {
            engine.applySelection(target)
        }
    }

    fun onSelectionChanged(range: TextRange) {
        _selection.value = clampedRange(range, engine.length)
    }

    fun undo() {
        if (!canUndo) return
        if (binding?.undo() != true) {
            engine.undo()
        }
        syncFromEngine()
    }

    fun redo() {
        if (!canRedo) return
        if (binding?.redo() != true) {
            engine.redo()
        }
        syncFromEngine()
    }

    private fun onContentMutated(delta: TextEditDelta?) {
        val previousVersion = version
        version++
        if (delta != null) {
            deltaHistory.addLast(
                VersionedEditDelta(
                    fromVersion = previousVersion,
                    toVersion = version,
                    delta = delta,
                ),
            )
            while (deltaHistory.size > MAX_DELTA_HISTORY) {
                deltaHistory.removeFirst()
            }
        } else {
            deltaHistory.clear()
        }
        syncFromEngine()
        onVersionChanged?.invoke(version)
    }

    private fun syncFromEngine() {
        isEmpty = engine.length == 0
        canUndo = engine.canUndo
        canRedo = engine.canRedo
        _selection.value = clampedRange(engine.readSelection(), engine.length)
    }

    companion object {
        private const val MAX_DELTA_HISTORY = 128
    }
}

private fun clampedRange(range: TextRange, length: Int): TextRange =
    TextRange(range.start.coerceIn(0, length), range.end.coerceIn(0, length))
