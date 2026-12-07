package com.example.looma.feature.note.ui.editor

import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import com.example.looma.core.ui.markdown.ReadingBlock
import io.github.rosemoe.sora.event.LayoutStateChangeEvent
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.util.IntPair
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

// 实现 EditorBinding，负责将 NoteBuffer 与原生 CodeEditor 视图绑定/解绑（attach/detach）
// 管理编辑器布局阶段（Unbound / LayoutBusy / Ready）、内联标题栏高度与折叠偏移（headerHeightPx / headerOffsetPx）、
// 滚动指标同步（EditorScrollMetrics），以及阅读/编辑模式切换所需的坐标换算与滚动控制
// （captureScrollPosition、scrollToY、scrollToFraction、verticalTopFor 等）

private enum class LayoutPhase {
    Unbound,
    LayoutBusy,
    Ready,
}

internal data class EditorScrollMetrics(
    val offsetPx: Float = 0f,
    val maxOffsetPx: Float = 0f,
    val viewportPx: Float = 0f,
)

internal data class EditScrollPosition(
    val sourceOffset: Int,
    val atTop: Boolean,
) {
    fun fractionIn(block: ReadingBlock): Float =
        blockFraction(sourceOffset.toFloat(), block.start.toFloat(), (block.end - block.start).toFloat())
}

private sealed interface EditorSession {
    data object Detached : EditorSession
    data class Attached(
        val editor: CodeEditor,
        val subscriptions: List<SubscriptionReceipt<*>>,
        val layoutChangeListener: View.OnLayoutChangeListener,
        val phase: LayoutPhase,
    ) : EditorSession
}

@Stable
internal class NoteEditorController(
    val buffer: NoteBuffer,
) : EditorBinding {
    var headerOffsetPx by mutableFloatStateOf(0f)
        private set

    private var _headerHeightPx by mutableFloatStateOf(0f)
    var headerHeightPx: Float
        get() = _headerHeightPx
        set(value) {
            val clamped = value.coerceAtLeast(0f)
            _headerHeightPx = clamped
            if (clamped == 0f) {
                collapseHeaderOnMeasure = false
            }
            if (clamped > 0f && collapseHeaderOnMeasure) {
                headerOffsetPx = clamped
                collapseHeaderOnMeasure = false
            } else if (headerOffsetPx > clamped) {
                headerOffsetPx = clamped
            }
            syncScrollMetrics()
        }

    var scrollMetrics by mutableStateOf(EditorScrollMetrics())
        private set

    private var collapseHeaderOnMeasure: Boolean = false
    private var session by mutableStateOf<EditorSession>(EditorSession.Detached)
    private var scrollCallback: ((offsetY: Int) -> Unit)? = null

    private val attachedEditor: CodeEditor?
        get() = (session as? EditorSession.Attached)?.editor

    private val isContentBound: Boolean
        get() = (session as? EditorSession.Attached)?.let { it.phase != LayoutPhase.Unbound } == true

    val isLayoutReady: Boolean
        get() = (session as? EditorSession.Attached)?.phase == LayoutPhase.Ready

    val scrollOffsetY: Int get() = attachedEditor?.offsetY ?: 0
    val totalScrollOffsetY: Float get() = headerOffsetPx + scrollOffsetY
    val canCollapseHeader: Boolean
        get() = (attachedEditor?.scrollMaxY ?: 0) > 0 || headerOffsetPx > 0f

    override fun beforeExternalEdit() {
        val editor = attachedEditor
        if (editor != null && isContentBound && editor.hasComposingText()) {
            editor.restartInput()
        }
    }

    override fun applySelection(range: TextRange) {
        val editor = attachedEditor
        if (editor != null && isContentBound) {
            applySelectionToEditor(editor, range)
            editor.notifyIMEExternalCursorChange()
        } else {
            applyCursorSelection(buffer.content, range)
        }
    }

    override fun undo(): Boolean {
        val editor = attachedEditor ?: return false
        if (!isContentBound) return false
        editor.undo()
        return true
    }

    override fun redo(): Boolean {
        val editor = attachedEditor ?: return false
        if (!isContentBound) return false
        editor.redo()
        return true
    }

    fun updateHeaderOffset(offset: Float) {
        collapseHeaderOnMeasure = false
        headerOffsetPx = offset.coerceIn(0f, headerHeightPx)
        syncScrollMetrics()
        scrollCallback?.invoke(totalScrollOffsetY.roundToInt())
    }

    fun dragHeaderBy(delta: Float) {
        if (delta > 0f && !canCollapseHeader) return
        updateHeaderOffset(headerOffsetPx + delta)
    }

    fun expandHeader() {
        collapseHeaderOnMeasure = false
        headerOffsetPx = 0f
        syncScrollMetrics()
        scrollCallback?.invoke(totalScrollOffsetY.roundToInt())
    }

    fun prepareHeaderForScroll(atTop: Boolean) {
        if (atTop) {
            collapseHeaderOnMeasure = false
            headerOffsetPx = 0f
        } else if (headerHeightPx > 0f) {
            headerOffsetPx = headerHeightPx
            collapseHeaderOnMeasure = false
        } else {
            collapseHeaderOnMeasure = true
        }
        syncScrollMetrics()
    }

    fun requestFocus() {
        val editor = attachedEditor ?: return
        editor.requestFocus()
        editor.context.getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(editor, 0)
    }

    fun clearFocus() {
        val editor = attachedEditor ?: return
        if (editor.hasFocus()) {
            editor.clearFocus()
        }
    }

    fun attach(editor: CodeEditor, onScrollChanged: (offsetY: Int) -> Unit) {
        scrollCallback = onScrollChanged
        buffer.binding = this
        if (attachedEditor === editor) {
            bindContentIfReady(editor)
            refreshLayoutReady(editor)
            return
        }
        attachedEditor?.let { detach(it) }
        buffer.binding = this
        val subscriptions = listOf(
            editor.subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
                buffer.onSelectionChanged(TextRange(event.left.index, event.right.index))
            },
            editor.subscribeEvent(ScrollEvent::class.java) { event, _ ->
                val holdingScrollbar = editor.eventHandler.holdVerticalScrollBar()
                if (headerHeightPx > 0f) {
                    when {
                        holdingScrollbar -> {
                            headerOffsetPx = event.endY.toFloat().coerceIn(0f, headerHeightPx)
                        }
                        event.endY > 0 && headerOffsetPx < headerHeightPx -> {
                            headerOffsetPx = maxOf(headerOffsetPx, event.endY.toFloat()).coerceAtMost(headerHeightPx)
                        }
                    }
                }
                syncScrollMetrics(editor, event.endY)
                scrollCallback?.invoke((headerOffsetPx + event.endY).roundToInt())
            },
            editor.subscribeEvent(LayoutStateChangeEvent::class.java) { event, _ ->
                val current = (session as? EditorSession.Attached)?.takeIf { it.editor === editor }
                    ?: return@subscribeEvent
                if (event.isLayoutBusy) {
                    if (current.phase != LayoutPhase.Unbound) {
                        session = current.copy(phase = LayoutPhase.LayoutBusy)
                    }
                } else {
                    refreshLayoutReady(editor, fromLayoutComplete = true)
                }
            },
        )
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (editor.width > 0 && editor.height > 0) {
                bindContentIfReady(editor)
                refreshLayoutReady(editor)
                syncScrollMetrics(editor)
            }
        }
        editor.addOnLayoutChangeListener(listener)
        session = EditorSession.Attached(
            editor = editor,
            subscriptions = subscriptions,
            layoutChangeListener = listener,
            phase = LayoutPhase.Unbound,
        )
        if (editor.width > 0 && editor.height > 0) {
            bindContentIfReady(editor)
            refreshLayoutReady(editor)
        }
    }

    private fun bindContentIfReady(editor: CodeEditor) {
        val current = (session as? EditorSession.Attached)
            ?.takeIf { it.editor === editor && it.phase == LayoutPhase.Unbound }
            ?: return
        if (editor.width <= 0) return
        val content = buffer.content
        val needsWordwrapLayout = editor.text !== content && editor.isWordwrap
        session = current.copy(phase = LayoutPhase.LayoutBusy)
        if (editor.text !== content) {
            editor.setText(content)
        }
        applySelectionToEditor(editor, buffer.selection, makePositionVisible = false)
        if (!needsWordwrapLayout) {
            refreshLayoutReady(editor, fromLayoutComplete = true)
        }
    }

    private fun refreshLayoutReady(editor: CodeEditor, fromLayoutComplete: Boolean = false) {
        val current = (session as? EditorSession.Attached)?.takeIf { it.editor === editor } ?: return
        if (current.phase == LayoutPhase.Unbound) return
        if (current.phase == LayoutPhase.LayoutBusy && !fromLayoutComplete) return
        if (editor.width > 0 && editor.height > 0 && editor.layout != null && editor.layout.rowCount > 0) {
            session = current.copy(phase = LayoutPhase.Ready)
            syncScrollMetrics(editor)
        }
    }

    fun detach(editor: CodeEditor) {
        val current = (session as? EditorSession.Attached)?.takeIf { it.editor === editor } ?: return
        editor.removeOnLayoutChangeListener(current.layoutChangeListener)
        current.subscriptions.forEach { it.unsubscribe() }
        session = EditorSession.Detached
        scrollCallback = null
        scrollMetrics = EditorScrollMetrics()
        if (buffer.binding === this) {
            buffer.binding = null
        }
    }

    fun captureScrollPosition(): EditScrollPosition? {
        val editor = attachedEditor ?: return null
        val layout = editor.layout ?: return null
        val content = buffer.content
        val offsetY = editor.offsetY.coerceAtLeast(0)
        val packed = layout.getCharPositionForLayoutOffset(0f, offsetY.toFloat())
        val line = IntPair.getFirst(packed).coerceIn(0, (content.lineCount - 1).coerceAtLeast(0))
        val col = IntPair.getSecond(packed).coerceIn(0, content.getColumnCount(line))
        val sourceOffset = content.indexer.getCharIndex(line, col)
        return EditScrollPosition(sourceOffset = sourceOffset, atTop = offsetY == 0 && headerOffsetPx == 0f)
    }

    suspend fun awaitLayoutReady(): CodeEditor =
        snapshotFlow {
            (session as? EditorSession.Attached)?.takeIf { it.phase == LayoutPhase.Ready }?.editor
        }.filterNotNull().first()

    fun scrollToY(y: Int) {
        val editor = attachedEditor ?: return
        val target = y.coerceIn(0, editor.scrollMaxY.coerceAtLeast(0))
        prepareHeaderForScroll(atTop = target == 0)
        editor.scroller.forceFinished(true)
        editor.scroller.startScroll(0, target, 0, 0, 0)
        editor.scroller.abortAnimation()
        editor.invalidate()
        syncScrollMetrics(editor, target)
        scrollCallback?.invoke((headerOffsetPx + target).roundToInt())
    }

    fun scrollToFraction(fraction: Float) {
        val editor = attachedEditor ?: return
        val maxY = editor.scrollMaxY.coerceAtLeast(0)
        val totalMax = (headerHeightPx + maxY).coerceAtLeast(0f)
        val targetTotal = fraction.coerceIn(0f, 1f) * totalMax
        collapseHeaderOnMeasure = false
        headerOffsetPx = targetTotal.coerceAtMost(headerHeightPx)
        val bodyTarget = (targetTotal - headerOffsetPx).roundToInt().coerceIn(0, maxY)
        editor.scroller.forceFinished(true)
        editor.scroller.startScroll(0, bodyTarget, 0, 0, 0)
        editor.scroller.abortAnimation()
        editor.invalidate()
        syncScrollMetrics(editor, bodyTarget)
        scrollCallback?.invoke((headerOffsetPx + bodyTarget).roundToInt())
    }

    private fun syncScrollMetrics(editor: CodeEditor? = attachedEditor, bodyY: Int? = null) {
        if (editor == null || editor.height <= 0 || editor.layout == null) {
            scrollMetrics = EditorScrollMetrics()
            return
        }
        val y = (bodyY ?: editor.offsetY).coerceAtLeast(0)
        val maxY = editor.scrollMaxY.coerceAtLeast(0)
        val totalOffset = (headerOffsetPx + y).coerceAtLeast(0f)
        val totalMax = (headerHeightPx + maxY).coerceAtLeast(0f)
        scrollMetrics = EditorScrollMetrics(
            offsetPx = totalOffset.coerceAtMost(totalMax),
            maxOffsetPx = totalMax,
            viewportPx = editor.height.toFloat(),
        )
    }

    fun verticalTopFor(offset: Int): Float {
        val editor = attachedEditor ?: return 0f
        val layout = editor.layout ?: return 0f
        val content = buffer.content
        val pos = content.indexer.getCharPosition(offset.coerceIn(0, content.length))
        val coords = layout.getCharLayoutOffset(pos.line, pos.column)
        return (coords[0] - editor.rowHeight).coerceAtLeast(0f)
    }

    fun verticalBottomFor(offset: Int): Float {
        val editor = attachedEditor ?: return 0f
        val layout = editor.layout ?: return 0f
        val content = buffer.content
        val pos = content.indexer.getCharPosition(offset.coerceIn(0, content.length))
        val coords = layout.getCharLayoutOffset(pos.line, pos.column)
        return coords[0]
    }

    private fun applySelectionToEditor(
        editor: CodeEditor,
        range: TextRange,
        makePositionVisible: Boolean = true,
    ) {
        val content = buffer.content
        val left = content.indexer.getCharPosition(minOf(range.start, range.end).coerceIn(0, content.length))
        val right = content.indexer.getCharPosition(maxOf(range.start, range.end).coerceIn(0, content.length))
        if (left.line == right.line && left.column == right.column) {
            editor.setSelection(left.line, left.column, makePositionVisible)
        } else {
            editor.setSelectionRegion(left.line, left.column, right.line, right.column, makePositionVisible)
        }
    }
}

internal fun blockFraction(visibleTop: Float, blockTop: Float, blockHeight: Float): Float =
    if (blockHeight > 0f) ((visibleTop - blockTop) / blockHeight).coerceIn(0f, 1f) else 0f
