package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.core.note.normalizeLineEndings

class PieceTableTextEngine(
    initialText: String = "",
    private val coalesceWindowMs: Long = DEFAULT_COALESCE_WINDOW_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : NoteTextEngine {
    private enum class BufferKind { Original, Add }

    private data class Piece(
        val kind: BufferKind,
        val start: Int,
        val length: Int,
    )

    private data class UndoEntry(
        val start: Int,
        val deleted: String,
        val inserted: String,
        val beforeSelection: TextRange,
        val afterSelection: TextRange,
        val timestampMs: Long,
        val coalesceable: Boolean,
    )

    private val original: String = normalizeLineEndings(initialText)
    private val addBuffer = StringBuilder()
    private val pieces = mutableListOf<Piece>()
    private val undoStack = mutableListOf<UndoEntry>()
    private val redoStack = mutableListOf<UndoEntry>()

    private var currentLength: Int = original.length
    private var selection: TextRange = TextRange.Zero
    private var onMutated: ((TextEditDelta?) -> Unit)? = null

    init {
        if (original.isNotEmpty()) {
            pieces.add(Piece(BufferKind.Original, 0, original.length))
        }
    }

    override val length: Int get() = currentLength
    override val canUndo: Boolean get() = undoStack.isNotEmpty()
    override val canRedo: Boolean get() = redoStack.isNotEmpty()

    override fun snapshot(): String {
        if (currentLength == 0) return ""
        val result = StringBuilder(currentLength)
        for (piece in pieces) {
            appendPiece(result, piece, 0, piece.length)
        }
        return result.toString()
    }

    override fun substring(start: Int, end: Int): String {
        val from = minOf(start, end).coerceIn(0, currentLength)
        val to = maxOf(start, end).coerceIn(0, currentLength)
        if (from == to) return ""
        val result = StringBuilder(to - from)
        var offset = 0
        for (piece in pieces) {
            val pieceEnd = offset + piece.length
            if (pieceEnd > from && offset < to) {
                val localStart = (from - offset).coerceAtLeast(0)
                val localEnd = (to - offset).coerceAtMost(piece.length)
                appendPiece(result, piece, localStart, localEnd)
            }
            offset = pieceEnd
            if (offset >= to) break
        }
        return result.toString()
    }

    override fun charAt(index: Int): Char {
        if (index !in 0 until currentLength) {
            throw IndexOutOfBoundsException("index=$index, length=$currentLength")
        }
        var offset = 0
        for (piece in pieces) {
            val pieceEnd = offset + piece.length
            if (index < pieceEnd) {
                val localIndex = index - offset
                return when (piece.kind) {
                    BufferKind.Original -> original[piece.start + localIndex]
                    BufferKind.Add -> addBuffer[piece.start + localIndex]
                }
            }
            offset = pieceEnd
        }
        throw IndexOutOfBoundsException("index=$index, length=$currentLength")
    }

    override fun replace(start: Int, end: Int, replacement: String, isolateUndo: Boolean) {
        val normalized = normalizeLineEndings(replacement)
        val from = minOf(start, end).coerceIn(0, currentLength)
        val to = maxOf(start, end).coerceIn(0, currentLength)
        if (from == to && normalized.isEmpty()) return

        val deleted = substring(from, to)
        val beforeSelection = selection
        applyRawReplace(from, to, normalized)
        val afterSelection = TextRange(from + normalized.length)
        selection = afterSelection

        val now = nowMs()
        val coalesceable = !isolateUndo && isSingleTypingStep(deleted, normalized)
        val merged = if (coalesceable && undoStack.isNotEmpty()) {
            tryMerge(undoStack.last(), from, deleted, normalized, afterSelection, now)
        } else {
            null
        }

        if (merged != null) {
            undoStack[undoStack.lastIndex] = merged
        } else {
            undoStack.add(
                UndoEntry(
                    start = from,
                    deleted = deleted,
                    inserted = normalized,
                    beforeSelection = beforeSelection,
                    afterSelection = afterSelection,
                    timestampMs = now,
                    coalesceable = coalesceable,
                ),
            )
            if (undoStack.size > MAX_UNDO_STACK_SIZE) {
                undoStack.removeAt(0)
            }
        }
        redoStack.clear()
        onMutated?.invoke(
            TextEditDelta(
                start = from,
                deletedLength = to - from,
                insertedText = normalized,
            ),
        )
    }

    override fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val entry = undoStack.removeAt(undoStack.lastIndex)
        applyRawReplace(entry.start, entry.start + entry.inserted.length, entry.deleted)
        selection = clamped(entry.beforeSelection)
        redoStack.add(entry)
        onMutated?.invoke(
            TextEditDelta(
                start = entry.start,
                deletedLength = entry.inserted.length,
                insertedText = entry.deleted,
            ),
        )
        return true
    }

    override fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val entry = redoStack.removeAt(redoStack.lastIndex)
        applyRawReplace(entry.start, entry.start + entry.deleted.length, entry.inserted)
        selection = clamped(entry.afterSelection)
        undoStack.add(entry)
        onMutated?.invoke(
            TextEditDelta(
                start = entry.start,
                deletedLength = entry.deleted.length,
                insertedText = entry.inserted,
            ),
        )
        return true
    }

    override fun readSelection(): TextRange = selection

    override fun applySelection(range: TextRange) {
        selection = clamped(range)
    }

    override fun setOnMutated(listener: ((TextEditDelta?) -> Unit)?) {
        onMutated = listener
    }

    private fun tryMerge(
        previous: UndoEntry,
        from: Int,
        deleted: String,
        inserted: String,
        afterSelection: TextRange,
        now: Long,
    ): UndoEntry? {
        if (!previous.coalesceable) return null
        if (now - previous.timestampMs > coalesceWindowMs) return null
        if (previous.deleted.isEmpty() && deleted.isEmpty() && from == previous.start + previous.inserted.length) {
            return previous.copy(
                inserted = previous.inserted + inserted,
                afterSelection = afterSelection,
                timestampMs = now,
            )
        }
        if (previous.inserted.isEmpty() && inserted.isEmpty() && from + deleted.length == previous.start) {
            return previous.copy(
                start = from,
                deleted = deleted + previous.deleted,
                afterSelection = afterSelection,
                timestampMs = now,
            )
        }
        if (previous.inserted.isEmpty() && inserted.isEmpty() && from == previous.start) {
            return previous.copy(
                deleted = previous.deleted + deleted,
                afterSelection = afterSelection,
                timestampMs = now,
            )
        }
        return null
    }

    private fun isSingleTypingStep(deleted: String, inserted: String): Boolean {
        val singleInsert = deleted.isEmpty() && inserted.length == 1 && inserted[0] != '\n'
        val singleDelete = inserted.isEmpty() && deleted.length == 1 && deleted[0] != '\n'
        return singleInsert || singleDelete
    }

    private fun applyRawReplace(from: Int, to: Int, replacement: String) {
        val newPieces = ArrayList<Piece>(pieces.size + 2)
        val insertedPiece = if (replacement.isNotEmpty()) {
            val addStart = addBuffer.length
            addBuffer.append(replacement)
            Piece(BufferKind.Add, addStart, replacement.length)
        } else {
            null
        }
        var inserted = false
        var offset = 0
        for (piece in pieces) {
            val pieceEnd = offset + piece.length
            if (pieceEnd <= from) {
                appendOrCoalesce(newPieces, piece)
            } else if (offset >= to) {
                if (!inserted && insertedPiece != null) {
                    appendOrCoalesce(newPieces, insertedPiece)
                    inserted = true
                }
                appendOrCoalesce(newPieces, piece)
            } else {
                val leftLen = (from - offset).coerceAtLeast(0)
                if (leftLen > 0) {
                    appendOrCoalesce(newPieces, Piece(piece.kind, piece.start, leftLen))
                }
                if (!inserted && insertedPiece != null) {
                    appendOrCoalesce(newPieces, insertedPiece)
                    inserted = true
                }
                val rightSkip = (to - offset).coerceAtMost(piece.length)
                val rightLen = piece.length - rightSkip
                if (rightLen > 0) {
                    appendOrCoalesce(newPieces, Piece(piece.kind, piece.start + rightSkip, rightLen))
                }
            }
            offset = pieceEnd
        }
        if (!inserted && insertedPiece != null) {
            appendOrCoalesce(newPieces, insertedPiece)
        }
        pieces.clear()
        pieces.addAll(newPieces)
        currentLength = currentLength - (to - from) + replacement.length
    }

    private fun appendOrCoalesce(target: MutableList<Piece>, piece: Piece) {
        val last = target.lastOrNull()
        if (last != null && last.kind == piece.kind && last.start + last.length == piece.start) {
            target[target.lastIndex] = last.copy(length = last.length + piece.length)
        } else {
            target.add(piece)
        }
    }

    private fun appendPiece(builder: StringBuilder, piece: Piece, localStart: Int, localEnd: Int) {
        when (piece.kind) {
            BufferKind.Original -> builder.append(original, piece.start + localStart, piece.start + localEnd)
            BufferKind.Add -> builder.append(addBuffer, piece.start + localStart, piece.start + localEnd)
        }
    }

    private fun clamped(range: TextRange): TextRange =
        TextRange(range.start.coerceIn(0, currentLength), range.end.coerceIn(0, currentLength))

    companion object {
        const val DEFAULT_COALESCE_WINDOW_MS = 1_500L
        private const val MAX_UNDO_STACK_SIZE = 500
    }
}

actual fun createNoteTextEngine(initialText: String): NoteTextEngine =
    PieceTableTextEngine(initialText)
