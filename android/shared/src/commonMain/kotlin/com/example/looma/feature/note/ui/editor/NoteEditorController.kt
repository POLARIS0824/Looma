package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import com.example.looma.core.ui.markdown.ReadingBlock
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

data class EditorScrollMetrics(
    val offsetPx: Float = 0f,
    val maxOffsetPx: Float = 0f,
    val viewportPx: Float = 0f,
)

data class EditScrollPosition(
    val sourceOffset: Int,
    val atTop: Boolean,
) {
    fun fractionIn(block: ReadingBlock): Float =
        blockFraction(sourceOffset.toFloat(), block.start.toFloat(), (block.end - block.start).toFloat())
}

interface EditorViewport {
    val isLayoutReady: Boolean
    val isContentBound: Boolean
    val scrollOffsetY: Int
    val scrollMaxY: Int
    val viewportHeightPx: Int
    fun beforeExternalEdit()
    fun applySelection(range: TextRange, makePositionVisible: Boolean = true)
    fun undo(): Boolean
    fun redo(): Boolean
    fun requestFocus()
    fun clearFocus()
    fun captureScrollPosition(headerOffsetPx: Float): EditScrollPosition?
    fun scrollToY(y: Int): Int
    fun verticalTopFor(offset: Int): Float
    fun verticalBottomFor(offset: Int): Float
}

@Stable
class NoteEditorController(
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
    private var attachedViewport by mutableStateOf<EditorViewport?>(null)
    private var layoutReadyState by mutableStateOf(false)
    private var scrollCallback: ((offsetY: Int) -> Unit)? = null

    val isLayoutReady: Boolean
        get() = attachedViewport != null && layoutReadyState

    val scrollOffsetY: Int get() = attachedViewport?.scrollOffsetY ?: 0
    val totalScrollOffsetY: Float get() = headerOffsetPx + scrollOffsetY
    val canCollapseHeader: Boolean
        get() = (attachedViewport?.scrollMaxY ?: 0) > 0 || headerOffsetPx > 0f

    override fun beforeExternalEdit() {
        val viewport = attachedViewport
        if (viewport != null && viewport.isContentBound) {
            viewport.beforeExternalEdit()
        }
    }

    override fun applySelection(range: TextRange) {
        val viewport = attachedViewport
        if (viewport != null && viewport.isContentBound) {
            viewport.applySelection(range, makePositionVisible = true)
        } else {
            buffer.engine.applySelection(range)
        }
    }

    override fun undo(): Boolean {
        val viewport = attachedViewport ?: return false
        if (!viewport.isContentBound) return false
        return viewport.undo()
    }

    override fun redo(): Boolean {
        val viewport = attachedViewport ?: return false
        if (!viewport.isContentBound) return false
        return viewport.redo()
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
        attachedViewport?.requestFocus()
    }

    fun clearFocus() {
        attachedViewport?.clearFocus()
    }

    fun attach(viewport: EditorViewport, onScrollChanged: (offsetY: Int) -> Unit) {
        scrollCallback = onScrollChanged
        buffer.binding = this
        attachedViewport = viewport
        layoutReadyState = viewport.isLayoutReady
        syncScrollMetrics()
    }

    fun detach(viewport: EditorViewport) {
        if (attachedViewport !== viewport) return
        attachedViewport = null
        layoutReadyState = false
        scrollCallback = null
        scrollMetrics = EditorScrollMetrics()
        if (buffer.binding === this) {
            buffer.binding = null
        }
    }

    fun onViewportLayoutChanged(viewport: EditorViewport, isReady: Boolean) {
        if (attachedViewport !== viewport) return
        layoutReadyState = isReady
        syncScrollMetrics()
    }

    fun onViewportScrollChanged(viewport: EditorViewport, bodyY: Int, holdingScrollbar: Boolean = false) {
        if (attachedViewport !== viewport) return
        if (headerHeightPx > 0f) {
            when {
                holdingScrollbar -> {
                    headerOffsetPx = bodyY.toFloat().coerceIn(0f, headerHeightPx)
                }
                bodyY > 0 && headerOffsetPx < headerHeightPx -> {
                    headerOffsetPx = maxOf(headerOffsetPx, bodyY.toFloat()).coerceAtMost(headerHeightPx)
                }
            }
        }
        syncScrollMetrics(bodyY)
        scrollCallback?.invoke((headerOffsetPx + bodyY).roundToInt())
    }

    fun captureScrollPosition(): EditScrollPosition? =
        attachedViewport?.captureScrollPosition(headerOffsetPx)

    suspend fun awaitLayoutReady(): EditorViewport =
        snapshotFlow {
            val viewport = attachedViewport
            if (viewport != null && layoutReadyState) viewport else null
        }.filterNotNull().first()

    fun scrollToY(y: Int) {
        val viewport = attachedViewport ?: return
        val target = y.coerceIn(0, viewport.scrollMaxY.coerceAtLeast(0))
        prepareHeaderForScroll(atTop = target == 0)
        val applied = viewport.scrollToY(target)
        syncScrollMetrics(applied)
        scrollCallback?.invoke((headerOffsetPx + applied).roundToInt())
    }

    fun scrollToFraction(fraction: Float) {
        val viewport = attachedViewport ?: return
        val maxY = viewport.scrollMaxY.coerceAtLeast(0)
        val totalMax = (headerHeightPx + maxY).coerceAtLeast(0f)
        val targetTotal = fraction.coerceIn(0f, 1f) * totalMax
        collapseHeaderOnMeasure = false
        headerOffsetPx = targetTotal.coerceAtMost(headerHeightPx)
        val bodyTarget = (targetTotal - headerOffsetPx).roundToInt().coerceIn(0, maxY)
        val applied = viewport.scrollToY(bodyTarget)
        syncScrollMetrics(applied)
        scrollCallback?.invoke((headerOffsetPx + applied).roundToInt())
    }

    fun syncScrollMetrics(bodyY: Int? = null) {
        val viewport = attachedViewport
        if (viewport == null || viewport.viewportHeightPx <= 0 || !viewport.isLayoutReady) {
            scrollMetrics = EditorScrollMetrics()
            return
        }
        val y = (bodyY ?: viewport.scrollOffsetY).coerceAtLeast(0)
        val maxY = viewport.scrollMaxY.coerceAtLeast(0)
        val totalOffset = (headerOffsetPx + y).coerceAtLeast(0f)
        val totalMax = (headerHeightPx + maxY).coerceAtLeast(0f)
        scrollMetrics = EditorScrollMetrics(
            offsetPx = totalOffset.coerceAtMost(totalMax),
            maxOffsetPx = totalMax,
            viewportPx = viewport.viewportHeightPx.toFloat(),
        )
    }

    fun verticalTopFor(offset: Int): Float = attachedViewport?.verticalTopFor(offset) ?: 0f

    fun verticalBottomFor(offset: Int): Float = attachedViewport?.verticalBottomFor(offset) ?: 0f
}

fun blockFraction(visibleTop: Float, blockTop: Float, blockHeight: Float): Float =
    if (blockHeight > 0f) ((visibleTop - blockTop) / blockHeight).coerceIn(0f, 1f) else 0f
