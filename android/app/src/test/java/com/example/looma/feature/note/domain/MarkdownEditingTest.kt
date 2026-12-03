package com.example.looma.feature.note.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEditingTest {

    @Test
    fun inlineStylesWrapAndUnwrapWithCollapsedCaret() {
        val cases = listOf(
            MarkdownCommand.Bold to "**",
            MarkdownCommand.Italic to "*",
            MarkdownCommand.Strikethrough to "~~",
            MarkdownCommand.Highlight to "==",
            MarkdownCommand.InlineCode to "`",
        )
        for ((command, marker) in cases) {
            val wrapped = MarkdownEditing.apply(command, "hello ", TextSelection(6, 6))
            assertEquals("hello $marker$marker", wrapped.text)
            assertEquals(TextSelection(6 + marker.length, 6 + marker.length), wrapped.selection)

            val unwrapped = MarkdownEditing.apply(command, wrapped.text, wrapped.selection)
            assertEquals("hello ", unwrapped.text)
            assertEquals(TextSelection(6, 6), unwrapped.selection)
        }
    }

    @Test
    fun inlineStylesWrapAndUnwrapSelectionOutsideInsideAndPartial() {
        val wrapped = MarkdownEditing.apply(MarkdownCommand.Bold, "hello world", TextSelection(6, 11))
        assertEquals("hello **world**", wrapped.text)
        assertEquals(TextSelection(8, 13), wrapped.selection)

        val unwrappedOutside = MarkdownEditing.apply(MarkdownCommand.Bold, wrapped.text, TextSelection(8, 13))
        assertEquals("hello world", unwrappedOutside.text)
        assertEquals(TextSelection(6, 11), unwrappedOutside.selection)

        val unwrappedInside = MarkdownEditing.apply(MarkdownCommand.Bold, wrapped.text, TextSelection(6, 15))
        assertEquals("hello world", unwrappedInside.text)
        assertEquals(TextSelection(6, 11), unwrappedInside.selection)

        val unwrappedPartial = MarkdownEditing.apply(
            MarkdownCommand.Bold,
            "**hello world**",
            TextSelection(2, 7),
        )
        assertEquals("hello world", unwrappedPartial.text)
        assertEquals(TextSelection(0, 5), unwrappedPartial.selection)

        val unwrappedCaret = MarkdownEditing.apply(
            MarkdownCommand.Bold,
            "**hello**",
            TextSelection(4, 4),
        )
        assertEquals("hello", unwrappedCaret.text)
        assertEquals(TextSelection(2, 2), unwrappedCaret.selection)
    }

    @Test
    fun inlineCodeUnwrapsExistingSpanAndWrapsNearOtherBackticks() {
        val unwrappedSpan = MarkdownEditing.apply(MarkdownCommand.InlineCode, "a `x` b", TextSelection(3, 4))
        assertEquals("a x b", unwrappedSpan.text)
        assertEquals(TextSelection(2, 3), unwrappedSpan.selection)

        val wrappedNearBackticks = MarkdownEditing.apply(
            MarkdownCommand.InlineCode,
            "code `x` here",
            TextSelection(9, 13),
        )
        assertEquals("code `x` `here`", wrappedNearBackticks.text)
        assertEquals(TextSelection(10, 14), wrappedNearBackticks.selection)
    }

    @Test
    fun applyInsideFencedCodeBlockAndInlineCodeInsertsMarkersNormally() {
        val inFence = MarkdownEditing.apply(MarkdownCommand.Bold, "```\nhello\n```", TextSelection(4, 9))
        assertEquals("```\n**hello**\n```", inFence.text)
        assertEquals(TextSelection(6, 11), inFence.selection)

        val inInlineCode = MarkdownEditing.apply(MarkdownCommand.Bold, "`hello`", TextSelection(1, 6))
        assertEquals("`**hello**`", inInlineCode.text)
        assertEquals(TextSelection(3, 8), inInlineCode.selection)
    }

    @Test
    fun mixedSelectionSpanningStyledAndUnstyledTextWrapsWholeSelection() {
        val boldMixed = MarkdownEditing.apply(MarkdownCommand.Bold, "**bold** plain", TextSelection(0, 14))
        assertEquals("****bold** plain**", boldMixed.text)
        assertEquals(TextSelection(2, 16), boldMixed.selection)

        val italicMixed = MarkdownEditing.apply(MarkdownCommand.Italic, "hello *world*", TextSelection(0, 13))
        assertEquals("*hello *world**", italicMixed.text)
        assertEquals(TextSelection(1, 14), italicMixed.selection)
    }

    @Test
    fun inlineStylesHandleReversedSelectionAndNestedBoldItalic() {
        val reversed = MarkdownEditing.apply(MarkdownCommand.Italic, "hello", TextSelection(5, 0))
        assertEquals("*hello*", reversed.text)
        assertEquals(TextSelection(1, 6), reversed.selection)

        val addItalicToBold = MarkdownEditing.apply(MarkdownCommand.Italic, "**hello**", TextSelection(2, 7))
        assertEquals("***hello***", addItalicToBold.text)
        assertEquals(TextSelection(3, 8), addItalicToBold.selection)

        val removeBoldFromCombined = MarkdownEditing.apply(MarkdownCommand.Bold, "***hello***", TextSelection(3, 8))
        assertEquals("*hello*", removeBoldFromCombined.text)
        assertEquals(TextSelection(1, 6), removeBoldFromCombined.selection)

        val removeItalicFromCombined = MarkdownEditing.apply(MarkdownCommand.Italic, "***hello***", TextSelection(3, 8))
        assertEquals("**hello**", removeItalicFromCombined.text)
        assertEquals(TextSelection(2, 7), removeItalicFromCombined.selection)
    }

    @Test
    fun linkCommandInsertsWrapsAndUnwraps() {
        val empty = MarkdownEditing.apply(MarkdownCommand.Link, "see ", TextSelection(4, 4))
        assertEquals("see []()", empty.text)
        assertEquals(TextSelection(5, 5), empty.selection)

        val wrapped = MarkdownEditing.apply(MarkdownCommand.Link, "see docs", TextSelection(4, 8))
        assertEquals("see [docs]()", wrapped.text)
        assertEquals(TextSelection(11, 11), wrapped.selection)

        val unwrappedSecondApply = MarkdownEditing.apply(MarkdownCommand.Link, wrapped.text, wrapped.selection)
        assertEquals("see docs", unwrappedSecondApply.text)
        assertEquals(TextSelection(8, 8), unwrappedSecondApply.selection)

        val existing = "[docs](https://example.com)"
        val unwrapped = MarkdownEditing.apply(MarkdownCommand.Link, existing, TextSelection(0, existing.length))
        assertEquals("docs", unwrapped.text)
        assertEquals(TextSelection(0, 4), unwrapped.selection)

        val caretUnwrap = MarkdownEditing.apply(MarkdownCommand.Link, existing, TextSelection(2, 2))
        assertEquals("docs", caretUnwrap.text)
        assertEquals(TextSelection(1, 1), caretUnwrap.selection)

        val partialUnwrap = MarkdownEditing.apply(
            MarkdownCommand.Link,
            "[hello world](https://example.com)",
            TextSelection(1, 6),
        )
        assertEquals("hello world", partialUnwrap.text)
        assertEquals(TextSelection(0, 5), partialUnwrap.selection)

        val parensUrl = "[wiki](https://en.wikipedia.org/wiki/Foo_(bar))"
        val unwrappedParens = MarkdownEditing.apply(MarkdownCommand.Link, parensUrl, TextSelection(0, parensUrl.length))
        assertEquals("wiki", unwrappedParens.text)
        assertEquals(TextSelection(0, 4), unwrappedParens.selection)

        val spaceUrl = "[my doc](https://example.com/my doc)"
        val unwrappedSpace = MarkdownEditing.apply(MarkdownCommand.Link, spaceUrl, TextSelection(0, spaceUrl.length))
        assertEquals("my doc", unwrappedSpace.text)
        assertEquals(TextSelection(0, 6), unwrappedSpace.selection)
    }

    @Test
    fun headingsToggleReplacePreserveIndentAndSkipBlankLines() {
        val h1 = MarkdownEditing.apply(MarkdownCommand.Heading1, "Title", TextSelection(2, 2))
        assertEquals("# Title", h1.text)
        assertEquals(TextSelection(4, 4), h1.selection)

        val toggledOff = MarkdownEditing.apply(MarkdownCommand.Heading1, h1.text, h1.selection)
        assertEquals("Title", toggledOff.text)
        assertEquals(TextSelection(2, 2), toggledOff.selection)

        val replaced = MarkdownEditing.apply(MarkdownCommand.Heading2, "# Title", TextSelection(4, 4))
        assertEquals("## Title", replaced.text)
        assertEquals(TextSelection(5, 5), replaced.selection)

        val h3 = MarkdownEditing.apply(MarkdownCommand.Heading3, "  Title", TextSelection(4, 4))
        assertEquals("  ### Title", h3.text)
        assertEquals(TextSelection(8, 8), h3.selection)

        val fromList = MarkdownEditing.apply(MarkdownCommand.Heading2, "- item", TextSelection(3, 3))
        assertEquals("## item", fromList.text)
        assertEquals(TextSelection(4, 4), fromList.selection)

        val multi = MarkdownEditing.apply(MarkdownCommand.Heading2, "first\n\nsecond", TextSelection(0, 13))
        assertEquals("## first\n\n## second", multi.text)
        assertEquals(TextSelection(3, 19), multi.selection)
    }

    @Test
    fun singleLineBulletListTogglesOnAndOffPreservingIndent() {
        val bullet = MarkdownEditing.apply(MarkdownCommand.BulletList, "item", TextSelection(0, 0))
        assertEquals("- item", bullet.text)
        assertEquals(TextSelection(2, 2), bullet.selection)

        val toggledOff = MarkdownEditing.apply(MarkdownCommand.BulletList, bullet.text, bullet.selection)
        assertEquals("item", toggledOff.text)
        assertEquals(TextSelection(0, 0), toggledOff.selection)

        val indentedBulletOff = MarkdownEditing.apply(MarkdownCommand.BulletList, "  - item", TextSelection(4, 4))
        assertEquals("  item", indentedBulletOff.text)
        assertEquals(TextSelection(2, 2), indentedBulletOff.selection)
    }

    @Test
    fun singleLineChecklistTogglesCompletedAndIndentedItemsOff() {
        val uncheckedDone = MarkdownEditing.apply(MarkdownCommand.Checklist, "- [x] task", TextSelection(6, 6))
        assertEquals("task", uncheckedDone.text)
        assertEquals(TextSelection(0, 0), uncheckedDone.selection)

        val indentedChecklistOff = MarkdownEditing.apply(MarkdownCommand.Checklist, "  - [ ] task", TextSelection(8, 8))
        assertEquals("  task", indentedChecklistOff.text)
        assertEquals(TextSelection(2, 2), indentedChecklistOff.selection)
    }

    @Test
    fun singleLineNumberedListTogglesOffRegardlessOfOrdinal() {
        val numberedNonOneOff = MarkdownEditing.apply(MarkdownCommand.NumberedList, "2. second", TextSelection(3, 3))
        assertEquals("second", numberedNonOneOff.text)
        assertEquals(TextSelection(0, 0), numberedNonOneOff.selection)
    }

    @Test
    fun multiLineNumberedListFormatsSequentiallyAndReverses() {
        val numbered = MarkdownEditing.apply(MarkdownCommand.NumberedList, "a\nb\nc", TextSelection(0, 5))
        assertEquals("1. a\n2. b\n3. c", numbered.text)
        assertEquals(TextSelection(3, 14), numbered.selection)

        val numberedOff = MarkdownEditing.apply(MarkdownCommand.NumberedList, numbered.text, numbered.selection)
        assertEquals("a\nb\nc", numberedOff.text)
        assertEquals(TextSelection(0, 5), numberedOff.selection)
    }

    @Test
    fun multiLineListSkipsBlankLines() {
        val skipBlank = MarkdownEditing.apply(MarkdownCommand.BulletList, "a\n\nb", TextSelection(0, 4))
        assertEquals("- a\n\n- b", skipBlank.text)
        assertEquals(TextSelection(2, 8), skipBlank.selection)
    }

    @Test
    fun multiLineListWithMixedPrefixesNormalizesToTargetList() {
        val mixedToBullet = MarkdownEditing.apply(MarkdownCommand.BulletList, "- a\nb", TextSelection(0, 5))
        assertEquals("- a\n- b", mixedToBullet.text)
        assertEquals(TextSelection(2, 7), mixedToBullet.selection)
    }

    @Test
    fun listCommandSwitchesFromOtherBlockPrefixes() {
        val bulletToChecklist = MarkdownEditing.apply(MarkdownCommand.Checklist, "- item", TextSelection(2, 2))
        assertEquals("- [ ] item", bulletToChecklist.text)
        assertEquals(TextSelection(6, 6), bulletToChecklist.selection)

        val headingToBullet = MarkdownEditing.apply(MarkdownCommand.BulletList, "# Title", TextSelection(2, 2))
        assertEquals("- Title", headingToBullet.text)
        assertEquals(TextSelection(2, 2), headingToBullet.selection)

        val checklistToNumbered = MarkdownEditing.apply(MarkdownCommand.NumberedList, "- [ ] task", TextSelection(6, 6))
        assertEquals("1. task", checklistToNumbered.text)
        assertEquals(TextSelection(3, 3), checklistToNumbered.selection)

        val quoteToBullet = MarkdownEditing.apply(MarkdownCommand.BulletList, "> quote", TextSelection(2, 2))
        assertEquals("- quote", quoteToBullet.text)
        assertEquals(TextSelection(2, 2), quoteToBullet.selection)
    }

    @Test
    fun quoteTogglesSingleAndMultiLineSelections() {
        val quoted = MarkdownEditing.apply(MarkdownCommand.Quote, "hello", TextSelection(0, 5))
        assertEquals("> hello", quoted.text)
        assertEquals(TextSelection(2, 7), quoted.selection)

        val unquoted = MarkdownEditing.apply(MarkdownCommand.Quote, quoted.text, quoted.selection)
        assertEquals("hello", unquoted.text)
        assertEquals(TextSelection(0, 5), unquoted.selection)

        val multi = MarkdownEditing.apply(MarkdownCommand.Quote, "a\n\nb", TextSelection(0, 4))
        assertEquals("> a\n\n> b", multi.text)

        val multiOff = MarkdownEditing.apply(MarkdownCommand.Quote, multi.text, TextSelection(0, multi.text.length))
        assertEquals("a\n\nb", multiOff.text)

        val indentedQuoteOff = MarkdownEditing.apply(MarkdownCommand.Quote, "  > quote", TextSelection(4, 4))
        assertEquals("  quote", indentedQuoteOff.text)
    }

    @Test
    fun codeBlockTableAndDividerInsertExpectedBlocks() {
        val emptyCode = MarkdownEditing.apply(MarkdownCommand.CodeBlock, "", TextSelection(0, 0))
        assertEquals("```\n\n```", emptyCode.text)
        assertEquals(TextSelection(4, 4), emptyCode.selection)

        val midLineCode = MarkdownEditing.apply(MarkdownCommand.CodeBlock, "ab", TextSelection(1, 1))
        assertEquals("a\n```\n\n```\nb", midLineCode.text)
        assertEquals(TextSelection(6, 6), midLineCode.selection)

        val selectedCode = MarkdownEditing.apply(MarkdownCommand.CodeBlock, "pre code post", TextSelection(4, 8))
        assertEquals("pre \n```\ncode\n```\n post", selectedCode.text)
        assertEquals(TextSelection(9, 13), selectedCode.selection)

        val emptyTable = MarkdownEditing.apply(MarkdownCommand.Table, "", TextSelection(0, 0))
        assertEquals("|  |  |\n| --- | --- |\n|  |  |", emptyTable.text)
        assertEquals(TextSelection(2, 2), emptyTable.selection)

        val midLineTable = MarkdownEditing.apply(MarkdownCommand.Table, "ab", TextSelection(1, 1))
        assertEquals("a\n|  |  |\n| --- | --- |\n|  |  |\nb", midLineTable.text)
        assertEquals(TextSelection(4, 4), midLineTable.selection)

        val selectedTable = MarkdownEditing.apply(MarkdownCommand.Table, "pre mid post", TextSelection(4, 7))
        assertEquals("pre \n|  |  |\n| --- | --- |\n|  |  |\n post", selectedTable.text)
        assertEquals(TextSelection(7, 7), selectedTable.selection)

        val startDivider = MarkdownEditing.apply(MarkdownCommand.Divider, "", TextSelection(0, 0))
        assertEquals("\n---\n", startDivider.text)
        assertEquals(TextSelection(5, 5), startDivider.selection)

        val startOfNonEmptyDivider = MarkdownEditing.apply(MarkdownCommand.Divider, "hello", TextSelection(0, 0))
        assertEquals("\n---\n\nhello", startOfNonEmptyDivider.text)
        assertEquals(TextSelection(6, 6), startOfNonEmptyDivider.selection)

        val afterTextDivider = MarkdownEditing.apply(MarkdownCommand.Divider, "hello", TextSelection(5, 5))
        assertEquals("hello\n\n---\n", afterTextDivider.text)
        assertEquals(TextSelection(11, 11), afterTextDivider.selection)

        val afterNewlineDivider = MarkdownEditing.apply(MarkdownCommand.Divider, "hello\n", TextSelection(6, 6))
        assertEquals("hello\n---\n", afterNewlineDivider.text)
        assertEquals(TextSelection(10, 10), afterNewlineDivider.selection)

        val midLineDivider = MarkdownEditing.apply(MarkdownCommand.Divider, "ab", TextSelection(1, 1))
        assertEquals("a\n\n---\n\nb", midLineDivider.text)
        assertEquals(TextSelection(8, 8), midLineDivider.selection)
    }

    @Test
    fun fenceIndexTracksBackticksTildesUnclosedAndEdits() {
        val backtickDoc = "plain\n```kotlin\nval x = 1\n```\nafter"
        val fences = FenceIndex()
        assertFalse(fences.isInside(backtickDoc, 5))
        assertTrue(fences.isInside(backtickDoc, backtickDoc.indexOf("val x = 1") + 9))
        assertFalse(fences.isInside(backtickDoc, backtickDoc.length))

        val tildeDoc = "~~~\ninside\n~~~\nout"
        val tildeFences = FenceIndex()
        assertTrue(tildeFences.isInside(tildeDoc, tildeDoc.indexOf("inside") + 6))
        assertFalse(tildeFences.isInside(tildeDoc, tildeDoc.length))

        val unclosedDoc = "````\n```\nstill inside"
        val unclosedFences = FenceIndex()
        assertTrue(unclosedFences.isInside(unclosedDoc, unclosedDoc.length))

        val invalidOpenings = "    ```\nnot code\n```foo`bar\nalso not code"
        val invalidFences = FenceIndex()
        assertFalse(invalidFences.isInside(invalidOpenings, invalidOpenings.length))

        val editedDoc = "plain\n```kotlin\nval x = 1\nafter"
        assertTrue(fences.isInside(editedDoc, editedDoc.length))

        val indentedDoc = "   ```\ncode\n   ```\nout"
        val indentedFences = FenceIndex()
        assertTrue(indentedFences.isInside(indentedDoc, indentedDoc.indexOf("code") + 4))
        assertFalse(indentedFences.isInside(indentedDoc, indentedDoc.length))

        val closingWithTrailing = "~~~\ncode\n~~~foo\nstill inside"
        val trailingFences = FenceIndex()
        assertTrue(trailingFences.isInside(closingWithTrailing, closingWithTrailing.length))

        val emptyFence = FenceIndex()
        assertFalse(emptyFence.isInside("", 0))
        assertFalse(emptyFence.isInside(backtickDoc, -1))
        assertFalse(emptyFence.isInside(backtickDoc, 999))
        assertTrue(unclosedFences.isInside(unclosedDoc, 999))
    }

    @Test
    fun formatStateDetectsCombinedAndAlternativeInlineMarkers() {
        val combined = MarkdownEditing.formatState("***hello***", TextSelection(4, 4))
        assertEquals(setOf(MarkdownInlineStyle.Bold, MarkdownInlineStyle.Italic), combined.inline)
        assertEquals(MarkdownBlockStyle.Paragraph, combined.block)
        assertNull(combined.headingLevel)
        assertFalse(combined.inCodeBlock)

        assertEquals(
            setOf(MarkdownInlineStyle.Strikethrough),
            MarkdownEditing.formatState("~~gone~~", TextSelection(3, 3)).inline,
        )
        assertEquals(
            setOf(MarkdownInlineStyle.Highlight),
            MarkdownEditing.formatState("==mark==", TextSelection(3, 3)).inline,
        )
        assertEquals(
            setOf(MarkdownInlineStyle.InlineCode),
            MarkdownEditing.formatState("`code`", TextSelection(2, 2)).inline,
        )
        assertEquals(
            setOf(MarkdownInlineStyle.Italic),
            MarkdownEditing.formatState("_italic_", TextSelection(3, 3)).inline,
        )
        assertEquals(
            setOf(MarkdownInlineStyle.Bold),
            MarkdownEditing.formatState("__bold__", TextSelection(4, 4)).inline,
        )
        assertEquals(
            setOf(MarkdownInlineStyle.Bold, MarkdownInlineStyle.Italic),
            MarkdownEditing.formatState("___both___", TextSelection(5, 5)).inline,
        )
    }

    @Test
    fun formatStateIgnoresEscapedInlineMarkers() {
        val escaped = "\\*plain\\*"
        assertEquals(emptySet<MarkdownInlineStyle>(), MarkdownEditing.formatState(escaped, TextSelection(4, 4)).inline)
    }

    @Test
    fun formatStateInFencedCodeBlockSuppressesInlineStyles() {
        val inCode = "```\n**bold**\n```"
        val codeState = MarkdownEditing.formatState(inCode, TextSelection(8, 8))
        assertTrue(codeState.inCodeBlock)
        assertEquals(emptySet<MarkdownInlineStyle>(), codeState.inline)
    }

    @Test
    fun formatStateDetectsHeadingLevelsOneThroughSix() {
        val h1State = MarkdownEditing.formatState("# H1", TextSelection(2, 2))
        assertEquals(MarkdownBlockStyle.Heading, h1State.block)
        assertEquals(1, h1State.headingLevel)

        val h2WithBlankLine = MarkdownEditing.formatState("\n## Title", TextSelection(0, 9))
        assertEquals(MarkdownBlockStyle.Heading, h2WithBlankLine.block)
        assertEquals(2, h2WithBlankLine.headingLevel)

        val h3State = MarkdownEditing.formatState("### H3", TextSelection(4, 4))
        assertEquals(MarkdownBlockStyle.Heading, h3State.block)
        assertEquals(3, h3State.headingLevel)

        for (level in 4..6) {
            val hashes = "#".repeat(level)
            val state = MarkdownEditing.formatState("$hashes Heading", TextSelection(level + 2, level + 2))
            assertEquals(MarkdownBlockStyle.Heading, state.block)
            assertEquals(level, state.headingLevel)
        }
    }

    @Test
    fun formatStateDetectsListAndQuoteBlockStyles() {
        assertEquals(MarkdownBlockStyle.BulletList, MarkdownEditing.formatState("- item", TextSelection(2, 2)).block)
        assertEquals(MarkdownBlockStyle.NumberedList, MarkdownEditing.formatState("1. item", TextSelection(3, 3)).block)
        assertEquals(MarkdownBlockStyle.NumberedList, MarkdownEditing.formatState("3. item", TextSelection(3, 3)).block)
        assertEquals(MarkdownBlockStyle.Checklist, MarkdownEditing.formatState("- [ ] task", TextSelection(6, 6)).block)
        assertEquals(MarkdownBlockStyle.Quote, MarkdownEditing.formatState("> quote", TextSelection(2, 2)).block)
    }

    @Test
    fun formatStateClearsInlineWhenSelectionSpansStyledAndPlainText() {
        val mixedInline = MarkdownEditing.formatState("**bold** plain", TextSelection(2, 12))
        assertEquals(emptySet<MarkdownInlineStyle>(), mixedInline.inline)
    }

    @Test
    fun formatStateFallsBackToParagraphWhenSelectionSpansMixedBlocks() {
        val mixedBlocks = MarkdownEditing.formatState("- item\nplain", TextSelection(0, 12))
        assertEquals(MarkdownBlockStyle.Paragraph, mixedBlocks.block)
        assertNull(mixedBlocks.headingLevel)
    }

    @Test
    fun formatStateHandlesReversedSelections() {
        val reversedInline = MarkdownEditing.formatState("**bold**", TextSelection(6, 2))
        assertEquals(setOf(MarkdownInlineStyle.Bold), reversedInline.inline)

        val reversedHeading = MarkdownEditing.formatState("# Title", TextSelection(7, 2))
        assertEquals(MarkdownBlockStyle.Heading, reversedHeading.block)
        assertEquals(1, reversedHeading.headingLevel)
    }

    @Test
    fun cjkSurrogatePairsAndOutOfBoundsSelectionsAreHandledSafely() {
        val wrappedCjk = MarkdownEditing.apply(MarkdownCommand.Bold, "你好世界", TextSelection(0, 2))
        assertEquals("**你好**世界", wrappedCjk.text)
        assertEquals(TextSelection(2, 4), wrappedCjk.selection)

        val unwrappedCjk = MarkdownEditing.apply(MarkdownCommand.Bold, wrappedCjk.text, wrappedCjk.selection)
        assertEquals("你好世界", unwrappedCjk.text)
        assertEquals(TextSelection(0, 2), unwrappedCjk.selection)

        val surrogateText = "a😀b"
        val wrappedEmoji = MarkdownEditing.apply(MarkdownCommand.Bold, surrogateText, TextSelection(1, 3))
        assertEquals("a**😀**b", wrappedEmoji.text)
        assertEquals(TextSelection(3, 5), wrappedEmoji.selection)
        assertEquals(
            setOf(MarkdownInlineStyle.Bold),
            MarkdownEditing.formatState(wrappedEmoji.text, TextSelection(4, 4)).inline,
        )
        val unwrappedEmoji = MarkdownEditing.apply(MarkdownCommand.Bold, wrappedEmoji.text, wrappedEmoji.selection)
        assertEquals(surrogateText, unwrappedEmoji.text)
        assertEquals(TextSelection(1, 3), unwrappedEmoji.selection)

        val emptyState = MarkdownEditing.formatState("", TextSelection(-5, 10))
        assertEquals(MarkdownFormatState(), emptyState)

        val clamped = MarkdownEditing.apply(MarkdownCommand.Italic, "abc", TextSelection(-10, 99))
        assertEquals("*abc*", clamped.text)
        assertEquals(TextSelection(1, 4), clamped.selection)
    }
}
