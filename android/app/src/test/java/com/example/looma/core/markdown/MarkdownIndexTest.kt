package com.example.looma.core.markdown

import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownIndexTest {

    private val source = """
        ---
        title: 周会
        ---

        # 周会记录

        正文里有一个 #标签 和 [[另一篇笔记|别名]]。

        - [ ] 未完成
        - [x] 已完成
    """.trimIndent()

    private fun readingOf(text: String): MarkdownReadingIndex {
        val bodyStart = frontmatterEnd(text)
        val body = text.substring(bodyStart)
        val tree = MarkdownParser(LoomaMarkdownFlavour, cancellationToken = CancellationToken.NonCancellable)
            .buildMarkdownTreeFromString(body as CharSequence)
        return MarkdownIndex.forReading(body, bodyStart, tree)
    }

    @Test
    fun `front matter stays out of the rendered body`() {
        val index = readingOf(source)
        val body = source.substring(index.bodyStart)

        assertFalse(body.contains("title:"))
        assertTrue(body.trimStart().startsWith("# 周会记录"))
        assertEquals("周会记录", index.heading)
    }

    @Test
    fun `the first heading is exposed separately when absent`() {
        assertEquals("周会记录", readingOf(source).heading)
        assertNull(readingOf("只有正文").heading)
    }

    @Test
    fun `checkbox ranges point at the markers in the original text`() {
        val checkboxes = MarkdownIndex.checkboxes(source)

        assertEquals(2, checkboxes.size)
        val first = checkboxes[0]
        val second = checkboxes[1]
        assertEquals("[ ]", source.substring(first.range.first, first.range.last + 1))
        assertEquals("[x]", source.substring(second.range.first, second.range.last + 1))
        assertFalse(first.checked)
        assertTrue(second.checked)
    }

    @Test
    fun `an uppercase marker counts as checked`() {
        val text = "- [X] 已完成\n"
        val box = MarkdownIndex.checkboxes(text).single()

        assertTrue(box.checked)
        assertEquals("[X]", text.substring(box.range))
    }

    @Test
    fun `checkbox-looking lines inside a code fence are not clickable`() {
        val fenced = """
            # 标题

            ```
            - [ ] 代码里的示例
            ```

            - [ ] 真正的任务
        """.trimIndent()

        val checkboxes = MarkdownIndex.checkboxes(fenced)

        assertEquals(1, checkboxes.size)
        assertEquals("[ ]", fenced.substring(checkboxes.single().range.first, checkboxes.single().range.first + 3))
    }

    @Test
    fun `wiki links in fenced and inline code are not links`() {
        val text = """
            # 标题

            真正的 [[NoteA]] 引用。

            ```
            [[Fenced]]
            ```

            行内 `[[Inline]]` 只是示例。
        """.trimIndent()

        assertEquals(listOf("NoteA"), MarkdownIndex.wikiLinks(text).map { it.target })
    }

    @Test
    fun `wiki link ranges point into the original source`() {
        val span = MarkdownIndex.wikiLinks(source).single()

        assertEquals("[[另一篇笔记|别名]]", source.substring(span.range.first, span.range.last + 1))
        assertEquals("另一篇笔记", source.substring(span.targetRange.first, span.targetRange.last + 1))
        assertEquals("别名", span.alias)
    }

    @Test
    fun `bom before frontmatter or heading keeps source offsets aligned`() {
        val withFm = "\uFEFF---\ntitle: Meta\n...\n# Heading\n- [ ] Task"
        val indexFm = readingOf(withFm)
        assertEquals("Heading", indexFm.heading)
        assertEquals("[ ]", withFm.substring(indexFm.checkboxes.single().range.first, indexFm.checkboxes.single().range.last + 1))

        val noFm = "\uFEFF# Heading\n- [ ] Task"
        val indexNoFm = readingOf(noFm)
        assertEquals("Heading", indexNoFm.heading)
        assertEquals("[ ]", noFm.substring(indexNoFm.checkboxes.single().range.first, indexNoFm.checkboxes.single().range.last + 1))
    }
}
