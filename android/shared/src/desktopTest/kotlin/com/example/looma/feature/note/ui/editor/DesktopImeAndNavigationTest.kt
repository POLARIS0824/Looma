@file:OptIn(ExperimentalComposeUiApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.TextRange
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopImeAndNavigationTest {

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
    fun externalEditAndUndoFlushActiveImeComposition() {
        val buffer = NoteBuffer(initialText = "alpha", initialSelection = TextRange(5, 5))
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
            setComposingText("beta", 1)
        }
        assertNotNull(ime.composition)

        viewport.beforeExternalEdit()
        assertNull(ime.composition)
        assertEquals("alpha", buffer.snapshot())

        buffer.insertAtSelection(" gamma")
        ime.edit {
            setComposingText("temp", 1)
        }
        assertNotNull(ime.composition)

        viewport.undo()
        assertNull(ime.composition)
        assertEquals("alpha", buffer.snapshot())

        ime.edit {
            setComposingText("temp2", 1)
        }
        viewport.redo()
        assertNull(ime.composition)
        assertEquals("alpha gamma", buffer.snapshot())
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
}
