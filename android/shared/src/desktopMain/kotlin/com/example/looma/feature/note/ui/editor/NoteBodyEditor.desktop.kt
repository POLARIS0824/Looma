package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import com.example.looma.core.ui.theme.LoomaTokens
import kotlin.math.roundToInt

private class ComposeDesktopParagraphMeasurer(
    private val textMeasurer: TextMeasurer,
    private val style: TextStyle,
    override val defaultLineHeightPx: Float,
    override val defaultFirstBaselinePx: Int,
    override val estimatedCharWidthPx: Float,
) : DesktopParagraphMeasurer {
    override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph {
        val result = textMeasurer.measure(
            text = AnnotatedString(paragraphText),
            style = style,
            constraints = Constraints(maxWidth = maxWidthPx.coerceAtLeast(1)),
        )
        val lineCount = result.lineCount.coerceAtLeast(1)
        val lines = ArrayList<VisualLineSlice>(lineCount)
        for (line in 0 until lineCount) {
            lines.add(
                VisualLineSlice(
                    localStart = result.getLineStart(line),
                    localEnd = result.getLineEnd(line, visibleEnd = false),
                    topPx = result.getLineTop(line),
                    bottomPx = result.getLineBottom(line),
                ),
            )
        }
        val height = result.size.height.toFloat().coerceAtLeast(defaultLineHeightPx)
        val baseline = result.firstBaseline.roundToInt().coerceAtLeast(defaultFirstBaselinePx)
        return MeasuredParagraph(
            lines = lines,
            heightPx = height,
            firstBaselinePx = baseline,
            xForLocalOffset = { local ->
                if (paragraphText.isEmpty()) 0f
                else result.getHorizontalPosition(local.coerceIn(0, paragraphText.length), usePrimaryDirection = true)
            },
            localOffsetForPosition = { x, y ->
                if (paragraphText.isEmpty()) 0
                else result.getOffsetForPosition(Offset(x, y)).coerceIn(0, paragraphText.length)
            },
            payload = result,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun PlatformEditorSurface(
    controller: NoteEditorController,
    active: Boolean,
    hideUntilScrolled: Boolean,
    headerGeometry: EditorHeaderGeometry,
    onFirstRowBaselineChanged: (Int) -> Unit,
    onScrollChanged: (offsetY: Int) -> Unit,
    modifier: Modifier,
) {
    val bodyStyle = LoomaTokens.type.noteBody
    val noteCanvas = LoomaTokens.colors.noteCanvas
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val sampleLayout = remember(textMeasurer, bodyStyle) {
        textMeasurer.measure(AnnotatedString("Ag"), style = bodyStyle)
    }
    val defaultLineHeightPx = with(density) {
        if (bodyStyle.lineHeight.isSp) bodyStyle.lineHeight.toPx()
        else sampleLayout.size.height.toFloat().coerceAtLeast(1f)
    }
    val defaultFirstBaselinePx = sampleLayout.firstBaseline.roundToInt().coerceAtLeast(1)
    val estimatedCharWidthPx = (sampleLayout.size.width / 2f).coerceAtLeast(4f)

    val layoutEngine = remember(textMeasurer, bodyStyle, defaultLineHeightPx, defaultFirstBaselinePx) {
        DesktopEditorLayout(
            ComposeDesktopParagraphMeasurer(
                textMeasurer = textMeasurer,
                style = bodyStyle,
                defaultLineHeightPx = defaultLineHeightPx,
                defaultFirstBaselinePx = defaultFirstBaselinePx,
                estimatedCharWidthPx = estimatedCharWidthPx,
            ),
        )
    }

    var isFocused by remember { mutableStateOf(false) }
    val viewport = remember(controller, layoutEngine) {
        DesktopEditorViewport(
            controller = controller,
            layout = layoutEngine,
            onRequestFocus = { runCatching { focusRequester.requestFocus() } },
            onClearFocus = { focusManager.clearFocus(force = false) },
        )
    }

    val buffer = controller.buffer
    val version = buffer.version
    val selection = buffer.selection
    val scrollOffsetY = viewport.scrollOffsetY

    DisposableEffect(viewport) {
        viewport.bind(onScrollChanged)
        onDispose { viewport.unbind() }
    }

    LaunchedEffect(version, viewport.viewportWidthPx, viewport.viewportHeightPx) {
        viewport.syncLayout()
        onFirstRowBaselineChanged(layoutEngine.firstRowBaselinePx)
    }

    val cursorWidthPx = with(density) { CursorWidth.toPx() }
    val wheelStepPx = defaultLineHeightPx * 3f
    val targetAlpha = if (controller.isLayoutReady && !hideUntilScrolled) 1f else 0f

    Box(
        modifier = modifier
            .testTag("desktop_editor_surface")
            .alpha(targetAlpha)
            .background(noteCanvas)
            .clipToBounds()
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = active)
            .onSizeChanged { size ->
                viewport.updateViewportSize(size.width, size.height)
                onFirstRowBaselineChanged(layoutEngine.firstRowBaselinePx)
            }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (deltaY != 0f) {
                    viewport.scrollByWheel(deltaY * wheelStepPx)
                }
            }
            .pointerInput(active, viewport) {
                if (!active) return@pointerInput
                var lastTapTimeMs = 0L
                var lastTapOffset = -1
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    runCatching { focusRequester.requestFocus() }
                    viewport.syncLayout()
                    val docY = down.position.y + viewport.scrollOffsetY
                    val anchor = layoutEngine.charOffsetForPosition(down.position.x, docY)
                    val now = System.currentTimeMillis()
                    if (now - lastTapTimeMs < DOUBLE_CLICK_MS && anchor == lastTapOffset) {
                        val wordRange = wordBoundsAt(buffer.snapshot(), anchor)
                        buffer.setSelection(wordRange)
                        lastTapTimeMs = 0L
                    } else {
                        buffer.setSelection(TextRange(anchor))
                        lastTapTimeMs = now
                        lastTapOffset = anchor
                    }
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dragY = change.position.y + viewport.scrollOffsetY
                        val current = layoutEngine.charOffsetForPosition(change.position.x, dragY)
                        buffer.setSelection(TextRange(anchor, current))
                        change.consume()
                    }
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (!active || keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                handleDesktopKeyEvent(
                    event = keyEvent,
                    buffer = buffer,
                    viewport = viewport,
                    layout = layoutEngine,
                    getClipboardText = { clipboard.getText()?.text },
                    setClipboardText = { text -> clipboard.setText(AnnotatedString(text)) },
                )
            }
            .drawBehind {
                viewport.syncLayout()
                val visible = layoutEngine.visibleParagraphs(
                    scrollTopPx = scrollOffsetY.toFloat(),
                    viewportHeightPx = size.height,
                )
                val selStart = minOf(selection.start, selection.end)
                val selEnd = maxOf(selection.start, selection.end)
                for (item in visible) {
                    val span = item.span
                    val drawTop = item.topPx - scrollOffsetY
                    val result = item.measured.payload as? TextLayoutResult ?: continue
                    if (selStart < selEnd && selEnd > span.startOffset && selStart < span.endOffset) {
                        val localStart = (selStart - span.startOffset).coerceIn(0, span.text.length)
                        val localEnd = (selEnd - span.startOffset).coerceIn(0, span.text.length)
                        for (line in item.measured.lines) {
                            val segStart = maxOf(localStart, line.localStart)
                            val segEnd = minOf(localEnd, line.localEnd)
                            if (segStart < segEnd) {
                                val leftX = item.measured.xForLocalOffset(segStart)
                                val rightX = item.measured.xForLocalOffset(segEnd)
                                drawRect(
                                    color = colorScheme.primaryContainer,
                                    topLeft = Offset(leftX, drawTop + line.topPx),
                                    size = Size((rightX - leftX).coerceAtLeast(2f), line.bottomPx - line.topPx),
                                )
                            }
                        }
                    }
                    drawText(
                        textLayoutResult = result,
                        color = colorScheme.onSurface,
                        topLeft = Offset(0f, drawTop),
                    )
                }
                if (isFocused && active) {
                    val caretOffset = selection.end.coerceIn(0, buffer.length)
                    val caretX = layoutEngine.xOffsetForChar(caretOffset)
                    val caretTop = layoutEngine.verticalTopFor(caretOffset) - scrollOffsetY
                    val caretBottom = layoutEngine.verticalBottomFor(caretOffset) - scrollOffsetY
                    if (caretBottom >= 0f && caretTop <= size.height) {
                        drawRect(
                            color = colorScheme.primary,
                            topLeft = Offset(caretX, caretTop),
                            size = Size(cursorWidthPx, (caretBottom - caretTop).coerceAtLeast(defaultLineHeightPx)),
                        )
                    }
                }
            },
    )
}

internal fun handleDesktopKeyEvent(
    event: KeyEvent,
    buffer: NoteBuffer,
    viewport: DesktopEditorViewport,
    layout: DesktopEditorLayout,
    getClipboardText: () -> String?,
    setClipboardText: (String) -> Unit,
): Boolean {
    val primaryModifier = event.isCtrlPressed || event.isMetaPressed
    val shift = event.isShiftPressed
    val selection = buffer.selection
    val minSel = minOf(selection.start, selection.end)
    val maxSel = maxOf(selection.start, selection.end)

    if (primaryModifier) {
        when (event.key) {
            Key.Z -> {
                if (shift) buffer.redo() else buffer.undo()
                return true
            }
            Key.Y -> {
                buffer.redo()
                return true
            }
            Key.A -> {
                buffer.setSelection(TextRange(0, buffer.length))
                return true
            }
            Key.C -> {
                if (minSel < maxSel) {
                    setClipboardText(buffer.snapshot().substring(minSel, maxSel))
                }
                return true
            }
            Key.X -> {
                if (minSel < maxSel) {
                    setClipboardText(buffer.snapshot().substring(minSel, maxSel))
                    buffer.replaceRange(minSel, maxSel, "", isolateUndo = true)
                    viewport.syncLayout()
                    viewport.ensureOffsetVisible(buffer.selection.end)
                }
                return true
            }
            Key.V -> {
                val pasted = getClipboardText()
                if (!pasted.isNullOrEmpty()) {
                    buffer.replaceRange(minSel, maxSel, pasted, isolateUndo = true)
                    viewport.syncLayout()
                    viewport.ensureOffsetVisible(buffer.selection.end)
                }
                return true
            }
            Key.DirectionLeft -> {
                val next = previousWordOffset(buffer.snapshot(), selection.end)
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                return true
            }
            Key.DirectionRight -> {
                val next = nextWordOffset(buffer.snapshot(), selection.end)
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                return true
            }
            Key.Backspace -> {
                if (minSel < maxSel) {
                    buffer.replaceRange(minSel, maxSel, "")
                } else if (minSel > 0) {
                    val wordStart = previousWordOffset(buffer.snapshot(), minSel)
                    buffer.replaceRange(wordStart, minSel, "")
                }
                viewport.syncLayout()
                viewport.ensureOffsetVisible(buffer.selection.end)
                return true
            }
            Key.Delete -> {
                if (minSel < maxSel) {
                    buffer.replaceRange(minSel, maxSel, "")
                } else if (maxSel < buffer.length) {
                    val wordEnd = nextWordOffset(buffer.snapshot(), maxSel)
                    buffer.replaceRange(maxSel, wordEnd, "")
                }
                viewport.syncLayout()
                viewport.ensureOffsetVisible(buffer.selection.end)
                return true
            }
            else -> return false
        }
    }

    when (event.key) {
        Key.DirectionLeft -> {
            val next = if (!shift && minSel < maxSel) minSel else (selection.end - 1).coerceAtLeast(0)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.DirectionRight -> {
            val next = if (!shift && minSel < maxSel) maxSel else (selection.end + 1).coerceAtMost(buffer.length)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.DirectionUp -> {
            val next = layout.moveVertical(selection.end, -1)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.DirectionDown -> {
            val next = layout.moveVertical(selection.end, 1)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.MoveHome -> {
            val startOfLine = layout.lineBoundsFor(selection.end).first
            buffer.setSelection(if (shift) TextRange(selection.start, startOfLine) else TextRange(startOfLine))
            return true
        }
        Key.MoveEnd -> {
            val endOfLine = layout.lineBoundsFor(selection.end).last
            buffer.setSelection(if (shift) TextRange(selection.start, endOfLine) else TextRange(endOfLine))
            return true
        }
        Key.PageUp -> {
            val lines = ((viewport.viewportHeightPx / layout.totalHeightPx.coerceAtLeast(1f)) * layout.paragraphCount)
                .roundToInt().coerceAtLeast(5)
            val next = layout.moveVertical(selection.end, -lines)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.PageDown -> {
            val lines = ((viewport.viewportHeightPx / layout.totalHeightPx.coerceAtLeast(1f)) * layout.paragraphCount)
                .roundToInt().coerceAtLeast(5)
            val next = layout.moveVertical(selection.end, lines)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            return true
        }
        Key.Backspace -> {
            if (minSel < maxSel) {
                buffer.replaceRange(minSel, maxSel, "")
            } else if (minSel > 0) {
                buffer.replaceRange(minSel - 1, minSel, "")
            }
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Delete -> {
            if (minSel < maxSel) {
                buffer.replaceRange(minSel, maxSel, "")
            } else if (maxSel < buffer.length) {
                buffer.replaceRange(maxSel, maxSel + 1, "")
            }
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Enter, Key.NumPadEnter -> {
            buffer.replaceRange(minSel, maxSel, "\n")
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Tab -> {
            buffer.replaceRange(minSel, maxSel, "\t")
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
    }

    val codePoint = event.utf16CodePoint
    if (codePoint >= 32 && codePoint != 127) {
        val text = String(Character.toChars(codePoint))
        buffer.replaceRange(minSel, maxSel, text)
        viewport.syncLayout()
        viewport.ensureOffsetVisible(buffer.selection.end)
        return true
    }
    return false
}

internal fun previousWordOffset(text: String, offset: Int): Int {
    var i = offset.coerceIn(0, text.length)
    while (i > 0 && !isWordChar(text[i - 1])) i--
    while (i > 0 && isWordChar(text[i - 1])) i--
    return i
}

internal fun nextWordOffset(text: String, offset: Int): Int {
    var i = offset.coerceIn(0, text.length)
    while (i < text.length && isWordChar(text[i])) i++
    while (i < text.length && !isWordChar(text[i])) i++
    return i
}

internal fun wordBoundsAt(text: String, offset: Int): TextRange {
    if (text.isEmpty()) return TextRange.Zero
    val pos = offset.coerceIn(0, text.length)
    val anchor = if (pos == text.length && pos > 0) pos - 1 else pos
    if (!isWordChar(text[anchor])) return TextRange(pos)
    var start = anchor
    while (start > 0 && isWordChar(text[start - 1])) start--
    var end = anchor + 1
    while (end < text.length && isWordChar(text[end])) end++
    return TextRange(start, end)
}

private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

private const val DOUBLE_CLICK_MS = 350L
