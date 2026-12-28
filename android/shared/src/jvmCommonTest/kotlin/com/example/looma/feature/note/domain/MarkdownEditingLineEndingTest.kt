package com.example.looma.feature.note.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEditingLineEndingTest {

    @Test
    fun blockCommandsHandleCrlfInputsWithoutLeavingTrailingCrInContent() {
        val source = "first\r\nsecond\r\nthird"

        val heading = MarkdownEditing.apply(MarkdownCommand.Heading2, source, TextSelection(0, 5))
        assertEquals("## first\r\nsecond\r\nthird", heading.text)
        assertEquals(TextSelection(3, 8), heading.selection)

        val list = MarkdownEditing.apply(MarkdownCommand.BulletList, source, TextSelection(0, source.length))
        assertEquals("- first\r\n- second\r\n- third", list.text)

        val toggledOff = MarkdownEditing.apply(MarkdownCommand.BulletList, list.text, TextSelection(0, list.text.length))
        assertEquals(source, toggledOff.text)

        val state = MarkdownEditing.formatState("## title\r\nbody", TextSelection(3, 8))
        assertEquals(MarkdownBlockStyle.Heading, state.block)
        assertEquals(2, state.headingLevel)
    }

    @Test
    fun codeBlockTableAndDividerAvoidDuplicateNewlineBeforeCrlf() {
        val source = "alpha\r\nbeta"

        val codeBlock = MarkdownEditing.apply(MarkdownCommand.CodeBlock, source, TextSelection(0, 5))
        assertEquals("```\nalpha\n```\r\nbeta", codeBlock.text)
        assertFalse("\n\r\n" in codeBlock.text)

        val table = MarkdownEditing.apply(MarkdownCommand.Table, source, TextSelection(5, 5))
        assertTrue(table.text.startsWith("alpha\n|  |  |\n| --- | --- |\n|  |  |\r\nbeta"))

        val divider = MarkdownEditing.apply(MarkdownCommand.Divider, source, TextSelection(5, 5))
        assertEquals("alpha\n\n---\n\r\nbeta", divider.text)
    }
}
