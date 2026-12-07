//package com.example.looma.feature.search.domain
//
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertFalse
//import org.junit.Assert.assertTrue
//import org.junit.Test
//
//class SemanticChunksTest {
//    @Test
//    fun blankAndFrontmatterOnlyNotesReturnEmptyChunks() {
//        assertTrue(semanticChunks("").isEmpty())
//        assertTrue(semanticChunks("   \n\t\n  ").isEmpty())
//        assertTrue(semanticChunks("---\ntags: [empty]\n---\n   \n").isEmpty())
//    }
//
//    @Test
//    fun skipsFrontmatterAndPreservesOriginalSourceOffsets() {
//        val source = """
//            ---
//            title: Ignored
//            tags: [meta]
//            ---
//            First paragraph in body.
//
//            Second paragraph in body.
//        """.trimIndent()
//
//        val chunks = semanticChunks(source)
//
//        assertTrue(chunks.isNotEmpty())
//        val frontmatterClose = source.indexOf("---", startIndex = 3) + 3
//        for (chunk in chunks) {
//            assertTrue(chunk.start >= frontmatterClose)
//            assertTrue(chunk.end > chunk.start)
//            assertTrue(chunk.end <= source.length)
//            val slice = source.substring(chunk.start, chunk.end)
//            assertFalse(slice.contains("Ignored"))
//            assertEquals(slice.trim(), slice)
//        }
//        val combined = chunks.joinToString("\n") { source.substring(it.start, it.end) }
//        assertTrue(combined.contains("First paragraph in body."))
//        assertTrue(combined.contains("Second paragraph in body."))
//    }
//
//    @Test
//    fun tracksNestedHeadingHierarchyInSectionPaths() {
//        val source = """
//            # Root
//            Intro text.
//
//            ## Child A
//            ### Leaf A1
//            Details under leaf A1.
//
//            ## Child B
//            Details under child B.
//
//            # Second Root
//            Details under second root.
//        """.trimIndent()
//
//        val chunks = semanticChunks(source)
//
//        assertEquals(4, chunks.size)
//        assertEquals("Root", chunks[0].section)
//        assertEquals("Intro text.", source.substring(chunks[0].start, chunks[0].end))
//        assertEquals("Root / Child A / Leaf A1", chunks[1].section)
//        assertEquals("Details under leaf A1.", source.substring(chunks[1].start, chunks[1].end))
//        assertEquals("Root / Child B", chunks[2].section)
//        assertEquals("Details under child B.", source.substring(chunks[2].start, chunks[2].end))
//        assertEquals("Second Root", chunks[3].section)
//        assertEquals("Details under second root.", source.substring(chunks[3].start, chunks[3].end))
//    }
//
//    @Test
//    fun splitsLongParagraphIntoBoundedChunksMatchingSource() {
//        val sentence = "Semantic indexing splits long passages cleanly at natural boundaries. "
//        val longParagraph = sentence.repeat(20).trim()
//        val source = "# Long Section\n\n$longParagraph"
//
//        val chunks = semanticChunks(source)
//
//        assertTrue(chunks.size >= 3)
//        var previousEnd = -1
//        for (chunk in chunks) {
//            assertEquals("Long Section", chunk.section)
//            assertTrue(chunk.start >= previousEnd)
//            assertTrue(chunk.end > chunk.start)
//            assertTrue(chunk.end - chunk.start <= 512)
//            val slice = source.substring(chunk.start, chunk.end)
//            assertEquals(slice.trim(), slice)
//            previousEnd = chunk.end
//        }
//        assertEquals(source.indexOf(longParagraph), chunks.first().start)
//        assertEquals(source.length, chunks.last().end)
//    }
//
//    @Test
//    fun handlesCodeBlocksListsAndHeadingOnlyNotes() {
//        val structured = """
//            # Implementation
//            - Item one
//            - Item two
//
//            ```kotlin
//            fun greet() = "hello"
//            ```
//        """.trimIndent()
//
//        val structuredChunks = semanticChunks(structured)
//        assertTrue(structuredChunks.isNotEmpty())
//        val joined = structuredChunks.joinToString("\n") { structured.substring(it.start, it.end) }
//        assertTrue(joined.contains("- Item one"))
//        assertTrue(joined.contains("fun greet() = \"hello\""))
//
//        val headingsOnly = "# Only Title\n## Only Subtitle"
//        val fallbackChunks = semanticChunks(headingsOnly)
//        assertEquals(1, fallbackChunks.size)
//        assertEquals(headingsOnly, headingsOnly.substring(fallbackChunks.single().start, fallbackChunks.single().end))
//    }
//
//    @Test
//    fun cappedForModelTruncatesWithoutSplittingSurrogatePairs() {
//        assertEquals("short", "short".cappedForModel(10))
//        assertEquals("hello", "hello world".cappedForModel(5))
//        assertEquals("中文测试", "中文测试内容".cappedForModel(4))
//
//        val emoji = "\uD83D\uDE80"
//        val text = "ab${emoji}cd"
//        assertEquals("ab", text.cappedForModel(3))
//        assertEquals("ab$emoji", text.cappedForModel(4))
//        assertFalse(text.cappedForModel(3).last().isHighSurrogate())
//    }
//}
