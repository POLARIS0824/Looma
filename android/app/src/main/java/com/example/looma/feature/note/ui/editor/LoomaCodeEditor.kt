package com.example.looma.feature.note.ui.editor

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.NoCopySpan
import android.text.Spannable
import android.text.Spanned
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.dp
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlin.math.abs

internal val CursorWidth = 2.dp
internal const val DefaultLineSpacingMultiplier = 1.5f
internal const val HeaderResizeTolerancePx = 2

internal data class SoraColors(
    val isDark: Boolean,
    val background: Int,
    val text: Int,
    val cursor: Int,
    val selectionBg: Int,
    val thumb: Int,
    val thumbPressed: Int,
    val actionBg: Int,
    val actionIcon: Int,
)

internal data class AppliedSoraStyle(
    val typeface: Typeface,
    val textSizePx: Float,
    val lineSpacingMultiplier: Float,
    val cursorWidthPx: Float,
    val colors: SoraColors,
)

internal class LoomaEditorColorScheme(
    isDark: Boolean,
    colors: SoraColors,
) : EditorColorScheme(isDark) {
    init {
        setColor(WHOLE_BACKGROUND, colors.background)
        setColor(TEXT_NORMAL, colors.text)
        setColor(UNDERLINE, colors.text)
        setColor(SELECTION_INSERT, colors.cursor)
        setColor(SELECTION_HANDLE, colors.cursor)
        setColor(SELECTED_TEXT_BACKGROUND, colors.selectionBg)
        setColor(SCROLL_BAR_THUMB, colors.thumb)
        setColor(SCROLL_BAR_THUMB_PRESSED, colors.thumbPressed)
        setColor(TEXT_ACTION_WINDOW_BACKGROUND, colors.actionBg)
        setColor(TEXT_ACTION_WINDOW_ICON_COLOR, colors.actionIcon)
    }
}

private object ComposingSpanMarker : NoCopySpan

private enum class HeaderTouchPhase {
    Idle,
    DraggingHeader,
    AwaitingPostHandoffMove,
}

internal class LoomaCodeEditor(context: Context) : CodeEditor(context) {
    var appliedStyle: AppliedSoraStyle? = null
    var bodyTopPx: Int = 0
    var headerHeightPx: Float = 0f
    var headerOffsetPx: Float = 0f
    var onHeaderOffsetChange: ((Float) -> Unit)? = null

    private var lastLayoutBodyTopPx: Int = 0
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var touchPhase = HeaderTouchPhase.Idle

    fun syncSelectionToIme() {
        updateSelection()
    }

    override fun measureTextRegionOffset(): Float =
        if (isLineNumberEnabled) super.measureTextRegionOffset() else insertSelectionWidth / 2f

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return LoomaInputConnection(this, base)
    }

    override fun onSizeChanged(w: Int, h: Int, oldWidth: Int, oldHeight: Int) {
        val headerDelta = bodyTopPx - lastLayoutBodyTopPx
        lastLayoutBodyTopPx = bodyTopPx
        val heightDelta = oldHeight - h
        val headerExpandedOnly = headerDelta > 0 && heightDelta > 0 &&
            abs(heightDelta - headerDelta) <= HeaderResizeTolerancePx
        val previousAdjust = props.adjustToSelectionOnResize
        if (headerExpandedOnly) {
            props.adjustToSelectionOnResize = false
        }
        try {
            super.onSizeChanged(w, h, oldWidth, oldHeight)
        } finally {
            props.adjustToSelectionOnResize = previousAdjust
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (headerHeightPx <= 0f || eventHandler.handlingMotions()) {
            touchPhase = HeaderTouchPhase.Idle
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawY = event.rawY
                touchPhase = HeaderTouchPhase.Idle
                return super.onTouchEvent(event)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - lastRawY
                lastRawY = event.rawY
                when (touchPhase) {
                    HeaderTouchPhase.AwaitingPostHandoffMove -> {
                        touchPhase = HeaderTouchPhase.Idle
                        return super.onTouchEvent(event)
                    }
                    HeaderTouchPhase.Idle -> {
                        val totalDy = abs(event.rawY - downRawY)
                        val totalDx = abs(event.rawX - downRawX)
                        if (totalDy <= touchSlop || totalDy <= totalDx) {
                            return super.onTouchEvent(event)
                        }
                    }
                    HeaderTouchPhase.DraggingHeader -> Unit
                }
                if (dy < 0f && headerOffsetPx < headerHeightPx && scrollMaxY > 0) {
                    val next = (headerOffsetPx - dy).coerceAtMost(headerHeightPx)
                    headerOffsetPx = next
                    onHeaderOffsetChange?.invoke(next)
                    enterHeaderDrag(event)
                    if (next >= headerHeightPx) {
                        touchPhase = HeaderTouchPhase.AwaitingPostHandoffMove
                        dispatchSyntheticEvent(event, MotionEvent.ACTION_DOWN)
                    }
                    return true
                }
                if (dy > 0f && offsetY == 0 && headerOffsetPx > 0f) {
                    val next = (headerOffsetPx - dy).coerceAtLeast(0f)
                    headerOffsetPx = next
                    onHeaderOffsetChange?.invoke(next)
                    enterHeaderDrag(event)
                    return true
                }
                if (touchPhase == HeaderTouchPhase.DraggingHeader) return true
                return super.onTouchEvent(event)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                return when (touchPhase) {
                    HeaderTouchPhase.AwaitingPostHandoffMove -> {
                        touchPhase = HeaderTouchPhase.Idle
                        dispatchSyntheticEvent(event, MotionEvent.ACTION_CANCEL)
                        true
                    }
                    HeaderTouchPhase.DraggingHeader -> {
                        touchPhase = HeaderTouchPhase.Idle
                        true
                    }
                    HeaderTouchPhase.Idle -> super.onTouchEvent(event)
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun enterHeaderDrag(event: MotionEvent) {
        if (touchPhase != HeaderTouchPhase.DraggingHeader) {
            dispatchSyntheticEvent(event, MotionEvent.ACTION_CANCEL)
            touchPhase = HeaderTouchPhase.DraggingHeader
        }
    }

    private fun dispatchSyntheticEvent(source: MotionEvent, action: Int) {
        val synthetic = MotionEvent.obtain(source).apply { this.action = action }
        super.onTouchEvent(synthetic)
        synthetic.recycle()
    }
}

private fun codePointsToCharsBefore(text: CharSequence, offset: Int, codePoints: Int): Int {
    if (codePoints <= 0 || offset <= 0) return 0
    if (codePoints >= offset) return offset
    val start = (offset.toLong() - codePoints.toLong() * 2L).coerceAtLeast(0L).toInt()
    val window = text.subSequence(start, offset)
    var index = window.length
    var remaining = codePoints
    while (index > 0 && remaining > 0) {
        index--
        if (index > 0 && Character.isLowSurrogate(window[index]) && Character.isHighSurrogate(window[index - 1])) {
            index--
        }
        remaining--
    }
    return window.length - index
}

private fun codePointsToCharsAfter(text: CharSequence, offset: Int, codePoints: Int): Int {
    val available = text.length - offset
    if (codePoints <= 0 || available <= 0) return 0
    if (codePoints >= available) return available
    val end = (offset.toLong() + codePoints.toLong() * 2L).coerceAtMost(text.length.toLong()).toInt()
    val window = text.subSequence(offset, end)
    var index = 0
    var remaining = codePoints
    while (index < window.length && remaining > 0) {
        if (index + 1 < window.length && Character.isHighSurrogate(window[index]) && Character.isLowSurrogate(window[index + 1])) {
            index += 2
        } else {
            index++
        }
        remaining--
    }
    return index
}

private class LoomaInputConnection(
    private val editor: LoomaCodeEditor,
    target: InputConnection,
) : InputConnectionWrapper(target, true) {
    private var batchEditDepth = 0

    override fun beginBatchEdit(): Boolean {
        batchEditDepth++
        return super.beginBatchEdit()
    }

    override fun endBatchEdit(): Boolean {
        val inBatch = super.endBatchEdit()
        if (batchEditDepth > 0) batchEditDepth--
        if (batchEditDepth == 0 && inBatch) {
            editor.syncSelectionToIme()
        }
        return inBatch
    }

    private inline fun syncAfterEdit(block: () -> Boolean): Boolean {
        val result = block()
        if (result && batchEditDepth == 0) {
            editor.syncSelectionToIme()
        }
        return result
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (editor.hasComposingText() && text?.toString() == "\n") {
            super.finishComposingText()
        }
        return syncAfterEdit { super.commitText(text, newCursorPosition) }
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean =
        syncAfterEdit { super.setComposingText(text, newCursorPosition) }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        if (start != end && editor.hasComposingText()) {
            super.finishComposingText()
        }
        return syncAfterEdit { super.setComposingRegion(start, end) }
    }

    override fun finishComposingText(): Boolean =
        syncAfterEdit { super.finishComposingText() }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        if (!editor.editable || beforeLength < 0 || afterLength < 0) {
            return false
        }
        val content = editor.text
        val cursor = editor.cursor
        val beforeChars = if (beforeLength == Int.MAX_VALUE) {
            cursor.leftColumn
        } else {
            codePointsToCharsBefore(content, cursor.left, beforeLength)
        }
        val afterChars = if (afterLength == Int.MAX_VALUE) {
            content.getColumnCount(cursor.rightLine) - cursor.rightColumn
        } else {
            codePointsToCharsAfter(content, cursor.right, afterLength)
        }
        if (beforeChars == 0 && afterChars == 0) {
            return true
        }
        return super.deleteSurroundingText(beforeChars, afterChars)
    }

    override fun closeConnection() {
        batchEditDepth = 0
        super.closeConnection()
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
        fixComposingSpan(super.getTextBeforeCursor(n, flags), flags)

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? =
        fixComposingSpan(super.getTextAfterCursor(n, flags), flags)

    override fun getSelectedText(flags: Int): CharSequence? =
        fixComposingSpan(super.getSelectedText(flags), flags)

    @RequiresApi(Build.VERSION_CODES.S)
    override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
        val surrounding = super.getSurroundingText(beforeLength, afterLength, flags) ?: return null
        if (flags == InputConnection.GET_TEXT_WITH_STYLES) {
            fixComposingSpan(surrounding.text, flags)
        }
        return surrounding
    }

    private fun fixComposingSpan(text: CharSequence?, flags: Int): CharSequence? {
        if (flags != InputConnection.GET_TEXT_WITH_STYLES || text !is Spannable) return text
        for (span in text.getSpans(0, text.length, Any::class.java)) {
            if (span == Spanned.SPAN_COMPOSING) {
                val start = text.getSpanStart(span)
                val end = text.getSpanEnd(span)
                text.removeSpan(span)
                if (start in 0..end && end <= text.length) {
                    text.setSpan(
                        ComposingSpanMarker,
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING,
                    )
                }
            }
        }
        return text
    }
}
