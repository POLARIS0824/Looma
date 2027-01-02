@file:OptIn(ExperimentalComposeUiApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.DeleteSurroundingTextCommand
import androidx.compose.ui.text.input.DeleteSurroundingTextInCodePointsCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.SetComposingRegionCommand
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.text.input.SetSelectionCommand
import androidx.compose.ui.text.input.TextEditingScope
import androidx.compose.ui.text.input.TextEditorState
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class DesktopImeComposition(
    val anchor: Int,
    val text: String,
    val cursor: Int,
)

class DesktopImeController(
    private val buffer: NoteBuffer,
    private val viewport: DesktopEditorViewport,
    private val onCompositionMutated: () -> Unit = {},
) {
    var composition by mutableStateOf<DesktopImeComposition?>(null)
        private set

    var sessionGeneration by mutableIntStateOf(0)
        private set

    private var isFlushingComposition = false

    val hasActiveComposition: Boolean
        get() = composition?.text?.isNotEmpty() == true

    fun cancelComposition(): Boolean {
        val hadActive = composition != null
        if (hadActive) {
            composition = null
            sessionGeneration++
            onCompositionMutated()
        }
        return hadActive
    }

    fun flushComposition() {
        if (isFlushingComposition) return
        val active = composition ?: return
        isFlushingComposition = true
        try {
            composition = null
            sessionGeneration++
            if (active.text.isNotEmpty()) {
                val anchor = active.anchor.coerceIn(0, buffer.length)
                buffer.replaceRange(anchor, anchor, active.text)
                viewport.syncLayout()
            }
            onCompositionMutated()
        } finally {
            isFlushingComposition = false
        }
    }

    fun textEditorState(): TextEditorState = DesktopEditorTextEditorState(buffer, composition)

    fun edit(block: TextEditingScope.() -> Unit) {
        val scope = DesktopEditorTextEditingScope()
        scope.block()
        viewport.syncLayout()
        viewport.ensureOffsetVisible(buffer.selection.end)
        onCompositionMutated()
    }

    fun applyEditCommands(commands: List<EditCommand>) {
        if (commands.isEmpty()) return
        edit {
            for (command in commands) {
                when (command) {
                    is CommitTextCommand -> commitText(command.text, command.newCursorPosition)
                    is SetComposingTextCommand -> setComposingText(command.text, command.newCursorPosition)
                    is SetComposingRegionCommand -> setComposingRegion(command.start, command.end)
                    is FinishComposingTextCommand -> finishComposingText()
                    is SetSelectionCommand -> setSelection(command.start, command.end)
                    is DeleteSurroundingTextInCodePointsCommand ->
                        deleteSurroundingTextInCodePoints(command.lengthBeforeCursor, command.lengthAfterCursor)
                    is DeleteSurroundingTextCommand -> {
                        val sel = buffer.selection
                        val minSel = minOf(sel.start, sel.end)
                        val maxSel = maxOf(sel.start, sel.end)
                        val delStart = (minSel - command.lengthBeforeCursor).coerceAtLeast(0)
                        val delEnd = (maxSel + command.lengthAfterCursor).coerceAtMost(buffer.length)
                        composition = null
                        if (delStart < minSel) {
                            buffer.replaceRange(delStart, minSel, "")
                        }
                        val afterDelta = minSel - delStart
                        val adjustedMax = (maxSel - afterDelta).coerceIn(0, buffer.length)
                        val adjustedEnd = (delEnd - afterDelta).coerceIn(adjustedMax, buffer.length)
                        if (adjustedMax < adjustedEnd) {
                            buffer.replaceRange(adjustedMax, adjustedEnd, "")
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private inner class DesktopEditorTextEditingScope : TextEditingScope {
        override fun deleteSurroundingTextInCodePoints(lengthBeforeCursor: Int, lengthAfterCursor: Int) {
            composition = null
            val len = buffer.length
            val sel = buffer.selection
            val minSel = minOf(sel.start, sel.end).coerceIn(0, len)
            val maxSel = maxOf(sel.start, sel.end).coerceIn(0, len)
            var deleteStart = minSel
            repeat(lengthBeforeCursor.coerceAtLeast(0)) {
                deleteStart = previousCodePointOffset(buffer, deleteStart)
            }
            var deleteEnd = maxSel
            repeat(lengthAfterCursor.coerceAtLeast(0)) {
                deleteEnd = nextCodePointOffset(buffer, deleteEnd)
            }
            if (deleteEnd > maxSel) {
                buffer.replaceRange(maxSel, deleteEnd, "")
            }
            if (deleteStart < minSel) {
                buffer.replaceRange(deleteStart, minSel, "")
            }
        }

        override fun setSelection(start: Int, end: Int) {
            composition = null
            buffer.setSelection(TextRange(start.coerceIn(0, buffer.length), end.coerceIn(0, buffer.length)))
        }

        override fun commitText(text: CharSequence, newCursorPosition: Int) {
            val committed = text.toString()
            val active = composition
            if (active != null) {
                composition = null
                val anchor = active.anchor.coerceIn(0, buffer.length)
                if (committed.isNotEmpty()) {
                    val targetCursor = computeCommitCursor(anchor, committed.length, newCursorPosition)
                    buffer.replaceRange(anchor, anchor, committed, newSelection = TextRange(targetCursor))
                } else {
                    buffer.setSelection(TextRange(anchor))
                }
                return
            }
            val sel = buffer.selection
            val minSel = minOf(sel.start, sel.end).coerceIn(0, buffer.length)
            val maxSel = maxOf(sel.start, sel.end).coerceIn(0, buffer.length)
            if (committed.isNotEmpty()) {
                val targetCursor = computeCommitCursor(minSel, committed.length, newCursorPosition)
                buffer.replaceRange(minSel, maxSel, committed, newSelection = TextRange(targetCursor))
            } else if (minSel < maxSel) {
                buffer.replaceRange(minSel, maxSel, "")
            }
        }

        override fun setComposingRegion(start: Int, end: Int) {
            val existing = composition
            if (existing != null) {
                composition = null
                val existingAnchor = existing.anchor.coerceIn(0, buffer.length)
                if (existing.text.isNotEmpty()) {
                    buffer.replaceRange(existingAnchor, existingAnchor, existing.text)
                }
            }
            val from = minOf(start, end).coerceIn(0, buffer.length)
            val to = maxOf(start, end).coerceIn(0, buffer.length)
            if (from == to) {
                composition = null
                return
            }
            val regionText = buffer.substring(from, to)
            val currentSelectionEnd = buffer.selection.end.coerceIn(0, buffer.length)
            val cursorInRegion = (currentSelectionEnd - from).coerceIn(0, regionText.length)
            buffer.replaceRange(from, to, "", newSelection = TextRange(from))
            composition = DesktopImeComposition(
                anchor = from,
                text = regionText,
                cursor = cursorInRegion,
            )
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int) {
            val composing = text.toString()
            if (composing.isEmpty()) {
                composition = null
                return
            }
            val current = composition
            val anchor = if (current != null) {
                current.anchor.coerceIn(0, buffer.length)
            } else {
                val sel = buffer.selection
                val minSel = minOf(sel.start, sel.end).coerceIn(0, buffer.length)
                val maxSel = maxOf(sel.start, sel.end).coerceIn(0, buffer.length)
                if (minSel < maxSel) {
                    buffer.replaceRange(minSel, maxSel, "")
                }
                minSel.coerceIn(0, buffer.length)
            }
            val cursor = computeComposingCursor(composing.length, newCursorPosition)
            composition = DesktopImeComposition(
                anchor = anchor,
                text = composing,
                cursor = cursor,
            )
        }

        override fun finishComposingText() {
            val active = composition ?: return
            composition = null
            val anchor = active.anchor.coerceIn(0, buffer.length)
            if (active.text.isNotEmpty()) {
                buffer.replaceRange(anchor, anchor, active.text)
            }
        }
    }

    private fun computeCommitCursor(start: Int, insertedLength: Int, newCursorPosition: Int): Int {
        val raw = if (newCursorPosition > 0) {
            start + insertedLength + newCursorPosition - 1
        } else {
            start + newCursorPosition
        }
        return raw.coerceIn(0, buffer.length + insertedLength)
    }

    private fun computeComposingCursor(composingLength: Int, newCursorPosition: Int): Int {
        val raw = if (newCursorPosition > 0) {
            composingLength + newCursorPosition - 1
        } else {
            newCursorPosition
        }
        return raw.coerceIn(0, composingLength)
    }
}

private class DesktopEditorTextEditorState(
    private val buffer: NoteBuffer,
    activeComposition: DesktopImeComposition?,
) : TextEditorState {
    private val baseLength: Int = buffer.length
    private val compText: String = activeComposition?.text.orEmpty()
    private val compAnchor: Int = activeComposition?.anchor?.coerceIn(0, baseLength) ?: 0

    override val length: Int = baseLength + compText.length

    override val selection: TextRange = if (compText.isEmpty()) {
        buffer.selection
    } else {
        TextRange((compAnchor + (activeComposition?.cursor ?: 0)).coerceIn(0, length))
    }

    override val composition: TextRange? = if (compText.isEmpty()) {
        null
    } else {
        TextRange(compAnchor, compAnchor + compText.length)
    }

    override val text: String by lazy(LazyThreadSafetyMode.NONE) {
        if (compText.isEmpty()) {
            buffer.snapshot()
        } else {
            buildString(length) {
                if (compAnchor > 0) {
                    append(buffer.substring(0, compAnchor))
                }
                append(compText)
                if (compAnchor < baseLength) {
                    append(buffer.substring(compAnchor, baseLength))
                }
            }
        }
    }

    override fun get(index: Int): Char {
        if (index !in 0 until length) {
            throw IndexOutOfBoundsException("index=$index, length=$length")
        }
        if (compText.isEmpty()) return buffer.charAt(index)
        return when {
            index < compAnchor -> buffer.charAt(index)
            index < compAnchor + compText.length -> compText[index - compAnchor]
            else -> buffer.charAt(index - compText.length)
        }
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
        if (startIndex < 0 || endIndex > length || startIndex > endIndex) {
            throw IndexOutOfBoundsException("startIndex=$startIndex, endIndex=$endIndex, length=$length")
        }
        if (startIndex == endIndex) return ""
        if (compText.isEmpty()) return buffer.substring(startIndex, endIndex)
        val compEnd = compAnchor + compText.length
        return when {
            endIndex <= compAnchor -> buffer.substring(startIndex, endIndex)
            startIndex >= compEnd -> buffer.substring(startIndex - compText.length, endIndex - compText.length)
            else -> buildString(endIndex - startIndex) {
                if (startIndex < compAnchor) {
                    append(buffer.substring(startIndex, compAnchor))
                }
                val compSliceStart = (startIndex - compAnchor).coerceAtLeast(0)
                val compSliceEnd = (endIndex - compAnchor).coerceAtMost(compText.length)
                append(compText, compSliceStart, compSliceEnd)
                if (endIndex > compEnd) {
                    append(buffer.substring(compAnchor, endIndex - compText.length))
                }
            }
        }
    }

    override fun toString(): String = text
}

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.desktopTextInput(
    active: Boolean,
    isFocused: Boolean,
    imeController: DesktopImeController,
    sessionGeneration: Int,
    caretRectInLocal: () -> Rect,
    scrollOffsetY: () -> Int,
    textLayoutResult: () -> TextLayoutResult? = { null },
): Modifier = this then DesktopTextInputElement(
    active = active,
    isFocused = isFocused,
    imeController = imeController,
    sessionGeneration = sessionGeneration,
    caretRectInLocal = caretRectInLocal,
    scrollOffsetY = scrollOffsetY,
    textLayoutResult = textLayoutResult,
)

@OptIn(ExperimentalComposeUiApi::class)
private class DesktopTextInputElement(
    private val active: Boolean,
    private val isFocused: Boolean,
    private val imeController: DesktopImeController,
    private val sessionGeneration: Int,
    private val caretRectInLocal: () -> Rect,
    private val scrollOffsetY: () -> Int,
    private val textLayoutResult: () -> TextLayoutResult?,
) : ModifierNodeElement<DesktopTextInputNode>() {
    override fun create(): DesktopTextInputNode = DesktopTextInputNode(
        active = active,
        isFocused = isFocused,
        imeController = imeController,
        sessionGeneration = sessionGeneration,
        caretRectInLocal = caretRectInLocal,
        scrollOffsetY = scrollOffsetY,
        textLayoutResult = textLayoutResult,
    )

    override fun update(node: DesktopTextInputNode) {
        node.update(
            active = active,
            isFocused = isFocused,
            imeController = imeController,
            sessionGeneration = sessionGeneration,
            caretRectInLocal = caretRectInLocal,
            scrollOffsetY = scrollOffsetY,
            textLayoutResult = textLayoutResult,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "desktopTextInput"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DesktopTextInputElement) return false
        return active == other.active &&
            isFocused == other.isFocused &&
            imeController === other.imeController &&
            sessionGeneration == other.sessionGeneration &&
            caretRectInLocal == other.caretRectInLocal &&
            scrollOffsetY == other.scrollOffsetY &&
            textLayoutResult == other.textLayoutResult
    }

    override fun hashCode(): Int {
        var result = active.hashCode()
        result = 31 * result + isFocused.hashCode()
        result = 31 * result + imeController.hashCode()
        result = 31 * result + sessionGeneration
        result = 31 * result + caretRectInLocal.hashCode()
        result = 31 * result + scrollOffsetY.hashCode()
        result = 31 * result + textLayoutResult.hashCode()
        return result
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class DesktopTextInputNode(
    private var active: Boolean,
    private var isFocused: Boolean,
    private var imeController: DesktopImeController,
    private var sessionGeneration: Int,
    private var caretRectInLocal: () -> Rect,
    private var scrollOffsetY: () -> Int,
    private var textLayoutResult: () -> TextLayoutResult?,
) : Modifier.Node(), PlatformTextInputModifierNode, GlobalPositionAwareModifierNode {
    private var sessionJob: Job? = null
    private var rootPosition: Offset = Offset.Zero
    private var nodeSize: IntSize = IntSize.Zero

    override fun onAttach() {
        syncSession(forceRestart = false)
    }

    override fun onDetach() {
        stopSession()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            rootPosition = coordinates.positionInRoot()
            nodeSize = coordinates.size
        }
    }

    fun update(
        active: Boolean,
        isFocused: Boolean,
        imeController: DesktopImeController,
        sessionGeneration: Int,
        caretRectInLocal: () -> Rect,
        scrollOffsetY: () -> Int,
        textLayoutResult: () -> TextLayoutResult?,
    ) {
        val controllerChanged = this.imeController !== imeController
        val generationChanged = this.sessionGeneration != sessionGeneration
        this.active = active
        this.isFocused = isFocused
        this.imeController = imeController
        this.sessionGeneration = sessionGeneration
        this.caretRectInLocal = caretRectInLocal
        this.scrollOffsetY = scrollOffsetY
        this.textLayoutResult = textLayoutResult
        if (isAttached) {
            syncSession(forceRestart = controllerChanged || generationChanged)
        }
    }

    private fun syncSession(forceRestart: Boolean) {
        val shouldRun = active && isFocused
        if (!shouldRun) {
            stopSession()
            return
        }
        if (forceRestart) {
            sessionJob?.cancel()
            sessionJob = null
        }
        if (sessionJob?.isActive == true) return
        val controller = imeController
        sessionJob = coroutineScope.launch {
            establishTextInputSession {
                val request = object : PlatformTextInputMethodRequest {
                    override val value: () -> TextFieldValue = {
                        val s = controller.textEditorState()
                        TextFieldValue(
                            text = s.text,
                            selection = s.selection,
                            composition = s.composition,
                        )
                    }

                    override val state: TextEditorState
                        get() = controller.textEditorState()

                    override val imeOptions: ImeOptions = ImeOptions(
                        singleLine = false,
                        imeAction = ImeAction.Default,
                    )

                    override val onEditCommand: (List<EditCommand>) -> Unit = { commands ->
                        controller.applyEditCommands(commands)
                    }

                    override val onImeAction: (ImeAction) -> Unit = {}

                    override val textLayoutResult: () -> TextLayoutResult? = {
                        this@DesktopTextInputNode.textLayoutResult()
                    }

                    override val focusedRectInRoot: () -> Rect? = {
                        caretRectInLocal().translate(rootPosition)
                    }

                    override val textFieldRectInRoot: () -> Rect? = {
                        Rect(rootPosition, Size(nodeSize.width.toFloat(), nodeSize.height.toFloat()))
                    }

                    override val textClippingRectInRoot: () -> Rect? = {
                        Rect(rootPosition, Size(nodeSize.width.toFloat(), nodeSize.height.toFloat()))
                    }

                    override val unclippedTextOffsetInRoot: () -> Offset? = {
                        Offset(rootPosition.x, rootPosition.y - scrollOffsetY())
                    }

                    override val editText: (block: TextEditingScope.() -> Unit) -> Unit = { block ->
                        controller.edit(block)
                    }
                }
                startInputMethod(request)
            }
        }
    }

    private fun stopSession() {
        sessionJob?.cancel()
        sessionJob = null
    }
}
