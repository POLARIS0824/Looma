package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import kotlin.math.roundToInt

class DesktopEditorViewport(
    private val controller: NoteEditorController,
    val layout: DesktopEditorLayout,
    private val onRequestFocus: () -> Unit = {},
    private val onClearFocus: () -> Unit = {},
    private val onFlushComposition: () -> Unit = {},
    private val onCancelComposition: () -> Unit = {},
) : EditorViewport {
    private var _scrollOffsetY by mutableIntStateOf(0)
    private var _viewportWidthPx by mutableIntStateOf(0)
    private var _viewportHeightPx by mutableIntStateOf(0)
    private var _layoutRevision by mutableIntStateOf(0)
    private var bound: Boolean = false

    override val isLayoutReady: Boolean
        get() = bound && _viewportWidthPx > 0 && _viewportHeightPx > 0 && layout.isReady

    override val isContentBound: Boolean
        get() = bound

    override val scrollOffsetY: Int
        get() = _scrollOffsetY

    override val scrollMaxY: Int
        get() = (layout.totalHeightPx - _viewportHeightPx).coerceAtLeast(0f).roundToInt()

    override val viewportHeightPx: Int
        get() = _viewportHeightPx

    val viewportWidthPx: Int
        get() = _viewportWidthPx

    val layoutRevision: Int
        get() = _layoutRevision

    fun bind(onScrollChanged: (offsetY: Int) -> Unit) {
        bound = true
        controller.attach(this, onScrollChanged)
        syncLayout()
    }

    fun unbind() {
        bound = false
        controller.detach(this)
    }

    fun updateViewportSize(widthPx: Int, heightPx: Int) {
        if (widthPx == _viewportWidthPx && heightPx == _viewportHeightPx) return
        _viewportWidthPx = widthPx.coerceAtLeast(0)
        _viewportHeightPx = heightPx.coerceAtLeast(0)
        syncLayout()
    }

    fun updateMeasurer(measurer: DesktopParagraphMeasurer) {
        layout.updateMeasurer(measurer)
        syncLayout()
    }

    fun syncLayout() {
        if (!bound || _viewportWidthPx <= 0) return
        val buffer = controller.buffer
        if (layout.sync(buffer.snapshot(), buffer.version, _viewportWidthPx)) {
            _layoutRevision++
        }
        val clampedY = _scrollOffsetY.coerceIn(0, scrollMaxY)
        if (clampedY != _scrollOffsetY) {
            _scrollOffsetY = clampedY
        }
        controller.onViewportLayoutChanged(this, isReady = isLayoutReady)
    }

    fun scrollByWheel(deltaYPx: Float) {
        if (deltaYPx == 0f || !isLayoutReady) return
        val headerHeight = controller.headerHeightPx
        val headerOffset = controller.headerOffsetPx
        if (deltaYPx > 0f && headerHeight > 0f && headerOffset < headerHeight && scrollMaxY > 0) {
            val remainingHeader = headerHeight - headerOffset
            val consumedByHeader = deltaYPx.coerceAtMost(remainingHeader)
            controller.updateHeaderOffset(headerOffset + consumedByHeader)
            val leftover = deltaYPx - consumedByHeader
            if (leftover > 0f) {
                scrollBodyBy(leftover)
            }
            return
        }
        if (deltaYPx < 0f && _scrollOffsetY == 0 && headerOffset > 0f) {
            controller.updateHeaderOffset((headerOffset + deltaYPx).coerceAtLeast(0f))
            return
        }
        scrollBodyBy(deltaYPx)
    }

    private fun scrollBodyBy(deltaYPx: Float) {
        val next = (_scrollOffsetY + deltaYPx.roundToInt()).coerceIn(0, scrollMaxY)
        if (next != _scrollOffsetY) {
            _scrollOffsetY = next
            controller.onViewportScrollChanged(this, bodyY = next, holdingScrollbar = false)
        }
    }

    fun ensureOffsetVisible(offset: Int) {
        if (!isLayoutReady || _viewportHeightPx <= 0) return
        val top = layout.verticalTopFor(offset)
        val bottom = layout.verticalBottomFor(offset)
        val viewTop = _scrollOffsetY.toFloat()
        val viewBottom = viewTop + _viewportHeightPx
        val target = when {
            top < viewTop -> top.roundToInt()
            bottom > viewBottom -> (bottom - _viewportHeightPx).roundToInt()
            else -> return
        }.coerceIn(0, scrollMaxY)
        if (target != _scrollOffsetY) {
            _scrollOffsetY = target
            controller.onViewportScrollChanged(this, bodyY = target, holdingScrollbar = false)
        }
    }

    override fun beforeExternalEdit() {
        onFlushComposition()
    }

    override fun applySelection(range: TextRange, makePositionVisible: Boolean) {
        controller.buffer.engine.applySelection(range)
        if (makePositionVisible) {
            ensureOffsetVisible(range.end)
        }
    }

    override fun undo(): Boolean {
        onCancelComposition()
        val undone = controller.buffer.engine.undo()
        if (undone) {
            syncLayout()
            ensureOffsetVisible(controller.buffer.selection.end)
        }
        return undone
    }

    override fun redo(): Boolean {
        onCancelComposition()
        val redone = controller.buffer.engine.redo()
        if (redone) {
            syncLayout()
            ensureOffsetVisible(controller.buffer.selection.end)
        }
        return redone
    }

    override fun requestFocus() {
        onRequestFocus()
    }

    override fun clearFocus() {
        onClearFocus()
    }

    override fun captureScrollPosition(headerOffsetPx: Float): EditScrollPosition? {
        if (!isLayoutReady) return null
        val offsetY = _scrollOffsetY.coerceAtLeast(0)
        val sourceOffset = layout.charOffsetForPosition(0f, offsetY.toFloat())
        return EditScrollPosition(
            sourceOffset = sourceOffset,
            atTop = offsetY == 0 && headerOffsetPx == 0f,
        )
    }

    override fun scrollToY(y: Int): Int {
        val target = y.coerceIn(0, scrollMaxY)
        _scrollOffsetY = target
        return target
    }

    override fun verticalTopFor(offset: Int): Float {
        if (!isLayoutReady) return 0f
        return layout.verticalTopFor(offset)
    }

    override fun verticalBottomFor(offset: Int): Float {
        if (!isLayoutReady) return 0f
        return layout.verticalBottomFor(offset)
    }
}
