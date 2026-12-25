package com.example.looma.core.ui.markdown

import org.intellij.markdown.parser.CancellationToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMarkdownBenchmarkTest {
    @Test
    fun `streaming 500 chunks totaling 10000 chars scales linearly compared to full reparse`() {
        val fullDocument = buildStreamingMarkdownDocument(targetLength = 10_000)
        val chunks = splitIntoChunks(fullDocument, chunkCount = 500)
        assertEquals(500, chunks.size)
        assertTrue(fullDocument.length >= 10_000)

        // Warm up JIT for both paths
        runIncremental(chunks.take(50))
        runBaselineFullReparse(chunks.take(50))

        val incrementalStart = System.nanoTime()
        val incrementalStats = runIncremental(chunks)
        val incrementalNanos = System.nanoTime() - incrementalStart

        val baselineStart = System.nanoTime()
        val baselineParsedChars = runBaselineFullReparse(chunks)
        val baselineNanos = System.nanoTime() - baselineStart

        assertEquals(fullDocument.length.toLong(), incrementalStats.parsedChars)
        assertEquals(1, incrementalStats.resetCount)
        assertTrue(
            "Expected baseline parsed chars ($baselineParsedChars) to be > 100x incremental (${incrementalStats.parsedChars})",
            baselineParsedChars > incrementalStats.parsedChars * 100L,
        )
        assertTrue(
            "Expected incremental parse (${incrementalNanos / 1_000_000}ms) to be faster than baseline (${baselineNanos / 1_000_000}ms)",
            incrementalNanos < baselineNanos,
        )
    }

    private fun runIncremental(chunks: List<String>): IncrementalStats {
        val session = StreamingMarkdownSession()
        val accumulated = StringBuilder()
        for (chunk in chunks) {
            accumulated.append(chunk)
            val result = session.updateOnCurrentThread(accumulated.toString(), CancellationToken.NonCancellable)
            assertTrue(result is StreamingMarkdownResult.Ready)
        }
        val finalResult = session.finalizeOnCurrentThread(accumulated.toString(), CancellationToken.NonCancellable)
        assertTrue(finalResult is StreamingMarkdownResult.Ready && finalResult.isFinal)
        return IncrementalStats(
            parsedChars = session.totalParsedChars,
            resetCount = session.resetCount,
        )
    }

    private fun runBaselineFullReparse(chunks: List<String>): Long {
        val accumulated = StringBuilder()
        var parsedChars = 0L
        for (chunk in chunks) {
            accumulated.append(chunk)
            val text = accumulated.toString()
            parsedChars += text.length
            val result = prepareMarkdownOnCurrentThread(text, CancellationToken.NonCancellable)
            assertTrue(result is PreparedMarkdown.Ready)
        }
        return parsedChars
    }

    private fun buildStreamingMarkdownDocument(targetLength: Int): String = buildString {
        var section = 1
        while (length < targetLength) {
            append("## Section $section: Incremental Rendering\n\n")
            append("Paragraph $section explains how **incremental** Markdown streaming avoids `O(T * L)` work ")
            append("while preserving [reference links](https://example.com/$section) and crisp layout.\n\n")
            append("- Bullet one for section $section with `inlineCode()`\n")
            append("- Bullet two for section $section with *emphasis*\n")
            append("- Bullet three for section $section\n\n")
            append("```kotlin\nfun section$section(input: Int): Int {\n    return input * $section\n}\n```\n\n")
            section++
        }
    }

    private fun splitIntoChunks(document: String, chunkCount: Int): List<String> {
        val baseSize = document.length / chunkCount
        val remainder = document.length % chunkCount
        var offset = 0
        return List(chunkCount) { index ->
            val size = baseSize + if (index < remainder) 1 else 0
            val chunk = document.substring(offset, offset + size)
            offset += size
            chunk
        }
    }

    private data class IncrementalStats(
        val parsedChars: Long,
        val resetCount: Int,
    )
}
