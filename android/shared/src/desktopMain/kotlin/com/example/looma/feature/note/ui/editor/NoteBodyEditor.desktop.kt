@file:OptIn(ExperimentalComposeUiApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocalization
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.copyText
import androidx.compose.ui.semantics.cutText
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.insertTextAtCursor
import androidx.compose.ui.semantics.isEditable
import androidx.compose.ui.semantics.pasteText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setSelection
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.textSelectionRange
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import com.example.looma.core.note.normalizeLineEndings
import com.example.looma.core.ui.components.LoomaContextMenuItem
import com.example.looma.core.ui.components.PlatformContextMenuArea
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_paste_as_plain_text
import com.example.looma.shared.resources.editor_redo
import com.example.looma.shared.resources.editor_undo
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

class DesktopEditorFocusCallbacks(
    val onSelectAll: () -> Boolean,
    val onEscape: () -> Boolean,
)

class DesktopEditorFocusHost {
    private var current: DesktopEditorFocusCallbacks? = null

    fun register(callbacks: DesktopEditorFocusCallbacks) {
        current = callbacks
    }

    fun unregister(callbacks: DesktopEditorFocusCallbacks) {
        if (current === callbacks) {
            current = null
        }
    }

    fun selectAll(): Boolean = current?.onSelectAll?.invoke() == true

    fun escape(): Boolean = current?.onEscape?.invoke() == true
}

val LocalDesktopEditorFocusHost = compositionLocalOf<DesktopEditorFocusHost?> { null }

internal class DesktopNavigationState(
    var preferredX: Float? = null,
)

private class ComposeDesktopParagraphMeasurer(
    private val textMeasurer: TextMeasurer,
    private val style: TextStyle,
    override val defaultLineHeightPx: Float,
    override val defaultFirstBaselinePx: Int,
    override val estimatedCharWidthPx: Float,
    override val estimatedWideCharWidthPx: Float,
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

private suspend fun writeClipboardPlainText(clipboard: Clipboard, text: String) {
    runCatching {
        clipboard.setClipEntry(ClipEntry(StringSelection(text)))
    }
}

private fun measureComposingParagraph(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    paragraphText: String,
    localAnchor: Int,
    composingText: String,
    maxWidthPx: Int,
): TextLayoutResult {
    val safeAnchor = localAnchor.coerceIn(0, paragraphText.length)
    val annotated = buildAnnotatedString {
        append(paragraphText, 0, safeAnchor)
        withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
            append(composingText)
        }
        append(paragraphText, safeAnchor, paragraphText.length)
    }
    return textMeasurer.measure(
        text = annotated,
        style = style,
        constraints = Constraints(maxWidth = maxWidthPx.coerceAtLeast(1)),
    )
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
    onPasteMedia: ((List<EditorMediaPasteItem>) -> Unit)?,
) {
    val bodyStyle = LoomaTokens.type.noteBody
    val noteCanvas = LoomaTokens.colors.noteCanvas
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val clipboard = LocalClipboard.current
    val localization = LocalLocalization.current
    val pasteAsPlainTextLabel = stringResource(Res.string.editor_paste_as_plain_text)
    val undoLabel = stringResource(Res.string.editor_undo)
    val redoLabel = stringResource(Res.string.editor_redo)
    val scope = rememberCoroutineScope()
    val focusHost = LocalDesktopEditorFocusHost.current
    val latestActive by rememberUpdatedState(active)
    val latestOnPasteMedia by rememberUpdatedState(onPasteMedia)

    val sampleLayout = remember(textMeasurer, bodyStyle) {
        textMeasurer.measure(AnnotatedString("Ag"), style = bodyStyle)
    }
    val wideSampleLayout = remember(textMeasurer, bodyStyle) {
        textMeasurer.measure(AnnotatedString("汉中"), style = bodyStyle)
    }
    val defaultLineHeightPx = with(density) {
        if (bodyStyle.lineHeight.isSp) bodyStyle.lineHeight.toPx()
        else sampleLayout.size.height.toFloat().coerceAtLeast(1f)
    }
    val defaultFirstBaselinePx = sampleLayout.firstBaseline.roundToInt().coerceAtLeast(1)
    val estimatedCharWidthPx = (sampleLayout.size.width / 2f).coerceAtLeast(4f)
    val estimatedWideCharWidthPx = (wideSampleLayout.size.width / 2f).coerceAtLeast(estimatedCharWidthPx * 1.5f)

    val paragraphMeasurer = remember(
        textMeasurer,
        bodyStyle,
        defaultLineHeightPx,
        defaultFirstBaselinePx,
        estimatedCharWidthPx,
        estimatedWideCharWidthPx,
    ) {
        ComposeDesktopParagraphMeasurer(
            textMeasurer = textMeasurer,
            style = bodyStyle,
            defaultLineHeightPx = defaultLineHeightPx,
            defaultFirstBaselinePx = defaultFirstBaselinePx,
            estimatedCharWidthPx = estimatedCharWidthPx,
            estimatedWideCharWidthPx = estimatedWideCharWidthPx,
        )
    }

    val layoutEngine = remember(controller) {
        DesktopEditorLayout(paragraphMeasurer)
    }

    var isFocused by remember { mutableStateOf(false) }
    val navigationState = remember(controller) { DesktopNavigationState() }
    var imeControllerRef by remember(controller) {
        mutableStateOf<DesktopImeController?>(null)
    }
    val viewport = remember(controller) {
        DesktopEditorViewport(
            controller = controller,
            layout = layoutEngine,
            onRequestFocus = { runCatching { focusRequester.requestFocus() } },
            onClearFocus = { focusManager.clearFocus(force = false) },
            onFlushComposition = { imeControllerRef?.flushComposition() },
            onCancelComposition = { imeControllerRef?.cancelComposition() },
        )
    }
    val imeController = remember(controller) {
        DesktopImeController(
            buffer = controller.buffer,
            viewport = viewport,
            onCompositionMutated = { navigationState.preferredX = null },
        ).also { imeControllerRef = it }
    }

    val buffer = controller.buffer
    val version = buffer.version
    val selection = buffer.selection
    val composition = imeController.composition
    val scrollOffsetY = viewport.scrollOffsetY
    var semanticEditableText by remember(buffer) {
        mutableStateOf(AnnotatedString(buffer.snapshot()))
    }
    var semanticTextVersion by remember(buffer) {
        mutableStateOf(buffer.version)
    }

    LaunchedEffect(buffer, version) {
        if (semanticTextVersion == version) return@LaunchedEffect
        delay(SEMANTIC_TEXT_DEBOUNCE_MS)
        semanticEditableText = AnnotatedString(buffer.snapshot())
        semanticTextVersion = buffer.version
    }

    val focusCallbacks = remember(buffer, imeController, navigationState) {
        DesktopEditorFocusCallbacks(
            onSelectAll = {
                imeController.cancelComposition()
                navigationState.preferredX = null
                buffer.setSelection(TextRange(0, buffer.length))
                true
            },
            onEscape = {
                if (imeController.cancelComposition()) {
                    true
                } else {
                    val sel = buffer.selection
                    if (sel.start != sel.end) {
                        navigationState.preferredX = null
                        buffer.setSelection(TextRange(sel.end))
                        true
                    } else {
                        false
                    }
                }
            },
        )
    }

    DisposableEffect(focusHost, focusCallbacks, isFocused, active) {
        if (focusHost != null && isFocused && active) {
            focusHost.register(focusCallbacks)
        }
        onDispose {
            focusHost?.unregister(focusCallbacks)
        }
    }

    DisposableEffect(viewport) {
        viewport.bind(onScrollChanged)
        onDispose {
            imeController.cancelComposition()
            viewport.unbind()
        }
    }

    LaunchedEffect(paragraphMeasurer) {
        viewport.updateMeasurer(paragraphMeasurer)
        navigationState.preferredX = null
        onFirstRowBaselineChanged(layoutEngine.firstRowBaselinePx)
    }

    LaunchedEffect(version, viewport.viewportWidthPx, viewport.viewportHeightPx) {
        viewport.syncLayout()
        onFirstRowBaselineChanged(layoutEngine.firstRowBaselinePx)
    }

    val cursorWidthPx = with(density) { CursorWidth.toPx() }
    val wheelStepPx = defaultLineHeightPx * 3f
    val targetAlpha = if (controller.isLayoutReady && !hideUntilScrolled) 1f else 0f

    val computeCaretRectInLocal: () -> Rect = {
        viewport.syncLayout()
        val activeComp = imeController.composition
        if (activeComp != null && activeComp.text.isNotEmpty() && viewport.viewportWidthPx > 0) {
            val anchor = activeComp.anchor.coerceIn(0, buffer.length)
            val spanItem = layoutEngine.paragraphAtChar(anchor)
            if (spanItem != null) {
                val localAnchor = (anchor - spanItem.span.startOffset).coerceIn(0, spanItem.span.text.length)
                val compResult = measureComposingParagraph(
                    textMeasurer = textMeasurer,
                    style = bodyStyle,
                    paragraphText = spanItem.span.text,
                    localAnchor = localAnchor,
                    composingText = activeComp.text,
                    maxWidthPx = viewport.viewportWidthPx,
                )
                val cursorIdx = (localAnchor + activeComp.cursor).coerceIn(0, compResult.layoutInput.text.length)
                val cursorBox = compResult.getCursorRect(cursorIdx)
                val drawTop = spanItem.topPx - viewport.scrollOffsetY
                Rect(
                    left = cursorBox.left,
                    top = drawTop + cursorBox.top,
                    right = cursorBox.left + cursorWidthPx,
                    bottom = drawTop + cursorBox.bottom.coerceAtLeast(cursorBox.top + defaultLineHeightPx),
                )
            } else {
                val caretX = layoutEngine.xOffsetForChar(anchor)
                val caretTop = layoutEngine.verticalTopFor(anchor) - viewport.scrollOffsetY
                val caretBottom = layoutEngine.verticalBottomFor(anchor) - viewport.scrollOffsetY
                Rect(caretX, caretTop, caretX + cursorWidthPx, caretBottom.coerceAtLeast(caretTop + defaultLineHeightPx))
            }
        } else {
            val caretOffset = buffer.selection.end.coerceIn(0, buffer.length)
            val caretX = layoutEngine.xOffsetForChar(caretOffset)
            val caretTop = layoutEngine.verticalTopFor(caretOffset) - viewport.scrollOffsetY
            val caretBottom = layoutEngine.verticalBottomFor(caretOffset) - viewport.scrollOffsetY
            Rect(caretX, caretTop, caretX + cursorWidthPx, caretBottom.coerceAtLeast(caretTop + defaultLineHeightPx))
        }
    }

    val resolveActiveTextLayoutResult: () -> TextLayoutResult? = {
        viewport.syncLayout()
        if (viewport.viewportWidthPx <= 0) {
            null
        } else {
            val activeComp = imeController.composition?.takeIf { it.text.isNotEmpty() }
            if (activeComp != null) {
                val anchor = activeComp.anchor.coerceIn(0, buffer.length)
                layoutEngine.paragraphAtChar(anchor)?.let { spanItem ->
                    val localAnchor = (anchor - spanItem.span.startOffset).coerceIn(0, spanItem.span.text.length)
                    measureComposingParagraph(
                        textMeasurer = textMeasurer,
                        style = bodyStyle,
                        paragraphText = spanItem.span.text,
                        localAnchor = localAnchor,
                        composingText = activeComp.text,
                        maxWidthPx = viewport.viewportWidthPx,
                    )
                }
            } else {
                val caretOffset = buffer.selection.end.coerceIn(0, buffer.length)
                layoutEngine.paragraphAtChar(caretOffset)?.measured?.payload as? TextLayoutResult
            }
        }
    }

    fun performPaste(
        allowMediaOverride: Boolean? = null,
        onPlainText: (String) -> Unit = { pasted ->
            val normalized = normalizeLineEndings(pasted)
            val sel = buffer.selection
            val from = minOf(sel.start, sel.end)
            val to = maxOf(sel.start, sel.end)
            buffer.replaceRange(from, to, normalized, isolateUndo = true)
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
        },
    ) {
        if (!latestActive) return
        imeController.cancelComposition()
        navigationState.preferredX = null
        scope.launch {
            val mediaHandler = latestOnPasteMedia
            val allowMedia = (allowMediaOverride ?: true) && mediaHandler != null
            val payload = readClipboardPayload(
                clipboard = clipboard,
                allowMedia = allowMedia,
            )
            if (!latestActive) return@launch
            when (payload) {
                is DesktopClipboardPayload.MediaBatch -> {
                    mediaHandler?.invoke(payload.items)
                }
                is DesktopClipboardPayload.PlainText -> {
                    onPlainText(payload.text)
                }
                DesktopClipboardPayload.Empty -> Unit
            }
        }
    }

    Box(modifier = modifier) {
        PlatformContextMenuArea(
            items = {
                if (!active) {
                    emptyList()
                } else {
                    val currentSel = buffer.selection
                    val minSel = minOf(currentSel.start, currentSel.end)
                    val maxSel = maxOf(currentSel.start, currentSel.end)
                    buildDesktopEditorContextMenuItems(
                        active = active,
                        hasSelection = minSel < maxSel,
                        hasContent = buffer.length > 0,
                        canUndo = buffer.canUndo,
                        canRedo = buffer.canRedo,
                        cutLabel = localization.cut,
                        copyLabel = localization.copy,
                        pasteLabel = localization.paste,
                        pasteAsPlainTextLabel = pasteAsPlainTextLabel,
                        selectAllLabel = localization.selectAll,
                        undoLabel = undoLabel,
                        redoLabel = redoLabel,
                        onCut = {
                            val sel = buffer.selection
                            val from = minOf(sel.start, sel.end)
                            val to = maxOf(sel.start, sel.end)
                            if (from < to) {
                                imeController.cancelComposition()
                                navigationState.preferredX = null
                                val text = buffer.substring(from, to)
                                scope.launch {
                                    writeClipboardPlainText(clipboard, text)
                                }
                                buffer.replaceRange(from, to, "", isolateUndo = true)
                                viewport.syncLayout()
                                viewport.ensureOffsetVisible(buffer.selection.end)
                            }
                        },
                        onCopy = {
                            val sel = buffer.selection
                            val from = minOf(sel.start, sel.end)
                            val to = maxOf(sel.start, sel.end)
                            if (from < to) {
                                val text = buffer.substring(from, to)
                                scope.launch {
                                    writeClipboardPlainText(clipboard, text)
                                }
                            }
                        },
                        onPaste = { performPaste() },
                        onPasteAsPlainText = { performPaste(allowMediaOverride = false) },
                        onSelectAll = {
                            imeController.cancelComposition()
                            navigationState.preferredX = null
                            buffer.setSelection(TextRange(0, buffer.length))
                        },
                        onUndo = {
                            navigationState.preferredX = null
                            buffer.undo()
                        },
                        onRedo = {
                            navigationState.preferredX = null
                            buffer.redo()
                        },
                    )
                }
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("desktop_editor_surface")
                .semantics(mergeDescendants = false) {
                    editableText = semanticEditableText
                    textSelectionRange = selection
                    isEditable = active
                    setText { text ->
                        if (!active) return@setText false
                        imeController.cancelComposition()
                        navigationState.preferredX = null
                        buffer.replaceRange(0, buffer.length, text.text, isolateUndo = true)
                        viewport.syncLayout()
                        viewport.ensureOffsetVisible(buffer.selection.end)
                        semanticEditableText = AnnotatedString(buffer.snapshot())
                        semanticTextVersion = buffer.version
                        true
                    }
                    insertTextAtCursor { text ->
                        if (!active) return@insertTextAtCursor false
                        imeController.cancelComposition()
                        navigationState.preferredX = null
                        val currentSel = buffer.selection
                        val minSel = minOf(currentSel.start, currentSel.end)
                        val maxSel = maxOf(currentSel.start, currentSel.end)
                        buffer.replaceRange(minSel, maxSel, text.text)
                        viewport.syncLayout()
                        viewport.ensureOffsetVisible(buffer.selection.end)
                        semanticEditableText = AnnotatedString(buffer.snapshot())
                        semanticTextVersion = buffer.version
                        true
                    }
                    setSelection { start, end, _ ->
                        if (!active) return@setSelection false
                        imeController.cancelComposition()
                        navigationState.preferredX = null
                        val clampedStart = start.coerceIn(0, buffer.length)
                        val clampedEnd = end.coerceIn(0, buffer.length)
                        buffer.setSelection(TextRange(clampedStart, clampedEnd))
                        viewport.ensureOffsetVisible(clampedEnd)
                        true
                    }
                    copyText {
                        val currentSel = buffer.selection
                        val minSel = minOf(currentSel.start, currentSel.end)
                        val maxSel = maxOf(currentSel.start, currentSel.end)
                        if (minSel >= maxSel) return@copyText false
                        val copied = buffer.substring(minSel, maxSel)
                        scope.launch {
                            writeClipboardPlainText(clipboard, copied)
                        }
                        true
                    }
                    cutText {
                        if (!active) return@cutText false
                        val currentSel = buffer.selection
                        val minSel = minOf(currentSel.start, currentSel.end)
                        val maxSel = maxOf(currentSel.start, currentSel.end)
                        if (minSel >= maxSel) return@cutText false
                        imeController.cancelComposition()
                        navigationState.preferredX = null
                        val cut = buffer.substring(minSel, maxSel)
                        scope.launch {
                            writeClipboardPlainText(clipboard, cut)
                        }
                        buffer.replaceRange(minSel, maxSel, "", isolateUndo = true)
                        viewport.syncLayout()
                        viewport.ensureOffsetVisible(buffer.selection.end)
                        semanticEditableText = AnnotatedString(buffer.snapshot())
                        semanticTextVersion = buffer.version
                        true
                    }
                    pasteText {
                        if (!active) return@pasteText false
                        performPaste(
                            onPlainText = { pasted ->
                                val normalized = normalizeLineEndings(pasted)
                                val sel = buffer.selection
                                val from = minOf(sel.start, sel.end)
                                val to = maxOf(sel.start, sel.end)
                                buffer.replaceRange(from, to, normalized, isolateUndo = true)
                                viewport.syncLayout()
                                viewport.ensureOffsetVisible(buffer.selection.end)
                                semanticEditableText = AnnotatedString(buffer.snapshot())
                                semanticTextVersion = buffer.version
                            },
                        )
                        true
                    }
                }
                .alpha(targetAlpha)
                .background(noteCanvas)
                .clipToBounds()
                .focusRequester(focusRequester)
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                    if (!focusState.isFocused) {
                        imeController.flushComposition()
                    }
                }
                .focusable(enabled = active)
                .desktopTextInput(
                    active = active,
                    isFocused = isFocused,
                    imeController = imeController,
                    sessionGeneration = imeController.sessionGeneration,
                    caretRectInLocal = computeCaretRectInLocal,
                    scrollOffsetY = { viewport.scrollOffsetY },
                    textLayoutResult = resolveActiveTextLayoutResult,
                )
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
                .pointerInput(active, viewport, imeController, defaultLineHeightPx) {
                    if (!active) return@pointerInput
                    var lastTapTimeMs = 0L
                    var lastTapOffset = -1
                    var tapCount = 0
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (currentEvent.buttons.isSecondaryPressed || currentEvent.buttons.isTertiaryPressed) {
                            return@awaitEachGesture
                        }
                        imeController.flushComposition()
                        navigationState.preferredX = null
                        runCatching { focusRequester.requestFocus() }
                        viewport.syncLayout()
                        val docY = down.position.y + viewport.scrollOffsetY
                        val anchor = layoutEngine.charOffsetForPosition(down.position.x, docY)
                        val now = System.currentTimeMillis()
                        val isShift = currentEvent.keyboardModifiers.isShiftPressed
                        if (isShift) {
                            tapCount = 1
                            lastTapTimeMs = 0L
                            lastTapOffset = -1
                        } else if (now - lastTapTimeMs < DOUBLE_CLICK_MS && anchor == lastTapOffset) {
                            tapCount = if (tapCount >= 3) 1 else tapCount + 1
                            lastTapTimeMs = now
                        } else {
                            tapCount = 1
                            lastTapTimeMs = now
                            lastTapOffset = anchor
                        }
                        val (dragAnchor, initialSelection) = resolvePointerClickSelection(
                            buffer = buffer,
                            currentSelection = buffer.selection,
                            clickedOffset = anchor,
                            clickCount = tapCount,
                            shiftPressed = isShift,
                        )
                        buffer.setSelection(initialSelection)
                        down.consume()
                        var lastPointerPos = down.position
                        var hasDragged = false
                        var autoScrollJob: Job? = null
                        fun stopAutoScroll() {
                            autoScrollJob?.cancel()
                            autoScrollJob = null
                        }
                        fun updateSelectionAt(pos: Offset) {
                            val dragY = pos.y + viewport.scrollOffsetY
                            val current = layoutEngine.charOffsetForPosition(pos.x, dragY)
                            buffer.setSelection(TextRange(dragAnchor, current))
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                lastPointerPos = change.position
                                if (!hasDragged && lastPointerPos != down.position) {
                                    hasDragged = true
                                }
                                if (hasDragged) {
                                    updateSelectionAt(lastPointerPos)
                                    val edgeDelta = computeDragEdgeAutoScrollDelta(
                                        pointerY = lastPointerPos.y,
                                        viewportHeightPx = viewport.viewportHeightPx.toFloat(),
                                        lineHeightPx = defaultLineHeightPx,
                                    )
                                    if (edgeDelta != 0f) {
                                        if (autoScrollJob?.isActive != true) {
                                            autoScrollJob = scope.launch {
                                                while (isActive) {
                                                    val delta = computeDragEdgeAutoScrollDelta(
                                                        pointerY = lastPointerPos.y,
                                                        viewportHeightPx = viewport.viewportHeightPx.toFloat(),
                                                        lineHeightPx = defaultLineHeightPx,
                                                    )
                                                    if (delta == 0f) break
                                                    viewport.scrollByWheel(delta)
                                                    updateSelectionAt(lastPointerPos)
                                                    delay(DRAG_AUTOSCROLL_INTERVAL_MS)
                                                }
                                            }
                                        }
                                    } else {
                                        stopAutoScroll()
                                    }
                                }
                                change.consume()
                            }
                        } finally {
                            stopAutoScroll()
                        }
                    }
                }
                .onKeyEvent { keyEvent ->
                    if (!active) return@onKeyEvent false
                    val awtEvent = keyEvent.awtEventOrNull
                    if (awtEvent != null && awtEvent.id == java.awt.event.KeyEvent.KEY_TYPED) {
                        val ch = awtEvent.keyChar
                        if (
                            !shouldAcceptTypedKeyEvent(
                                isCtrlPressed = keyEvent.isCtrlPressed,
                                isAltPressed = keyEvent.isAltPressed,
                                isMetaPressed = keyEvent.isMetaPressed,
                                ch = ch,
                            )
                        ) {
                            return@onKeyEvent false
                        }
                        if (imeController.hasActiveComposition) return@onKeyEvent false
                        navigationState.preferredX = null
                        val sel = buffer.selection
                        val minSel = minOf(sel.start, sel.end)
                        val maxSel = maxOf(sel.start, sel.end)
                        buffer.replaceRange(minSel, maxSel, ch.toString())
                        viewport.syncLayout()
                        viewport.ensureOffsetVisible(buffer.selection.end)
                        return@onKeyEvent true
                    }
                    if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false
                    handleDesktopKeyEvent(
                        event = keyEvent,
                        buffer = buffer,
                        viewport = viewport,
                        layout = layoutEngine,
                        requestPasteText = { plainTextOnly, applyPaste ->
                            performPaste(
                                allowMediaOverride = if (plainTextOnly) false else null,
                                onPlainText = applyPaste,
                            )
                        },
                        setClipboardText = { text ->
                            scope.launch {
                                writeClipboardPlainText(clipboard, text)
                            }
                        },
                        navigationState = navigationState,
                        onCancelComposition = { imeController.cancelComposition() },
                        allowKeyDownTextInput = awtEvent == null,
                    )
                }
                .drawBehind {
                    viewport.layoutRevision
                    viewport.syncLayout()
                    val visible = layoutEngine.visibleParagraphs(
                        scrollTopPx = scrollOffsetY.toFloat(),
                        viewportHeightPx = size.height,
                    )
                    val selStart = minOf(selection.start, selection.end)
                    val selEnd = maxOf(selection.start, selection.end)
                    val activeComp = composition?.takeIf { it.text.isNotEmpty() }
                    var composingCaretRect: Rect? = null
                    var composingExtraHeightPx = 0f
                    for (item in visible) {
                        val span = item.span
                        val drawTop = item.topPx - scrollOffsetY + composingExtraHeightPx
                        if (activeComp != null && activeComp.anchor in span.startOffset..span.endOffset) {
                            val localAnchor = (activeComp.anchor - span.startOffset).coerceIn(0, span.text.length)
                            val compResult = measureComposingParagraph(
                                textMeasurer = textMeasurer,
                                style = bodyStyle,
                                paragraphText = span.text,
                                localAnchor = localAnchor,
                                composingText = activeComp.text,
                                maxWidthPx = viewport.viewportWidthPx.coerceAtLeast(1),
                            )
                            drawText(
                                textLayoutResult = compResult,
                                color = colorScheme.onSurface,
                                topLeft = Offset(0f, drawTop),
                            )
                            composingExtraHeightPx += computeComposingHeightDeltaPx(
                                composingHeightPx = compResult.size.height.toFloat(),
                                measuredHeightPx = item.measured.heightPx,
                                defaultLineHeightPx = defaultLineHeightPx,
                            )
                            val cursorIdx = (localAnchor + activeComp.cursor).coerceIn(0, compResult.layoutInput.text.length)
                            val cursorBox = compResult.getCursorRect(cursorIdx)
                            composingCaretRect = Rect(
                                left = cursorBox.left,
                                top = drawTop + cursorBox.top,
                                right = cursorBox.left + cursorWidthPx,
                                bottom = drawTop + cursorBox.bottom.coerceAtLeast(cursorBox.top + defaultLineHeightPx),
                            )
                            continue
                        }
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
                        val caretRect = composingCaretRect ?: run {
                            val caretOffset = selection.end.coerceIn(0, buffer.length)
                            val caretX = layoutEngine.xOffsetForChar(caretOffset)
                            val caretTop = layoutEngine.verticalTopFor(caretOffset) - scrollOffsetY
                            val caretBottom = layoutEngine.verticalBottomFor(caretOffset) - scrollOffsetY
                            Rect(
                                left = caretX,
                                top = caretTop,
                                right = caretX + cursorWidthPx,
                                bottom = caretBottom.coerceAtLeast(caretTop + defaultLineHeightPx),
                            )
                        }
                        if (caretRect.bottom >= 0f && caretRect.top <= size.height) {
                            drawRect(
                                color = colorScheme.primary,
                                topLeft = Offset(caretRect.left, caretRect.top),
                                size = Size(cursorWidthPx, (caretRect.bottom - caretRect.top).coerceAtLeast(defaultLineHeightPx)),
                            )
                        }
                    }
                },
            )
        }
    }
}

internal fun handleDesktopKeyEvent(
    event: KeyEvent,
    buffer: NoteBuffer,
    viewport: DesktopEditorViewport,
    layout: DesktopEditorLayout,
    requestPasteText: (plainTextOnly: Boolean, applyPaste: (String?) -> Unit) -> Unit,
    setClipboardText: (String) -> Unit,
    navigationState: DesktopNavigationState = DesktopNavigationState(),
    onCancelComposition: () -> Boolean = { false },
    allowKeyDownTextInput: Boolean = false,
): Boolean {
    val altGr = isAltGrModifier(
        isCtrlPressed = event.isCtrlPressed,
        isAltPressed = event.isAltPressed,
        isMetaPressed = event.isMetaPressed,
    )
    val primaryModifier = (event.isCtrlPressed || event.isMetaPressed) && !altGr
    val shift = event.isShiftPressed
    val selection = buffer.selection
    val minSel = minOf(selection.start, selection.end)
    val maxSel = maxOf(selection.start, selection.end)

    if (primaryModifier) {
        when (event.key) {
            Key.Z -> {
                onCancelComposition()
                navigationState.preferredX = null
                if (shift) buffer.redo() else buffer.undo()
                return true
            }
            Key.Y -> {
                onCancelComposition()
                navigationState.preferredX = null
                buffer.redo()
                return true
            }
            Key.A -> {
                onCancelComposition()
                navigationState.preferredX = null
                buffer.setSelection(TextRange(0, buffer.length))
                return true
            }
            Key.C -> {
                if (minSel < maxSel) {
                    setClipboardText(buffer.substring(minSel, maxSel))
                }
                return true
            }
            Key.X -> {
                navigationState.preferredX = null
                if (minSel < maxSel) {
                    setClipboardText(buffer.substring(minSel, maxSel))
                    buffer.replaceRange(minSel, maxSel, "", isolateUndo = true)
                    viewport.syncLayout()
                    viewport.ensureOffsetVisible(buffer.selection.end)
                }
                return true
            }
            Key.V -> {
                navigationState.preferredX = null
                requestPasteText(shift) { pasted ->
                    if (!pasted.isNullOrEmpty()) {
                        val normalized = normalizeLineEndings(pasted)
                        val currentSel = buffer.selection
                        val pasteStart = minOf(currentSel.start, currentSel.end)
                        val pasteEnd = maxOf(currentSel.start, currentSel.end)
                        buffer.replaceRange(pasteStart, pasteEnd, normalized, isolateUndo = true)
                        viewport.syncLayout()
                        viewport.ensureOffsetVisible(buffer.selection.end)
                    }
                }
                return true
            }
            Key.MoveHome -> {
                onCancelComposition()
                navigationState.preferredX = null
                val next = 0
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                viewport.ensureOffsetVisible(next)
                return true
            }
            Key.MoveEnd -> {
                onCancelComposition()
                navigationState.preferredX = null
                val next = buffer.length
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                viewport.ensureOffsetVisible(next)
                return true
            }
            Key.DirectionLeft -> {
                onCancelComposition()
                navigationState.preferredX = null
                val next = previousWordOffset(buffer, selection.end)
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                viewport.ensureOffsetVisible(next)
                return true
            }
            Key.DirectionRight -> {
                onCancelComposition()
                navigationState.preferredX = null
                val next = nextWordOffset(buffer, selection.end)
                buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
                viewport.ensureOffsetVisible(next)
                return true
            }
            Key.Backspace -> {
                navigationState.preferredX = null
                if (minSel < maxSel) {
                    buffer.replaceRange(minSel, maxSel, "")
                } else if (minSel > 0) {
                    val wordStart = previousWordOffset(buffer, minSel)
                    buffer.replaceRange(wordStart, minSel, "")
                }
                viewport.syncLayout()
                viewport.ensureOffsetVisible(buffer.selection.end)
                return true
            }
            Key.Delete -> {
                navigationState.preferredX = null
                if (minSel < maxSel) {
                    buffer.replaceRange(minSel, maxSel, "")
                } else if (maxSel < buffer.length) {
                    val wordEnd = nextWordOffset(buffer, maxSel)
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
        Key.Escape -> {
            if (onCancelComposition()) {
                return true
            }
            if (minSel < maxSel) {
                navigationState.preferredX = null
                buffer.setSelection(TextRange(selection.end))
                return true
            }
            return false
        }
        Key.DirectionLeft -> {
            onCancelComposition()
            navigationState.preferredX = null
            val next = if (!shift && minSel < maxSel) {
                minSel
            } else {
                previousCodePointOffset(buffer, selection.end)
            }
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.DirectionRight -> {
            onCancelComposition()
            navigationState.preferredX = null
            val next = if (!shift && minSel < maxSel) {
                maxSel
            } else {
                nextCodePointOffset(buffer, selection.end)
            }
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.DirectionUp -> {
            onCancelComposition()
            val targetX = navigationState.preferredX ?: layout.xOffsetForChar(selection.end).also {
                navigationState.preferredX = it
            }
            val next = layout.moveVertical(selection.end, -1, preferredX = targetX)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.DirectionDown -> {
            onCancelComposition()
            val targetX = navigationState.preferredX ?: layout.xOffsetForChar(selection.end).also {
                navigationState.preferredX = it
            }
            val next = layout.moveVertical(selection.end, 1, preferredX = targetX)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.MoveHome -> {
            onCancelComposition()
            navigationState.preferredX = null
            val startOfLine = layout.lineBoundsFor(selection.end).first
            buffer.setSelection(if (shift) TextRange(selection.start, startOfLine) else TextRange(startOfLine))
            viewport.ensureOffsetVisible(startOfLine)
            return true
        }
        Key.MoveEnd -> {
            onCancelComposition()
            navigationState.preferredX = null
            val endOfLine = layout.lineBoundsFor(selection.end).last
            buffer.setSelection(if (shift) TextRange(selection.start, endOfLine) else TextRange(endOfLine))
            viewport.ensureOffsetVisible(endOfLine)
            return true
        }
        Key.PageUp -> {
            onCancelComposition()
            val targetX = navigationState.preferredX ?: layout.xOffsetForChar(selection.end).also {
                navigationState.preferredX = it
            }
            val pageLines = visualPageLines(viewport, layout, selection.end)
            val next = layout.moveVertical(selection.end, -pageLines, preferredX = targetX)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.PageDown -> {
            onCancelComposition()
            val targetX = navigationState.preferredX ?: layout.xOffsetForChar(selection.end).also {
                navigationState.preferredX = it
            }
            val pageLines = visualPageLines(viewport, layout, selection.end)
            val next = layout.moveVertical(selection.end, pageLines, preferredX = targetX)
            buffer.setSelection(if (shift) TextRange(selection.start, next) else TextRange(next))
            viewport.ensureOffsetVisible(next)
            return true
        }
        Key.Backspace -> {
            navigationState.preferredX = null
            if (minSel < maxSel) {
                buffer.replaceRange(minSel, maxSel, "")
            } else if (minSel > 0) {
                val prev = previousCodePointOffset(buffer, minSel)
                buffer.replaceRange(prev, minSel, "")
            }
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Delete -> {
            navigationState.preferredX = null
            if (minSel < maxSel) {
                buffer.replaceRange(minSel, maxSel, "")
            } else if (maxSel < buffer.length) {
                val next = nextCodePointOffset(buffer, maxSel)
                buffer.replaceRange(maxSel, next, "")
            }
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Enter, Key.NumPadEnter -> {
            navigationState.preferredX = null
            buffer.replaceRange(minSel, maxSel, "\n")
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
        Key.Tab -> {
            if (shift || event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) {
                return false
            }
            navigationState.preferredX = null
            buffer.replaceRange(minSel, maxSel, "\t")
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
    }

    if (allowKeyDownTextInput && !event.isMetaPressed && (altGr || (!event.isCtrlPressed && !event.isAltPressed))) {
        val codePoint = event.utf16CodePoint
        if (codePoint >= 32 && codePoint != 127) {
            navigationState.preferredX = null
            val text = String(Character.toChars(codePoint))
            buffer.replaceRange(minSel, maxSel, text)
            viewport.syncLayout()
            viewport.ensureOffsetVisible(buffer.selection.end)
            return true
        }
    }
    return false
}

internal fun computeComposingHeightDeltaPx(
    composingHeightPx: Float,
    measuredHeightPx: Float,
    defaultLineHeightPx: Float,
): Float = (composingHeightPx.coerceAtLeast(defaultLineHeightPx) - measuredHeightPx).coerceAtLeast(0f)

internal fun visualPageLines(
    viewport: DesktopEditorViewport,
    layout: DesktopEditorLayout,
    offset: Int,
): Int {
    val currentLineHeight = (layout.verticalBottomFor(offset) - layout.verticalTopFor(offset))
        .coerceAtLeast(layout.defaultLineHeightPx)
        .coerceAtLeast(1f)
    return (viewport.viewportHeightPx / currentLineHeight).roundToInt().coerceAtLeast(1)
}

internal fun previousCodePointOffset(text: String, offset: Int): Int {
    val pos = offset.coerceIn(0, text.length)
    if (pos <= 0) return 0
    return if (pos >= 2 && Character.isLowSurrogate(text[pos - 1]) && Character.isHighSurrogate(text[pos - 2])) {
        pos - 2
    } else {
        pos - 1
    }
}

internal fun previousCodePointOffset(buffer: NoteBuffer, offset: Int): Int {
    val pos = offset.coerceIn(0, buffer.length)
    if (pos <= 0) return 0
    return if (
        pos >= 2 &&
        Character.isLowSurrogate(buffer.charAt(pos - 1)) &&
        Character.isHighSurrogate(buffer.charAt(pos - 2))
    ) {
        pos - 2
    } else {
        pos - 1
    }
}

internal fun nextCodePointOffset(text: String, offset: Int): Int {
    val pos = offset.coerceIn(0, text.length)
    if (pos >= text.length) return text.length
    return if (pos + 1 < text.length && Character.isHighSurrogate(text[pos]) && Character.isLowSurrogate(text[pos + 1])) {
        pos + 2
    } else {
        pos + 1
    }
}

internal fun nextCodePointOffset(buffer: NoteBuffer, offset: Int): Int {
    val len = buffer.length
    val pos = offset.coerceIn(0, len)
    if (pos >= len) return len
    return if (
        pos + 1 < len &&
        Character.isHighSurrogate(buffer.charAt(pos)) &&
        Character.isLowSurrogate(buffer.charAt(pos + 1))
    ) {
        pos + 2
    } else {
        pos + 1
    }
}

internal fun previousWordOffset(buffer: NoteBuffer, offset: Int, locale: Locale = Locale.getDefault()): Int {
    val len = buffer.length
    val pos = offset.coerceIn(0, len)
    if (pos <= 0 || len == 0) return 0
    var windowSize = WORD_WINDOW_INITIAL_CHARS
    while (true) {
        val windowStart = (pos - windowSize).coerceAtLeast(0)
        val windowEnd = (pos + WORD_WINDOW_CONTEXT_CHARS).coerceAtMost(len)
        val slice = buffer.substring(windowStart, windowEnd)
        val localResult = previousWordOffset(slice, pos - windowStart, locale)
        if (windowStart == 0 || localResult > WORD_WINDOW_CONTEXT_CHARS) {
            return windowStart + localResult
        }
        windowSize = (windowSize * 2).coerceAtMost(pos)
    }
}

internal fun nextWordOffset(buffer: NoteBuffer, offset: Int, locale: Locale = Locale.getDefault()): Int {
    val len = buffer.length
    val pos = offset.coerceIn(0, len)
    if (pos >= len || len == 0) return len
    var windowSize = WORD_WINDOW_INITIAL_CHARS
    while (true) {
        val windowStart = (pos - WORD_WINDOW_CONTEXT_CHARS).coerceAtLeast(0)
        val windowEnd = (pos + windowSize).coerceAtMost(len)
        val slice = buffer.substring(windowStart, windowEnd)
        val localResult = nextWordOffset(slice, pos - windowStart, locale)
        if (windowEnd == len || localResult < slice.length - WORD_WINDOW_CONTEXT_CHARS) {
            return windowStart + localResult
        }
        windowSize = (windowSize * 2).coerceAtMost(len - pos)
    }
}

internal fun wordBoundsAt(buffer: NoteBuffer, offset: Int, locale: Locale = Locale.getDefault()): TextRange {
    val len = buffer.length
    if (len == 0) return TextRange.Zero
    val pos = offset.coerceIn(0, len)
    var radius = WORD_WINDOW_INITIAL_CHARS / 2
    while (true) {
        val windowStart = (pos - radius).coerceAtLeast(0)
        val windowEnd = (pos + radius).coerceAtMost(len)
        val slice = buffer.substring(windowStart, windowEnd)
        val localBounds = wordBoundsAt(slice, pos - windowStart, locale)
        val leftSafe = windowStart == 0 || localBounds.start > WORD_WINDOW_CONTEXT_CHARS
        val rightSafe = windowEnd == len || localBounds.end < slice.length - WORD_WINDOW_CONTEXT_CHARS
        if (leftSafe && rightSafe) {
            return TextRange(windowStart + localBounds.start, windowStart + localBounds.end)
        }
        radius = (radius * 2).coerceAtMost(len)
    }
}

internal fun paragraphBoundsAt(buffer: NoteBuffer, offset: Int): TextRange {
    val len = buffer.length
    if (len == 0) return TextRange.Zero
    val pos = offset.coerceIn(0, len)
    var start = 0
    var scanBack = pos
    while (scanBack > 0) {
        val chunkStart = (scanBack - PARAGRAPH_SCAN_CHUNK_CHARS).coerceAtLeast(0)
        val chunk = buffer.substring(chunkStart, scanBack)
        val nl = chunk.lastIndexOf('\n')
        if (nl >= 0) {
            start = chunkStart + nl + 1
            break
        }
        scanBack = chunkStart
    }
    var end = len
    var scanForward = pos
    while (scanForward < len) {
        val chunkEnd = (scanForward + PARAGRAPH_SCAN_CHUNK_CHARS).coerceAtMost(len)
        val chunk = buffer.substring(scanForward, chunkEnd)
        val nl = chunk.indexOf('\n')
        if (nl >= 0) {
            end = scanForward + nl
            break
        }
        scanForward = chunkEnd
    }
    return TextRange(start, end)
}

internal fun resolvePointerClickSelection(
    buffer: NoteBuffer,
    currentSelection: TextRange,
    clickedOffset: Int,
    clickCount: Int,
    shiftPressed: Boolean,
    locale: Locale = Locale.getDefault(),
): Pair<Int, TextRange> {
    val len = buffer.length
    val clampedOffset = clickedOffset.coerceIn(0, len)
    if (shiftPressed) {
        val anchor = currentSelection.start.coerceIn(0, len)
        return anchor to TextRange(anchor, clampedOffset)
    }
    return when (clickCount) {
        2 -> {
            val word = wordBoundsAt(buffer, clampedOffset, locale)
            word.start to word
        }
        3 -> {
            val paragraph = paragraphBoundsAt(buffer, clampedOffset)
            paragraph.start to paragraph
        }
        else -> clampedOffset to TextRange(clampedOffset)
    }
}

internal fun previousWordOffset(text: String, offset: Int, locale: Locale = Locale.getDefault()): Int {
    val pos = offset.coerceIn(0, text.length)
    if (pos <= 0 || text.isEmpty()) return 0
    val iterator = BreakIterator.getWordInstance(locale)
    iterator.setText(text)
    var current = pos
    while (current > 0) {
        val prev = iterator.preceding(current)
        if (prev == BreakIterator.DONE) return 0
        if (!isWhitespaceRange(text, prev, current)) {
            return prev
        }
        current = prev
    }
    return 0
}

internal fun nextWordOffset(text: String, offset: Int, locale: Locale = Locale.getDefault()): Int {
    val pos = offset.coerceIn(0, text.length)
    if (pos >= text.length || text.isEmpty()) return text.length
    val iterator = BreakIterator.getWordInstance(locale)
    iterator.setText(text)
    var current = pos
    val firstNext = iterator.following(current)
    if (firstNext == BreakIterator.DONE) return text.length
    if (!isWhitespaceRange(text, current, firstNext)) {
        return firstNext
    }
    current = firstNext
    while (current < text.length) {
        val next = iterator.following(current)
        if (next == BreakIterator.DONE) return text.length
        if (!isWhitespaceRange(text, current, next)) {
            return next
        }
        current = next
    }
    return text.length
}

internal fun wordBoundsAt(text: String, offset: Int, locale: Locale = Locale.getDefault()): TextRange {
    if (text.isEmpty()) return TextRange.Zero
    val pos = offset.coerceIn(0, text.length)
    val anchor = if (pos == text.length && pos > 0) previousCodePointOffset(text, pos) else pos
    val iterator = BreakIterator.getWordInstance(locale)
    iterator.setText(text)
    val start = if (iterator.isBoundary(anchor)) anchor else iterator.preceding(anchor).coerceAtLeast(0)
    val end = iterator.following(anchor).let { if (it == BreakIterator.DONE) text.length else it }
    if (start >= end || isWhitespaceRange(text, start, end)) {
        return TextRange(pos)
    }
    return TextRange(start, end)
}

private fun isWhitespaceRange(text: String, start: Int, end: Int): Boolean {
    for (i in start until end) {
        if (!text[i].isWhitespace()) return false
    }
    return true
}

internal fun isAltGrModifier(
    isCtrlPressed: Boolean,
    isAltPressed: Boolean,
    isMetaPressed: Boolean,
): Boolean = isCtrlPressed && isAltPressed && !isMetaPressed

internal fun shouldAcceptTypedKeyEvent(
    isCtrlPressed: Boolean,
    isAltPressed: Boolean,
    isMetaPressed: Boolean,
    ch: Char,
): Boolean {
    if (!isPrintableChar(ch)) return false
    if (isMetaPressed) return false
    val altGr = isAltGrModifier(isCtrlPressed, isAltPressed, isMetaPressed)
    if (!altGr && (isCtrlPressed || isAltPressed)) return false
    return true
}

internal fun paragraphBoundsAt(text: String, offset: Int): TextRange {
    if (text.isEmpty()) return TextRange.Zero
    val pos = offset.coerceIn(0, text.length)
    val start = if (pos == 0) 0 else text.lastIndexOf('\n', pos - 1).let { if (it < 0) 0 else it + 1 }
    val end = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
    return TextRange(start, end)
}

internal fun resolvePointerClickSelection(
    text: String,
    currentSelection: TextRange,
    clickedOffset: Int,
    clickCount: Int,
    shiftPressed: Boolean,
    locale: Locale = Locale.getDefault(),
): Pair<Int, TextRange> {
    val clampedOffset = clickedOffset.coerceIn(0, text.length)
    if (shiftPressed) {
        val anchor = currentSelection.start.coerceIn(0, text.length)
        return anchor to TextRange(anchor, clampedOffset)
    }
    return when (clickCount) {
        2 -> {
            val word = wordBoundsAt(text, clampedOffset, locale)
            word.start to word
        }
        3 -> {
            val paragraph = paragraphBoundsAt(text, clampedOffset)
            paragraph.start to paragraph
        }
        else -> clampedOffset to TextRange(clampedOffset)
    }
}

internal fun computeDragEdgeAutoScrollDelta(
    pointerY: Float,
    viewportHeightPx: Float,
    lineHeightPx: Float,
): Float {
    if (viewportHeightPx <= 0f || lineHeightPx <= 0f) return 0f
    return when {
        pointerY < 0f -> {
            val overshoot = (-pointerY / lineHeightPx).coerceIn(1f, 6f)
            -lineHeightPx * 0.5f * overshoot
        }
        pointerY > viewportHeightPx -> {
            val overshoot = ((pointerY - viewportHeightPx) / lineHeightPx).coerceIn(1f, 6f)
            lineHeightPx * 0.5f * overshoot
        }
        else -> 0f
    }
}

internal fun buildDesktopEditorContextMenuItems(
    active: Boolean,
    hasSelection: Boolean,
    hasContent: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    cutLabel: String,
    copyLabel: String,
    pasteLabel: String,
    pasteAsPlainTextLabel: String,
    selectAllLabel: String,
    undoLabel: String,
    redoLabel: String,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onPasteAsPlainText: () -> Unit,
    onSelectAll: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
): List<LoomaContextMenuItem> = listOf(
    LoomaContextMenuItem(label = cutLabel, enabled = active && hasSelection, onClick = onCut),
    LoomaContextMenuItem(label = copyLabel, enabled = hasSelection, onClick = onCopy),
    LoomaContextMenuItem(label = pasteLabel, enabled = active, onClick = onPaste),
    LoomaContextMenuItem(label = pasteAsPlainTextLabel, enabled = active, onClick = onPasteAsPlainText),
    LoomaContextMenuItem(label = selectAllLabel, enabled = hasContent, onClick = onSelectAll),
    LoomaContextMenuItem(label = undoLabel, enabled = active && canUndo, onClick = onUndo),
    LoomaContextMenuItem(label = redoLabel, enabled = active && canRedo, onClick = onRedo),
)

private fun isPrintableChar(ch: Char): Boolean =
    ch != java.awt.event.KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(ch) && ch.code != 127

private const val DOUBLE_CLICK_MS = 350L
private const val DRAG_AUTOSCROLL_INTERVAL_MS = 32L
private const val SEMANTIC_TEXT_DEBOUNCE_MS = 300L
private const val WORD_WINDOW_INITIAL_CHARS = 512
private const val WORD_WINDOW_CONTEXT_CHARS = 16
private const val PARAGRAPH_SCAN_CHUNK_CHARS = 256
