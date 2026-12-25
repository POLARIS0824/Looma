package com.example.looma.feature.note.ui.editor

import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.text.TextRange
import io.github.rosemoe.sora.event.LayoutStateChangeEvent
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.util.IntPair
import io.github.rosemoe.sora.widget.CodeEditor

private enum class SoraLayoutPhase {
    Unbound,
    LayoutBusy,
    Ready,
}

internal class SoraEditorViewport(
    val editor: CodeEditor,
    private val controller: NoteEditorController,
) : EditorViewport {
    private val content: Content = (controller.buffer.engine as SoraTextEngine).content
    private var phase: SoraLayoutPhase = SoraLayoutPhase.Unbound
    private var subscriptions: List<SubscriptionReceipt<*>> = emptyList()
    private var layoutChangeListener: View.OnLayoutChangeListener? = null

    override val isLayoutReady: Boolean
        get() = phase == SoraLayoutPhase.Ready

    override val isContentBound: Boolean
        get() = phase != SoraLayoutPhase.Unbound

    override val scrollOffsetY: Int
        get() = editor.offsetY

    override val scrollMaxY: Int
        get() = editor.scrollMaxY

    override val viewportHeightPx: Int
        get() = editor.height

    fun bind(onScrollChanged: (offsetY: Int) -> Unit) {
        if (layoutChangeListener != null) {
            controller.attach(this, onScrollChanged)
            bindContentIfReady()
            refreshLayoutReady()
            return
        }
        subscriptions = listOf(
            editor.subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
                controller.buffer.onSelectionChanged(TextRange(event.left.index, event.right.index))
            },
            editor.subscribeEvent(ScrollEvent::class.java) { event, _ ->
                controller.onViewportScrollChanged(
                    viewport = this,
                    bodyY = event.endY,
                    holdingScrollbar = editor.eventHandler.holdVerticalScrollBar(),
                )
            },
            editor.subscribeEvent(LayoutStateChangeEvent::class.java) { event, _ ->
                if (event.isLayoutBusy) {
                    if (phase != SoraLayoutPhase.Unbound) {
                        phase = SoraLayoutPhase.LayoutBusy
                        controller.onViewportLayoutChanged(this, isReady = false)
                    }
                } else {
                    refreshLayoutReady(fromLayoutComplete = true)
                }
            },
        )
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (editor.width > 0 && editor.height > 0) {
                bindContentIfReady()
                refreshLayoutReady()
                controller.syncScrollMetrics()
            }
        }
        layoutChangeListener = listener
        editor.addOnLayoutChangeListener(listener)
        controller.attach(this, onScrollChanged)
        if (editor.width > 0 && editor.height > 0) {
            bindContentIfReady()
            refreshLayoutReady()
        }
    }

    fun unbind() {
        layoutChangeListener?.let { editor.removeOnLayoutChangeListener(it) }
        layoutChangeListener = null
        subscriptions.forEach { it.unsubscribe() }
        subscriptions = emptyList()
        phase = SoraLayoutPhase.Unbound
        controller.detach(this)
    }

    private fun bindContentIfReady() {
        if (phase != SoraLayoutPhase.Unbound || editor.width <= 0) return
        val needsWordwrapLayout = editor.text !== content && editor.isWordwrap
        phase = SoraLayoutPhase.LayoutBusy
        controller.onViewportLayoutChanged(this, isReady = false)
        if (editor.text !== content) {
            editor.setText(content)
        }
        applySelectionToEditor(controller.buffer.selection, makePositionVisible = false)
        if (!needsWordwrapLayout) {
            refreshLayoutReady(fromLayoutComplete = true)
        }
    }

    private fun refreshLayoutReady(fromLayoutComplete: Boolean = false) {
        if (phase == SoraLayoutPhase.Unbound) return
        if (phase == SoraLayoutPhase.LayoutBusy && !fromLayoutComplete) return
        if (editor.width > 0 && editor.height > 0 && editor.layout != null && editor.layout.rowCount > 0) {
            phase = SoraLayoutPhase.Ready
            controller.onViewportLayoutChanged(this, isReady = true)
        }
    }

    override fun beforeExternalEdit() {
        if (isContentBound && editor.hasComposingText()) {
            editor.restartInput()
        }
    }

    override fun applySelection(range: TextRange, makePositionVisible: Boolean) {
        if (isContentBound) {
            applySelectionToEditor(range, makePositionVisible)
            editor.notifyIMEExternalCursorChange()
        } else {
            applyCursorSelection(content, range)
        }
    }

    override fun undo(): Boolean {
        if (!isContentBound) return false
        editor.undo()
        return true
    }

    override fun redo(): Boolean {
        if (!isContentBound) return false
        editor.redo()
        return true
    }

    override fun requestFocus() {
        editor.requestFocus()
        editor.context.getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(editor, 0)
    }

    override fun clearFocus() {
        if (editor.hasFocus()) {
            editor.clearFocus()
        }
    }

    override fun captureScrollPosition(headerOffsetPx: Float): EditScrollPosition? {
        val layout = editor.layout ?: return null
        val offsetY = editor.offsetY.coerceAtLeast(0)
        val packed = layout.getCharPositionForLayoutOffset(0f, offsetY.toFloat())
        val line = IntPair.getFirst(packed).coerceIn(0, (content.lineCount - 1).coerceAtLeast(0))
        val col = IntPair.getSecond(packed).coerceIn(0, content.getColumnCount(line))
        val sourceOffset = content.indexer.getCharIndex(line, col)
        return EditScrollPosition(sourceOffset = sourceOffset, atTop = offsetY == 0 && headerOffsetPx == 0f)
    }

    override fun scrollToY(y: Int): Int {
        val target = y.coerceIn(0, editor.scrollMaxY.coerceAtLeast(0))
        editor.scroller.forceFinished(true)
        editor.scroller.startScroll(0, target, 0, 0, 0)
        editor.scroller.abortAnimation()
        editor.invalidate()
        return target
    }

    override fun verticalTopFor(offset: Int): Float {
        val layout = editor.layout ?: return 0f
        val pos = content.indexer.getCharPosition(offset.coerceIn(0, content.length))
        val coords = layout.getCharLayoutOffset(pos.line, pos.column)
        return (coords[0] - editor.rowHeight).coerceAtLeast(0f)
    }

    override fun verticalBottomFor(offset: Int): Float {
        val layout = editor.layout ?: return 0f
        val pos = content.indexer.getCharPosition(offset.coerceIn(0, content.length))
        val coords = layout.getCharLayoutOffset(pos.line, pos.column)
        return coords[0]
    }

    private fun applySelectionToEditor(range: TextRange, makePositionVisible: Boolean) {
        val left = content.indexer.getCharPosition(minOf(range.start, range.end).coerceIn(0, content.length))
        val right = content.indexer.getCharPosition(maxOf(range.start, range.end).coerceIn(0, content.length))
        if (left.line == right.line && left.column == right.column) {
            editor.setSelection(left.line, left.column, makePositionVisible)
        } else {
            editor.setSelectionRegion(left.line, left.column, right.line, right.column, makePositionVisible)
        }
    }
}
