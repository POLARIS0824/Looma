package com.example.looma.core.ui.markdown

import com.example.looma.core.markdown.LoomaMarkdownFlavour
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.StreamingMarkdownFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMarkdownTest {
    @Test
    fun `stable blocks retain identity and are not reparsed when appending new paragraphs`() {
        val session = StreamingMarkdownSession()

        val first = "# Heading\n\nFirst paragraph.\n\nSecond paragraph.\n\n"
        val firstResult = session.updateOnCurrentThread(first) as StreamingMarkdownResult.Ready
        assertTrue(firstResult.stableChildren.isNotEmpty())
        val initialStable = firstResult.stableChildren.toList()

        val second = first + "Third paragraph being streamed"
        val secondResult = session.updateOnCurrentThread(second) as StreamingMarkdownResult.Ready

        assertEquals(1, session.resetCount)
        assertEquals(second.length.toLong(), session.totalParsedChars)
        assertTrue(secondResult.stableChildren.size >= initialStable.size)
        for (index in initialStable.indices) {
            assertSame(initialStable[index], secondResult.stableChildren[index])
        }

        val third = second + " with more words.\n\nFourth paragraph.\n\n"
        val thirdResult = session.updateOnCurrentThread(third) as StreamingMarkdownResult.Ready

        assertEquals(1, session.resetCount)
        assertEquals(third.length.toLong(), session.totalParsedChars)
        assertTrue(thirdResult.stableChildren.size > initialStable.size)
        for (index in initialStable.indices) {
            assertSame(initialStable[index], thirdResult.stableChildren[index])
        }
        assertFalse(thirdResult.isFinal)
    }

    @Test
    fun `unclosed code fences display math and reference links settle identically after final full parse`() {
        val session = StreamingMarkdownSession()
        val chunks = listOf(
            "See [docs][ref] and inline math.\n\n",
            "```kotlin\nfun greet() {\n",
            "    println(\"hi\")\n}\n```\n\n",
            "$$\n\nx^2 + y^2 = z^2\n\n$$\n\n",
            "[ref]: https://example.com/docs",
        )

        val accumulated = StringBuilder()
        for (chunk in chunks) {
            accumulated.append(chunk)
            val streaming = session.updateOnCurrentThread(accumulated.toString())
            assertTrue(streaming is StreamingMarkdownResult.Ready)
        }

        val fullSource = accumulated.toString()
        val finalized = session.finalizeOnCurrentThread(fullSource) as StreamingMarkdownResult.Ready
        val baseline = prepareMarkdownOnCurrentThread(fullSource, CancellationToken.NonCancellable) as PreparedMarkdown.Ready

        assertTrue(finalized.isFinal)
        assertEquals(baseline.state.content, finalized.state.content)
        assertEquals(
            baseline.state.node.children.map { it.type to (it.startOffset..it.endOffset) },
            finalized.state.node.children.map { it.type to (it.startOffset..it.endOffset) },
        )
        assertEquals("https://example.com/docs", finalized.state.referenceLinkHandler.find("[ref]"))
        assertEquals(
            baseline.state.referenceLinkHandler.find("[ref]"),
            finalized.state.referenceLinkHandler.find("[ref]"),
        )
    }

    @Test
    fun `parser exception and stack overflow fall back to Failed result`() {
        val throwingSession = StreamingMarkdownSession(
            parserFactory = { FailingStreamingFile(IllegalStateException("boom")) },
        )
        val exceptionResult = throwingSession.updateOnCurrentThread("Hello world")
        assertTrue(exceptionResult is StreamingMarkdownResult.Failed)
        assertEquals("Hello world", exceptionResult.source)

        val overflowSession = StreamingMarkdownSession(
            parserFactory = { FailingStreamingFile(StackOverflowError("deep")) },
        )
        val overflowResult = overflowSession.updateOnCurrentThread("Deeply nested")
        assertTrue(overflowResult is StreamingMarkdownResult.Failed)
        assertEquals("Deeply nested", overflowResult.source)
    }

    private class FailingStreamingFile(
        private val failure: Throwable,
    ) : StreamingMarkdownFile {
        override val type: IElementType = MarkdownElementTypes.MARKDOWN_FILE
        override val startOffset: Int = 0
        override val endOffset: Int = 0
        override val parent: Nothing? = null
        override val children: List<ASTNode> = emptyList()
        override val stableChildren: List<ASTNode> = emptyList()
        override val unstableTail: List<ASTNode> = emptyList()

        override fun append(chunk: CharSequence) {
            throw failure
        }
    }
}
