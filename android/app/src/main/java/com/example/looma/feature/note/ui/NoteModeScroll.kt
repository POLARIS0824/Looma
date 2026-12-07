package com.example.looma.feature.note.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.core.ui.markdown.ReadingBlock
import com.example.looma.core.ui.markdown.indexAt
import com.example.looma.feature.note.ui.editor.EditScrollPosition
import com.example.looma.feature.note.ui.editor.NoteEditorController
import kotlin.math.roundToInt

// 实现阅读态（LazyListState）与编辑态（NoteEditorController）切换时的视线位置双向锚定，
// 以及按段落打开（openPassage）、大纲/查找跳转（navigateToRange）和 Weave 当前焦点获取（currentWeaveFocus）

internal data class ReadingAnchor(
    val sourceOffset: Int,
    val block: ReadingBlock?,
    val fractionInBlock: Float,
    val atTop: Boolean,
) {
    companion object {
        fun atDocumentTop(bodyStart: Int): ReadingAnchor =
            ReadingAnchor(bodyStart.coerceAtLeast(0), null, 0f, atTop = true)

        fun read(blocks: List<ReadingBlock>, bodyStart: Int, index: Int, fraction: Float): ReadingAnchor {
            val safeBodyStart = bodyStart.coerceAtLeast(0)
            if (blocks.isEmpty()) return atDocumentTop(safeBodyStart)
            val block = blocks[index.coerceIn(0, blocks.lastIndex)].shift(safeBodyStart)
            return ReadingAnchor(block.start.coerceAtLeast(0), block, clampFraction(fraction), atTop = false)
        }

        fun edit(
            sourceOffset: Int,
            block: ReadingBlock?,
            fraction: Float,
            atTop: Boolean,
        ): ReadingAnchor =
            ReadingAnchor(sourceOffset.coerceAtLeast(0), block, clampFraction(fraction), atTop)

        private fun clampFraction(fraction: Float): Float =
            if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    }
}

internal sealed interface ModeScrollRequest {
    data class Read(val sourceOffset: Int, val atTop: Boolean, val expectedSource: String? = null) : ModeScrollRequest
    data class Edit(val anchor: ReadingAnchor) : ModeScrollRequest

    val isReadRequest: Boolean
        get() = this is Read
}

@Stable
internal class NoteModeScroll(
    private val read: LazyListState,
    private val controller: NoteEditorController,
) {
    fun captureRead(blocks: List<ReadingBlock>, bodyStart: Int, hasHeader: Boolean): ReadingAnchor? {
        val layout = read.layoutInfo
        if (layout.visibleItemsInfo.isEmpty()) return null
        val viewportTop = layout.viewportStartOffset
        val header = if (hasHeader) 1 else 0
        if (
            !read.canScrollBackward ||
            layout.visibleItemsInfo.any { it.index < header && it.offset + it.size > viewportTop }
        ) {
            return ReadingAnchor.atDocumentTop(bodyStart)
        }
        val item = layout.visibleItemsInfo.firstOrNull {
            blocks.getOrNull(it.index - header)?.hasContent == true && it.offset + it.size > viewportTop
        }
        if (item == null) {
            val block = blocks.lastOrNull { it.hasContent } ?: return ReadingAnchor.atDocumentTop(bodyStart)
            return ReadingAnchor.edit(bodyStart + block.end, block = null, fraction = 0f, atTop = false)
        }
        val fraction = ((viewportTop - item.offset).toFloat() / item.size).coerceIn(0f, 1f)
        return ReadingAnchor.read(blocks, bodyStart, item.index - header, fraction)
    }

    fun captureEdit(): EditScrollPosition? = controller.captureScrollPosition()

    suspend fun restoreRead(
        position: EditScrollPosition,
        blocks: List<ReadingBlock>,
        bodyStart: Int,
        hasHeader: Boolean,
    ) {
        val header = if (hasHeader) 1 else 0
        val index = blocks.indexAt(position.sourceOffset, bodyStart)
        if (position.atTop || position.sourceOffset < bodyStart || index == null) {
            read.scrollToItem(0)
            return
        }
        val block = blocks[index].shift(bodyStart)
        scrollReadBlock(index + header, position.fractionIn(block))
    }

    suspend fun openPassage(sourceOffset: Int, blocks: List<ReadingBlock>, bodyStart: Int, hasHeader: Boolean) {
        restoreRead(EditScrollPosition(sourceOffset, atTop = false), blocks, bodyStart, hasHeader)
    }

    private suspend fun scrollReadBlock(itemIndex: Int, fraction: Float) {
        val beforePadding = read.layoutInfo.beforeContentPadding
        read.scrollToItem(itemIndex, beforePadding)
        if (fraction > 0f) {
            val item = read.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex }
            if (item != null && item.size > 0) {
                val offset = (fraction * item.size).roundToInt().coerceAtMost(item.size - 1)
                read.scrollToItem(itemIndex, beforePadding + offset)
            }
        }
    }

    suspend fun restoreEdit(anchor: ReadingAnchor) {
        controller.prepareHeaderForScroll(atTop = anchor.atTop)
        controller.awaitLayoutReady()
        if (anchor.atTop) {
            controller.scrollToY(0)
            return
        }
        val targetY = textTopFor(anchor)
        controller.scrollToY(targetY.roundToInt())
    }

    private fun textTopFor(anchor: ReadingAnchor): Float {
        val block = anchor.block ?: return controller.verticalTopFor(anchor.sourceOffset)
        val top = controller.verticalTopFor(block.start)
        val bottom = controller.verticalBottomFor((block.end - 1).coerceAtLeast(block.start))
        return top + anchor.fractionInBlock * (bottom - top)
    }
}

@Stable
internal class NoteModeScrollState(
    val readScroll: LazyListState,
    private val controller: NoteEditorController,
) {
    private val modeScroll = NoteModeScroll(readScroll, controller)
    private val isReadAtFirstItem by derivedStateOf {
        readScroll.firstVisibleItemIndex == 0
    }
    var pendingModeScroll by mutableStateOf<ModeScrollRequest?>(null)
        private set

    fun navigateToRange(mode: NoteMode, source: String, range: TextRange) {
        if (mode == NoteMode.Edit) {
            controller.buffer.setSelection(range)
            pendingModeScroll = ModeScrollRequest.Edit(ReadingAnchor.edit(range.min, null, 0f, false))
        } else {
            pendingModeScroll = ModeScrollRequest.Read(sourceOffset = range.min, atTop = false, expectedSource = source)
        }
    }

    fun currentWeaveFocus(
        mode: NoteMode,
        preview: PreparedMarkdown?,
        showInlineTitle: Boolean,
    ): TextRange? = if (mode == NoteMode.Edit) {
        controller.buffer.selection
    } else {
        preview?.visibleBlocks()?.let {
            modeScroll.captureRead(it.blocks, it.index.bodyStart, showInlineTitle)?.let { anchor ->
                TextRange(anchor.sourceOffset)
            }
        }
    }

    fun prepareModeToggle(
        currentMode: NoteMode,
        preview: PreparedMarkdown?,
        showInlineTitle: Boolean,
    ): NoteMode {
        val next = if (currentMode == NoteMode.Read) NoteMode.Edit else NoteMode.Read
        pendingModeScroll = when (currentMode) {
            NoteMode.Read -> preview?.visibleBlocks()?.let {
                modeScroll.captureRead(
                    blocks = it.blocks,
                    bodyStart = it.index.bodyStart,
                    hasHeader = showInlineTitle,
                )?.let { anchor ->
                    controller.prepareHeaderForScroll(atTop = anchor.atTop)
                    ModeScrollRequest.Edit(anchor)
                }
            }
            NoteMode.Edit -> modeScroll.captureEdit()
                ?.let { position -> ModeScrollRequest.Read(position.sourceOffset, position.atTop) }
        }
        return next
    }

    fun canShowOpeningPreview(previewIsCurrent: Boolean, passageReady: Boolean): Boolean =
        previewIsCurrent && passageReady && when (val request = pendingModeScroll) {
            is ModeScrollRequest.Read -> request.atTop
            else -> isReadAtFirstItem
        }

    suspend fun openPassage(
        offset: Int,
        preview: PreparedMarkdown.Ready,
        showInlineTitle: Boolean,
    ) {
        modeScroll.openPassage(offset, preview.blocks, preview.index.bodyStart, showInlineTitle)
    }

    suspend fun applyPendingScroll(
        request: ModeScrollRequest?,
        preview: PreparedMarkdown?,
        showInlineTitle: Boolean,
    ) {
        val currentPreview = (preview as? PreparedMarkdown.Ready)?.takeIf {
            it.source == controller.buffer.snapshot()
        }
        when (request) {
            is ModeScrollRequest.Read -> {
                if (preview is PreparedMarkdown.Failed) {
                    if (pendingModeScroll === request) pendingModeScroll = null
                    return
                }
                currentPreview ?: return
                if (request.expectedSource == null || currentPreview.source == request.expectedSource) {
                    modeScroll.restoreRead(
                        position = EditScrollPosition(request.sourceOffset, request.atTop),
                        blocks = currentPreview.blocks,
                        bodyStart = currentPreview.index.bodyStart,
                        hasHeader = showInlineTitle,
                    )
                }
            }
            is ModeScrollRequest.Edit -> modeScroll.restoreEdit(request.anchor)
            null -> return
        }
        if (pendingModeScroll === request) pendingModeScroll = null
    }
}

@Composable
internal fun rememberNoteModeScrollState(
    controller: NoteEditorController,
    readScroll: LazyListState = rememberLazyListState(),
): NoteModeScrollState = remember(controller, readScroll) {
    NoteModeScrollState(readScroll = readScroll, controller = controller)
}

internal fun PreparedMarkdown.visibleBlocks(): PreparedMarkdown.Ready? = when (this) {
    is PreparedMarkdown.Ready -> this
    is PreparedMarkdown.Opening -> preview
    is PreparedMarkdown.Failed -> null
}
