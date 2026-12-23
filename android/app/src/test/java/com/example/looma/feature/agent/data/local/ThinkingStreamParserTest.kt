package com.example.looma.feature.agent.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkingStreamParserTest {
    @Test
    fun plainTextPassesThroughVisibleWithoutThinking() {
        val parser = ThinkingStreamParser()
        val (visible, thinking) = parser.feed("Hello world!")
        val (flushedVisible, flushedThinking) = parser.flush()

        assertEquals("Hello world!", visible + flushedVisible)
        assertEquals("", thinking + flushedThinking)
    }

    @Test
    fun emptyChunkDoesNotEmitOrCorruptPendingBuffer() {
        val parser = ThinkingStreamParser()
        assertEquals("" to "", parser.feed(""))
        assertEquals("" to "", parser.feed("<th"))
        assertEquals("" to "", parser.feed(""))
        assertEquals("" to "plan", parser.feed("ink>plan"))
        assertEquals("done" to "", parser.feed("</think>done"))
        assertEquals("" to "", parser.flush())
    }

    @Test
    fun parsesThinkTagInSingleChunk() {
        val parser = ThinkingStreamParser()
        val (visible, thinking) = parser.feed("<think>reasoning step</think>Final answer")
        val (remV, remT) = parser.flush()

        assertEquals("Final answer", visible + remV)
        assertEquals("reasoning step", thinking + remT)
    }

    @Test
    fun parsesThoughtTagInSingleChunk() {
        val parser = ThinkingStreamParser()
        val (visible, thinking) = parser.feed("Before<thought>deep thought</thought>After")
        val (remV, remT) = parser.flush()

        assertEquals("BeforeAfter", visible + remV)
        assertEquals("deep thought", thinking + remT)
    }

    @Test
    fun handlesTagsSplitAcrossArbitraryChunkBoundaries() {
        val chunks = listOf("Pre ", "<th", "ink>", "step 1", " </th", "ink>", " Mid ", "<tho", "ught>", "step 2", "</thou", "ght>", " Post")
        val (visible, thinking) = collectStream(chunks)

        assertEquals("Pre  Mid  Post", visible)
        assertEquals("step 1 step 2", thinking)
    }

    @Test
    fun handlesSingleCharacterStreamingForBothTagStyles() {
        val input = "A<think>one</think>B<thought>two</thought>C"
        val (visible, thinking) = collectStream(input.map { it.toString() })

        assertEquals("ABC", visible)
        assertEquals("onetwo", thinking)
    }

    @Test
    fun unclosedThinkTagFlushesRemainingTextAsThinkingAndResetsState() {
        val parser = ThinkingStreamParser()
        val (v1, t1) = parser.feed("Intro<think>unfinished</thi")
        val (v2, t2) = parser.flush()

        assertEquals("Intro", v1 + v2)
        assertEquals("unfinished</thi", t1 + t2)

        val (v3, t3) = parser.feed("fresh visible")
        val (v4, t4) = parser.flush()
        assertEquals("fresh visible", v3 + v4)
        assertEquals("", t3 + t4)
    }

    @Test
    fun unclosedThoughtTagFlushesRemainingTextAsThinking() {
        val parser = ThinkingStreamParser()
        val (v1, t1) = parser.feed("<thought>partial reasoning</tho")
        val (v2, t2) = parser.flush()

        assertEquals("", v1 + v2)
        assertEquals("partial reasoning</tho", t1 + t2)
    }

    @Test
    fun partialPrefixNotFormingTagEmitsAsVisibleOrThinking() {
        val (visible, thinking) = collectStream(
            listOf("a < b ", "<thi", "ng> ", "<thought", "ful> ", "<think>inside </th", "ere</think>", " end<th"),
        )

        assertEquals("a < b <thing> <thoughtful>  end<th", visible)
        assertEquals("inside </there", thinking)
    }

    @Test
    fun nestedAndMismatchedTagsStayInsideActiveThinkingBlock() {
        val (v1, t1) = collectStream(
            listOf("<think>outer <thought>inner</thought> still thinking</think>visible"),
        )
        assertEquals("visible", v1)
        assertEquals("outer <thought>inner</thought> still thinking", t1)

        val (v2, t2) = collectStream(
            listOf("<thought>outer <think>inner</think> more</thought>out"),
        )
        assertEquals("out", v2)
        assertEquals("outer <think>inner</think> more", t2)
    }

    private fun collectStream(chunks: List<String>): Pair<String, String> {
        val parser = ThinkingStreamParser()
        val visible = StringBuilder()
        val thinking = StringBuilder()
        for (chunk in chunks) {
            val (v, t) = parser.feed(chunk)
            visible.append(v)
            thinking.append(t)
        }
        val (fv, ft) = parser.flush()
        visible.append(fv)
        thinking.append(ft)
        return visible.toString() to thinking.toString()
    }
}
