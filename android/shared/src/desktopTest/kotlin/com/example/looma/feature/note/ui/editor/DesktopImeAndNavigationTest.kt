@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.note.domain.MarkdownCommand
import java.awt.datatransfer.DataFlavor
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DesktopImeAndNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val stubMeasurer = object : DesktopParagraphMeasurer {
        override val defaultLineHeightPx: Float = 20f
        override val defaultFirstBaselinePx: Int = 16
        override val estimatedCharWidthPx: Float = 8f

        override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph =
            MeasuredParagraph(
                lines = listOf(
                    VisualLineSlice(
                        localStart = 0,
                        localEnd = paragraphText.length,
                        topPx = 0f,
                        bottomPx = defaultLineHeightPx,
                    ),
                ),
                heightPx = defaultLineHeightPx,
                firstBaselinePx = defaultFirstBaselinePx,
                xForLocalOffset = { offset -> offset * estimatedCharWidthPx },
                localOffsetForPosition = { x, _ ->
                    (x / estimatedCharWidthPx).toInt().coerceIn(0, paragraphText.length)
                },
            )
    }

    @Test
    fun imePreeditCommitFinishAndCancelMaintainPieceTableIntegrity() {
        val buffer = NoteBuffer(initialText = "Hello ", initialSelection = TextRange(6, 6))
        val controller = NoteEditorController(buffer)
        lateinit var ime: DesktopImeController
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = DesktopEditorLayout(stubMeasurer),
            onFlushComposition = { ime.flushComposition() },
        )
        viewport.updateViewportSize(600, 400)
        ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            setComposingText("nihao", 1)
        }
        assertTrue(ime.hasActiveComposition)
        assertEquals("nihao", ime.composition?.text)
        assertEquals("Hello ", buffer.snapshot())
        assertEquals("Hello nihao", ime.textEditorState().toString())
        assertEquals(TextRange(6, 11), ime.textEditorState().composition)

        ime.edit {
            setComposingText("ni", 1)
        }
        assertEquals("ni", ime.composition?.text)
        assertEquals("Hello ", buffer.snapshot())

        ime.edit {
            commitText("你好", 1)
        }
        assertFalse(ime.hasActiveComposition)
        assertNull(ime.composition)
        assertEquals("Hello 你好", buffer.snapshot())
        assertEquals(TextRange(8, 8), buffer.selection)

        ime.edit {
            setComposingText("shijie", 1)
        }
        assertTrue(ime.cancelComposition())
        assertNull(ime.composition)
        assertEquals("Hello 你好", buffer.snapshot())

        ime.edit {
            setComposingText("世界", 1)
            finishComposingText()
        }
        assertNull(ime.composition)
        assertEquals("Hello 你好世界", buffer.snapshot())
    }

    @Test
    fun imeDeleteSurroundingInCodePointsDeletesWholeEmoji() {
        val buffer = NoteBuffer(initialText = "A😀B", initialSelection = TextRange(3, 3))
        val controller = NoteEditorController(buffer)
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = DesktopEditorLayout(stubMeasurer),
        )
        viewport.updateViewportSize(600, 400)
        val ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            deleteSurroundingTextInCodePoints(lengthBeforeCursor = 1, lengthAfterCursor = 0)
        }
        assertEquals("AB", buffer.snapshot())
        assertEquals(TextRange(1, 1), buffer.selection)
    }

    @Test
    fun externalEditCommitsAndUndoRedoCancelActiveImeComposition() {
        val buffer = NoteBuffer(initialText = "alpha", initialSelection = TextRange(5, 5))
        val controller = NoteEditorController(buffer)
        lateinit var ime: DesktopImeController
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = DesktopEditorLayout(stubMeasurer),
            onFlushComposition = { ime.flushComposition() },
            onCancelComposition = { ime.cancelComposition() },
        )
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            setComposingText("beta", 1)
        }
        assertNotNull(ime.composition)
        assertEquals("alpha", buffer.snapshot())

        viewport.beforeExternalEdit()
        assertNull(ime.composition)
        assertEquals("alphabeta", buffer.snapshot())
        assertEquals(TextRange(9, 9), buffer.selection)

        buffer.insertAtSelection(" gamma")
        assertEquals("alphabeta gamma", buffer.snapshot())

        ime.edit {
            setComposingText("temp", 1)
        }
        assertNotNull(ime.composition)

        viewport.undo()
        assertNull(ime.composition)
        assertEquals("alphabeta", buffer.snapshot())

        ime.edit {
            setComposingText("temp2", 1)
        }
        viewport.redo()
        assertNull(ime.composition)
        assertEquals("alphabeta gamma", buffer.snapshot())
    }

    @Test
    fun toolbarFormattingAndInsertAtSelectionCommitActivePreeditBeforeComputingOffsets() {
        val buffer = NoteBuffer(initialText = "Hello ", initialSelection = TextRange(6, 6))
        val controller = NoteEditorController(buffer)
        lateinit var ime: DesktopImeController
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = DesktopEditorLayout(stubMeasurer),
            onFlushComposition = { ime.flushComposition() },
            onCancelComposition = { ime.cancelComposition() },
        )
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            setComposingText("你好", 1)
        }
        assertEquals("Hello ", buffer.snapshot())

        buffer.apply(MarkdownCommand.Bold)
        assertNull(ime.composition)
        assertEquals("Hello 你好****", buffer.snapshot())
        assertEquals(TextRange(10, 10), buffer.selection)

        ime.edit {
            setComposingText("世界", 1)
        }
        buffer.insertAtSelection("!")
        assertNull(ime.composition)
        assertEquals("Hello 你好**世界!**", buffer.snapshot())
        assertEquals(TextRange(13, 13), buffer.selection)
    }

    @Test
    fun setComposingRegionLiftsNonEmptyBufferSliceIntoComposition() {
        val buffer = NoteBuffer(initialText = "Hello 世界!", initialSelection = TextRange(8, 8))
        val controller = NoteEditorController(buffer)
        lateinit var ime: DesktopImeController
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = DesktopEditorLayout(stubMeasurer),
            onFlushComposition = { ime.flushComposition() },
            onCancelComposition = { ime.cancelComposition() },
        )
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            setComposingRegion(6, 8)
        }
        assertEquals(DesktopImeComposition(anchor = 6, text = "世界", cursor = 2), ime.composition)
        assertEquals("Hello !", buffer.snapshot())
        assertEquals("Hello 世界!", ime.textEditorState().toString())
        assertEquals(TextRange(6, 8), ime.textEditorState().composition)
        assertEquals(TextRange(8, 8), ime.textEditorState().selection)

        ime.edit {
            commitText("世界观", 1)
        }
        assertNull(ime.composition)
        assertEquals("Hello 世界观!", buffer.snapshot())
        assertEquals(TextRange(9, 9), buffer.selection)

        ime.edit {
            setComposingRegion(6, 9)
        }
        assertEquals(DesktopImeComposition(anchor = 6, text = "世界观", cursor = 3), ime.composition)
        ime.edit {
            setComposingRegion(6, 6)
        }
        assertNull(ime.composition)
        assertEquals("Hello 世界观!", buffer.snapshot())
    }

    @Test
    fun escapeAndUndoCancelPreeditWithoutWritingToBuffer() {
        val buffer = NoteBuffer(initialText = "base", initialSelection = TextRange(4, 4))
        val controller = NoteEditorController(buffer)
        val layout = DesktopEditorLayout(stubMeasurer)
        lateinit var ime: DesktopImeController
        val viewport = DesktopEditorViewport(
            controller = controller,
            layout = layout,
            onFlushComposition = { ime.flushComposition() },
            onCancelComposition = { ime.cancelComposition() },
        )
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        ime = DesktopImeController(buffer = buffer, viewport = viewport)

        ime.edit {
            setComposingText("pinyin", 1)
        }
        val escapeKey = KeyEvent(key = Key.Escape, type = KeyEventType.KeyDown)
        assertTrue(
            handleDesktopKeyEvent(
                event = escapeKey,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, _ -> },
                setClipboardText = {},
                onCancelComposition = { ime.cancelComposition() },
            ),
        )
        assertNull(ime.composition)
        assertEquals("base", buffer.snapshot())

        ime.edit {
            setComposingText("more", 1)
        }
        val ctrlZ = KeyEvent(key = Key.Z, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlZ,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, _ -> },
                setClipboardText = {},
                onCancelComposition = { ime.cancelComposition() },
            ),
        )
        assertNull(ime.composition)
        assertEquals("base", buffer.snapshot())
    }

    @Test
    fun composingWrapHeightDeltaComputesAdditionalHeightForSubsequentParagraphs() {
        assertEquals(
            40f,
            computeComposingHeightDeltaPx(
                composingHeightPx = 60f,
                measuredHeightPx = 20f,
                defaultLineHeightPx = 20f,
            ),
        )
        assertEquals(
            0f,
            computeComposingHeightDeltaPx(
                composingHeightPx = 20f,
                measuredHeightPx = 20f,
                defaultLineHeightPx = 20f,
            ),
        )
        assertEquals(
            0f,
            computeComposingHeightDeltaPx(
                composingHeightPx = 10f,
                measuredHeightPx = 20f,
                defaultLineHeightPx = 20f,
            ),
        )
    }

    @Test
    fun focusLossCommitsActivePreeditAndZoomUpdatesCaretMetricsWithoutRestartingSession() {
        val buffer = NoteBuffer(initialText = "Hello ", initialSelection = TextRange(6, 6))
        val controller = NoteEditorController(buffer)
        val otherFocusRequester = FocusRequester()
        var zoomScale by mutableFloatStateOf(1f)
        var sessionStartCount = 0
        var activeRequest: PlatformTextInputMethodRequest? = null

        composeRule.setContent {
            InterceptPlatformTextInput(
                interceptor = { request, _ ->
                    sessionStartCount++
                    activeRequest = request
                    awaitCancellation()
                },
            ) {
                CompositionLocalProvider(LocalDensity provides Density(density = zoomScale, fontScale = 1f)) {
                    LoomaTheme {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .focusRequester(otherFocusRequester)
                                    .focusable(),
                            )
                            NoteBodyEditor(
                                controller = controller,
                                active = true,
                                onScrollChanged = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            controller.requestFocus()
        }
        composeRule.waitForIdle()

        assertEquals(1, sessionStartCount)
        val request = activeRequest
        assertNotNull(request)
        assertNotNull(request!!.textLayoutResult())

        composeRule.runOnUiThread {
            request.editText {
                setComposingText("你好", 1)
            }
        }
        composeRule.waitForIdle()
        assertEquals("Hello ", buffer.snapshot())
        assertEquals("Hello 你好", request.state.toString())

        val rectAt1x = request.focusedRectInRoot()
        assertNotNull(rectAt1x)

        zoomScale = 2f
        composeRule.waitForIdle()

        assertEquals(1, sessionStartCount)
        val rectAt2x = request.focusedRectInRoot()
        assertNotNull(rectAt2x)
        assertTrue(rectAt2x!!.height > rectAt1x!!.height)
        assertNotNull(request.textLayoutResult())

        composeRule.runOnUiThread {
            otherFocusRequester.requestFocus()
        }
        composeRule.waitForIdle()

        assertEquals("Hello 你好", buffer.snapshot())
        assertEquals(TextRange(8, 8), buffer.selection)
    }

    @Test
    fun unicodeCodePointSteppingAndCjkWordBoundsWorkCorrectly() {
        val emojiText = "A😀B"
        assertEquals(1, nextCodePointOffset(emojiText, 0))
        assertEquals(3, nextCodePointOffset(emojiText, 1))
        assertEquals(4, nextCodePointOffset(emojiText, 3))
        assertEquals(3, previousCodePointOffset(emojiText, 4))
        assertEquals(1, previousCodePointOffset(emojiText, 3))
        assertEquals(0, previousCodePointOffset(emojiText, 1))

        val cjk = "今天天气真好，我们去散步吧"
        val firstStep = nextWordOffset(cjk, 0, Locale.SIMPLIFIED_CHINESE)
        assertTrue(firstStep in 1 until cjk.length)
        val backStep = previousWordOffset(cjk, cjk.length, Locale.SIMPLIFIED_CHINESE)
        assertTrue(backStep in 1 until cjk.length)
        val bounds = wordBoundsAt(cjk, 0, Locale.SIMPLIFIED_CHINESE)
        assertTrue(bounds.start == 0 && bounds.end in 1 until cjk.length)
    }

    @Test
    fun desktopEditorFocusHostRoutesSelectAllAndEscapeWhenRegistered() {
        val host = DesktopEditorFocusHost()
        assertFalse(host.selectAll())
        assertFalse(host.escape())

        var selectedAll = false
        var escaped = false
        val callbacks = DesktopEditorFocusCallbacks(
            onSelectAll = {
                selectedAll = true
                true
            },
            onEscape = {
                escaped = true
                true
            },
        )
        host.register(callbacks)
        assertTrue(host.selectAll())
        assertTrue(selectedAll)
        assertTrue(host.escape())
        assertTrue(escaped)

        host.unregister(callbacks)
        assertFalse(host.selectAll())
        assertFalse(host.escape())
    }

    @Test
    fun pieceTableTextEngineNormalizesCrlfAndLoneCrOnInitAndReplace() {
        val engine = PieceTableTextEngine(initialText = "a\r\nb\rc")
        assertEquals("a\nb\nc", engine.snapshot())
        assertEquals(5, engine.length)

        engine.replace(1, 2, "\r\nX\rY\n", isolateUndo = true)
        assertEquals("a\nX\nY\nb\nc", engine.snapshot())
        assertFalse('\r' in engine.snapshot())
        assertEquals(TextRange(6, 6), engine.readSelection())

        assertTrue(engine.undo())
        assertEquals("a\nb\nc", engine.snapshot())
        assertTrue(engine.redo())
        assertEquals("a\nX\nY\nb\nc", engine.snapshot())
    }

    @Test
    fun altGrTypedAndKeyDownFilteringAllowsPrintableSymbolsAndPreservesShortcuts() {
        for (ch in listOf('@', '{', '}', '[', ']', '\\', '|', '~', '€')) {
            assertTrue(
                shouldAcceptTypedKeyEvent(
                    isCtrlPressed = true,
                    isAltPressed = true,
                    isMetaPressed = false,
                    ch = ch,
                ),
            )
        }
        assertTrue(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = false,
                isAltPressed = false,
                isMetaPressed = false,
                ch = 'a',
            ),
        )
        assertFalse(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = true,
                isAltPressed = false,
                isMetaPressed = false,
                ch = 'a',
            ),
        )
        assertFalse(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = false,
                isAltPressed = true,
                isMetaPressed = false,
                ch = 'f',
            ),
        )
        assertFalse(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = false,
                isAltPressed = false,
                isMetaPressed = true,
                ch = 'c',
            ),
        )
        assertFalse(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = true,
                isAltPressed = true,
                isMetaPressed = true,
                ch = '@',
            ),
        )
        assertFalse(
            shouldAcceptTypedKeyEvent(
                isCtrlPressed = true,
                isAltPressed = true,
                isMetaPressed = false,
                ch = '\u0003',
            ),
        )

        val buffer = NoteBuffer(initialText = "ab", initialSelection = TextRange(2, 2))
        val controller = NoteEditorController(buffer)
        val layout = DesktopEditorLayout(stubMeasurer)
        val viewport = DesktopEditorViewport(controller = controller, layout = layout)
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        var clipboardText: String? = null

        val altGrAt = KeyEvent(
            key = Key.Q,
            type = KeyEventType.KeyDown,
            codePoint = '@'.code,
            isCtrlPressed = true,
            isAltPressed = true,
        )
        assertTrue(
            handleDesktopKeyEvent(
                event = altGrAt,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("ab@", buffer.snapshot())

        val altF = KeyEvent(
            key = Key.F,
            type = KeyEventType.KeyDown,
            codePoint = 'f'.code,
            isAltPressed = true,
        )
        assertFalse(
            handleDesktopKeyEvent(
                event = altF,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("ab@", buffer.snapshot())

        val ctrlA = KeyEvent(key = Key.A, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlA,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals(TextRange(0, 3), buffer.selection)

        val ctrlC = KeyEvent(key = Key.C, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlC,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("ab@", clipboardText)

        val ctrlX = KeyEvent(key = Key.X, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlX,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("", buffer.snapshot())

        val ctrlZ = KeyEvent(key = Key.Z, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlZ,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("ab@", buffer.snapshot())

        val ctrlY = KeyEvent(key = Key.Y, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlY,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("", buffer.snapshot())

        val ctrlV = KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertTrue(
            handleDesktopKeyEvent(
                event = ctrlV,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, apply -> apply(clipboardText) },
                setClipboardText = { clipboardText = it },
                allowKeyDownTextInput = true,
            ),
        )
        assertEquals("ab@", buffer.snapshot())
    }

    @Test
    fun shiftTabAndCtrlTabReleaseFocusWhilePlainTabInsertsTab() {
        val buffer = NoteBuffer(initialText = "hello", initialSelection = TextRange(5, 5))
        val controller = NoteEditorController(buffer)
        val layout = DesktopEditorLayout(stubMeasurer)
        val viewport = DesktopEditorViewport(controller = controller, layout = layout)
        viewport.bind {}
        viewport.updateViewportSize(600, 400)

        val shiftTab = KeyEvent(key = Key.Tab, type = KeyEventType.KeyDown, isShiftPressed = true)
        assertFalse(
            handleDesktopKeyEvent(
                event = shiftTab,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, _ -> },
                setClipboardText = {},
            ),
        )
        assertEquals("hello", buffer.snapshot())

        val ctrlTab = KeyEvent(key = Key.Tab, type = KeyEventType.KeyDown, isCtrlPressed = true)
        assertFalse(
            handleDesktopKeyEvent(
                event = ctrlTab,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, _ -> },
                setClipboardText = {},
            ),
        )
        assertEquals("hello", buffer.snapshot())

        val plainTab = KeyEvent(key = Key.Tab, type = KeyEventType.KeyDown)
        assertTrue(
            handleDesktopKeyEvent(
                event = plainTab,
                buffer = buffer,
                viewport = viewport,
                layout = layout,
                requestPasteText = { _, _ -> },
                setClipboardText = {},
            ),
        )
        assertEquals("hello\t", buffer.snapshot())
        assertEquals(TextRange(6, 6), buffer.selection)
    }

    @Test
    fun paragraphBoundsShiftClickEdgeAutoScrollAndContextMenuStateWorkCorrectly() {
        assertEquals(TextRange.Zero, paragraphBoundsAt("", 0))
        val doc = "first para\nsecond para\n\nlast"
        assertEquals(TextRange(0, 10), paragraphBoundsAt(doc, 0))
        assertEquals(TextRange(0, 10), paragraphBoundsAt(doc, 10))
        assertEquals(TextRange(11, 22), paragraphBoundsAt(doc, 14))
        assertEquals(TextRange(23, 23), paragraphBoundsAt(doc, 23))
        assertEquals(TextRange(24, 28), paragraphBoundsAt(doc, 28))

        val (singleAnchor, singleRange) = resolvePointerClickSelection(
            text = doc,
            currentSelection = TextRange(2, 2),
            clickedOffset = 7,
            clickCount = 1,
            shiftPressed = false,
            locale = Locale.US,
        )
        assertEquals(7, singleAnchor)
        assertEquals(TextRange(7, 7), singleRange)

        val (shiftAnchor, shiftRange) = resolvePointerClickSelection(
            text = doc,
            currentSelection = TextRange(2, 5),
            clickedOffset = 15,
            clickCount = 1,
            shiftPressed = true,
            locale = Locale.US,
        )
        assertEquals(2, shiftAnchor)
        assertEquals(TextRange(2, 15), shiftRange)

        val (tripleAnchor, tripleRange) = resolvePointerClickSelection(
            text = doc,
            currentSelection = TextRange(0, 0),
            clickedOffset = 14,
            clickCount = 3,
            shiftPressed = false,
            locale = Locale.US,
        )
        assertEquals(11, tripleAnchor)
        assertEquals(TextRange(11, 22), tripleRange)

        assertEquals(0f, computeDragEdgeAutoScrollDelta(pointerY = 50f, viewportHeightPx = 200f, lineHeightPx = 20f))
        assertTrue(computeDragEdgeAutoScrollDelta(pointerY = -20f, viewportHeightPx = 200f, lineHeightPx = 20f) < 0f)
        assertTrue(computeDragEdgeAutoScrollDelta(pointerY = 240f, viewportHeightPx = 200f, lineHeightPx = 20f) > 0f)

        val collapsedItems = buildDesktopEditorContextMenuItems(
            active = true,
            hasSelection = false,
            hasContent = true,
            canUndo = true,
            canRedo = false,
            cutLabel = "Cut",
            copyLabel = "Copy",
            pasteLabel = "Paste",
            pasteAsPlainTextLabel = "Paste as plain text",
            selectAllLabel = "Select All",
            undoLabel = "Undo",
            redoLabel = "Redo",
            onCut = {},
            onCopy = {},
            onPaste = {},
            onPasteAsPlainText = {},
            onSelectAll = {},
            onUndo = {},
            onRedo = {},
        ).associate { it.label to it.enabled }
        assertEquals(false, collapsedItems["Cut"])
        assertEquals(false, collapsedItems["Copy"])
        assertEquals(true, collapsedItems["Paste"])
        assertEquals(true, collapsedItems["Paste as plain text"])
        assertEquals(true, collapsedItems["Select All"])
        assertEquals(true, collapsedItems["Undo"])
        assertEquals(false, collapsedItems["Redo"])
    }

    @Test
    fun editorSurfaceExposesAccessibilitySemanticsAndActions() {
        val clipboard = object : Clipboard {
            private var entry: ClipEntry? = null
            override suspend fun getClipEntry(): ClipEntry? = entry
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                entry = clipEntry
            }
            fun text(): String? {
                val transferable = entry?.asAwtTransferable ?: return null
                if (!transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) return null
                return transferable.getTransferData(DataFlavor.stringFlavor) as? String
            }
        }
        val buffer = NoteBuffer(initialText = "Hello Looma", initialSelection = TextRange(0, 5))
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                LoomaTheme {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        val initialNode = surface.fetchSemanticsNode()
        assertEquals(AnnotatedString("Hello Looma"), initialNode.config[SemanticsProperties.EditableText])
        assertEquals(TextRange(0, 5), initialNode.config[SemanticsProperties.TextSelectionRange])
        assertEquals(true, initialNode.config[SemanticsProperties.IsEditable])

        val copyAction = initialNode.config[SemanticsActions.CopyText].action
        assertNotNull(copyAction)
        composeRule.runOnUiThread {
            assertTrue(copyAction!!.invoke())
        }
        composeRule.waitForIdle()
        assertEquals("Hello", clipboard.text())

        val cutAction = surface.fetchSemanticsNode().config[SemanticsActions.CutText].action
        assertNotNull(cutAction)
        composeRule.runOnUiThread {
            assertTrue(cutAction!!.invoke())
        }
        composeRule.waitForIdle()
        assertEquals(" Looma", buffer.snapshot())
        assertEquals(AnnotatedString(" Looma"), surface.fetchSemanticsNode().config[SemanticsProperties.EditableText])

        val pasteAction = surface.fetchSemanticsNode().config[SemanticsActions.PasteText].action
        assertNotNull(pasteAction)
        composeRule.runOnUiThread {
            assertTrue(pasteAction!!.invoke())
        }
        composeRule.waitForIdle()
        assertEquals("Hello Looma", buffer.snapshot())

        val setSelectionAction = surface.fetchSemanticsNode().config[SemanticsActions.SetSelection].action
        assertNotNull(setSelectionAction)
        composeRule.runOnUiThread {
            assertTrue(setSelectionAction!!.invoke(6, 11, false))
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(6, 11), surface.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])

        val insertAction = surface.fetchSemanticsNode().config[SemanticsActions.InsertTextAtCursor].action
        assertNotNull(insertAction)
        composeRule.runOnUiThread {
            assertTrue(insertAction!!.invoke(AnnotatedString("World")))
        }
        composeRule.waitForIdle()
        assertEquals("Hello World", buffer.snapshot())

        val setTextAction = surface.fetchSemanticsNode().config[SemanticsActions.SetText].action
        assertNotNull(setTextAction)
        composeRule.runOnUiThread {
            assertTrue(setTextAction!!.invoke(AnnotatedString("Replaced")))
        }
        composeRule.waitForIdle()
        assertEquals("Replaced", buffer.snapshot())
        assertEquals(AnnotatedString("Replaced"), surface.fetchSemanticsNode().config[SemanticsProperties.EditableText])
    }

    @Test
    fun rangedReadsWordSteppingAndImeStateAvoidFullDocumentSnapshots() {
        val longToken = "x".repeat(700)
        val initial = "Prefix $longToken middle 今天天气真好，我们去散步吧 A😀B\nSecond line here"
        val delegate = PieceTableTextEngine(initial)
        var snapshotCalls = 0
        val trackingEngine = object : NoteTextEngine by delegate {
            override fun snapshot(): String {
                snapshotCalls++
                return delegate.snapshot()
            }
        }
        val buffer = NoteBuffer(initialText = initial, initialSelection = TextRange(10, 10), engine = trackingEngine)
        val controller = NoteEditorController(buffer)
        val layout = DesktopEditorLayout(stubMeasurer)
        val viewport = DesktopEditorViewport(controller, layout)
        viewport.bind {}
        viewport.updateViewportSize(600, 400)
        val ime = DesktopImeController(buffer, viewport)

        buffer.replaceRange(6, 6, "!", isolateUndo = true)
        viewport.syncLayout()
        val snapshotsAfterSetup = snapshotCalls
        val expectedText = delegate.snapshot()

        assertEquals(expectedText.substring(0, 20), buffer.substring(0, 20))
        assertEquals(expectedText.substring(700, expectedText.length), buffer.substring(700, expectedText.length))
        for (idx in listOf(0, 6, 7, 710, expectedText.length - 1)) {
            assertEquals(expectedText[idx], buffer.charAt(idx))
        }

        val testOffsets = listOf(0, 5, 10, 705, 720, expectedText.indexOf("今天") + 2, expectedText.length)
        for (offset in testOffsets) {
            assertEquals(
                previousWordOffset(expectedText, offset, Locale.SIMPLIFIED_CHINESE),
                previousWordOffset(buffer, offset, Locale.SIMPLIFIED_CHINESE),
            )
            assertEquals(
                nextWordOffset(expectedText, offset, Locale.SIMPLIFIED_CHINESE),
                nextWordOffset(buffer, offset, Locale.SIMPLIFIED_CHINESE),
            )
            assertEquals(
                wordBoundsAt(expectedText, offset, Locale.SIMPLIFIED_CHINESE),
                wordBoundsAt(buffer, offset, Locale.SIMPLIFIED_CHINESE),
            )
            assertEquals(
                paragraphBoundsAt(expectedText, offset),
                paragraphBoundsAt(buffer, offset),
            )
        }

        val keys = listOf(
            KeyEvent(key = Key.DirectionRight, type = KeyEventType.KeyDown),
            KeyEvent(key = Key.DirectionLeft, type = KeyEventType.KeyDown),
            KeyEvent(key = Key.DirectionRight, type = KeyEventType.KeyDown, isCtrlPressed = true),
            KeyEvent(key = Key.DirectionLeft, type = KeyEventType.KeyDown, isCtrlPressed = true),
            KeyEvent(key = Key.A, type = KeyEventType.KeyDown, codePoint = 'a'.code),
            KeyEvent(key = Key.Backspace, type = KeyEventType.KeyDown),
        )
        for (key in keys) {
            assertTrue(
                handleDesktopKeyEvent(
                    event = key,
                    buffer = buffer,
                    viewport = viewport,
                    layout = layout,
                    requestPasteText = { _, _ -> },
                    setClipboardText = {},
                    allowKeyDownTextInput = true,
                ),
            )
        }

        ime.edit {
            setComposingText("拼音", 1)
        }
        val state = ime.textEditorState()
        val compRange = state.composition
        assertNotNull(compRange)
        assertEquals(buffer.length + 2, state.length)
        assertEquals('拼', state[compRange!!.start])
        assertEquals('音', state[compRange.start + 1])
        assertEquals("拼音", state.subSequence(compRange.start, compRange.end).toString())
        val windowStart = (compRange.start - 3).coerceAtLeast(0)
        val windowEnd = (compRange.end + 3).coerceAtMost(state.length)
        assertTrue(state.subSequence(windowStart, windowEnd).toString().contains("拼音"))

        assertEquals(snapshotsAfterSetup, snapshotCalls)
    }

    @Test
    fun typingInEditorSurfaceDoesNotEagerlySnapshotForSemanticsUntilQueried() {
        val initial = (0 until 50).joinToString("\n") { "Line $it sample text" }
        val delegate = PieceTableTextEngine(initial)
        var snapshotCalls = 0
        val trackingEngine = object : NoteTextEngine by delegate {
            override fun snapshot(): String {
                snapshotCalls++
                return delegate.snapshot()
            }
        }
        val buffer = NoteBuffer(initialText = initial, initialSelection = TextRange(5, 5), engine = trackingEngine)
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            LoomaTheme {
                NoteBodyEditor(
                    controller = controller,
                    active = true,
                    onScrollChanged = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        composeRule.waitForIdle()
        val snapshotsAfterInitialRender = snapshotCalls

        composeRule.runOnUiThread {
            buffer.replaceRange(5, 5, "a")
            buffer.replaceRange(6, 6, "b")
            buffer.replaceRange(7, 7, "c")
            buffer.replaceRange(6, 8, "")
        }
        composeRule.waitForIdle()

        assertEquals(snapshotsAfterInitialRender, snapshotCalls)

        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        val semanticText = surface.fetchSemanticsNode().config[SemanticsProperties.EditableText]
        assertEquals(AnnotatedString(delegate.snapshot()), semanticText)
    }
}
