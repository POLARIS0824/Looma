//package com.example.looma.feature.search.domain
//
//import com.example.looma.core.index.SearchSignature
//import com.example.looma.core.model.NoteId
//import com.example.looma.core.model.NotePath
//import com.example.looma.core.model.VaultId
//import com.example.looma.feature.search.api.KeywordHit
//import com.example.looma.feature.search.api.SearchMatch
//import java.io.BufferedReader
//import java.io.StringReader
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertFalse
//import org.junit.Assert.assertNotNull
//import org.junit.Assert.assertNull
//import org.junit.Assert.assertTrue
//import org.junit.Test
//
//class NoteSearchAndSignatureTest {
//    private val noteId = NoteId(VaultId("vault-1"), NotePath("notes/sample.md"))
//
//    private fun note(
//        title: String = "Sample Note",
//        tags: Set<String> = emptySet(),
//    ) = SearchableNote(noteId, title, tags)
//
//    private fun searchViaReader(
//        target: SearchableNote,
//        body: String,
//        query: String,
//    ): KeywordHit? = BufferedReader(StringReader(body)).use { reader ->
//        searchNote(target, reader, query)
//    }
//
//    private fun assertRangesMatch(match: SearchMatch, expectedQuery: String) {
//        assertTrue(match.ranges.isNotEmpty())
//        for (range in match.ranges) {
//            assertTrue(range.first >= 0)
//            assertTrue(range.last < match.text.length)
//            assertEquals(
//                expectedQuery.lowercase(),
//                match.text.substring(range).lowercase(),
//            )
//        }
//    }
//
//    @Test
//    fun blankQueryReturnsNull() {
//        val target = note(title = "Kotlin", tags = setOf("kotlin"))
//        val body = "Kotlin body text"
//
//        assertNull(searchNote(target, body, ""))
//        assertNull(searchNote(target, body, "   \t\n  "))
//        assertNull(searchViaReader(target, body, ""))
//        assertNull(searchViaReader(target, body, "   "))
//    }
//
//    @Test
//    fun noMatchReturnsNull() {
//        val target = note(title = "Daily Log", tags = setOf("journal"))
//        val body = "Nothing relevant here."
//
//        assertNull(searchNote(target, body, "quantum"))
//        assertNull(searchViaReader(target, body, "quantum"))
//    }
//
//    @Test
//    fun matchesTitleTagsAndBodyCaseInsensitively() {
//        val target = note(
//            title = "Kotlin Coroutines Guide",
//            tags = setOf("Kotlin", "android-kotlin", "other"),
//        )
//        val body = "Structured concurrency in KOTLIN makes async code safer."
//
//        val hit = searchNote(target, body, "  kOtLiN  ")
//
//        assertNotNull(hit)
//        requireNotNull(hit)
//        assertEquals(noteId, hit.id)
//        assertNotNull(hit.title)
//        assertRangesMatch(hit.title!!, "kotlin")
//        assertEquals(2, hit.tags.size)
//        assertTrue(hit.tags.all { it.text.startsWith("#") })
//        hit.tags.forEach { assertRangesMatch(it, "kotlin") }
//        assertEquals(1, hit.body.size)
//        assertRangesMatch(hit.body.single(), "kotlin")
//    }
//
//    @Test
//    fun skipsYamlFrontmatterInStringAndReader() {
//        val target = note(title = "Architecture")
//        val body = """
//            ---
//            title: SecretFrontmatterToken
//            tags: [hidden]
//            ---
//            Visible body content about synchronization.
//        """.trimIndent()
//
//        assertNull(searchNote(target, body, "SecretFrontmatterToken"))
//        assertNull(searchViaReader(target, body, "SecretFrontmatterToken"))
//
//        val stringHit = searchNote(target, body, "synchronization")
//        val readerHit = searchViaReader(target, body, "synchronization")
//        assertNotNull(stringHit)
//        assertEquals(stringHit, readerHit)
//        assertEquals(1, stringHit!!.body.size)
//        assertRangesMatch(stringHit.body.single(), "synchronization")
//    }
//
//    @Test
//    fun unclosedFrontmatterIsTreatedAsBodyInBothOverloads() {
//        val target = note(title = "Draft")
//        val body = """
//            ---
//            orphan_key: visible_value
//            more text
//        """.trimIndent()
//
//        val stringHit = searchNote(target, body, "visible_value")
//        val readerHit = searchViaReader(target, body, "visible_value")
//
//        assertNotNull(stringHit)
//        assertEquals(stringHit, readerHit)
//        assertEquals(1, stringHit!!.body.size)
//        assertRangesMatch(stringHit.body.single(), "visible_value")
//    }
//
//    @Test
//    fun skipsRepeatedTitleHeadingInBody() {
//        val target = note(title = "Project Alpha")
//        val body = """
//            # Project Alpha
//            Summary of Project Alpha milestones.
//        """.trimIndent()
//
//        val hit = searchNote(target, body, "Alpha")
//
//        assertNotNull(hit)
//        requireNotNull(hit)
//        assertNotNull(hit.title)
//        assertEquals(1, hit.body.size)
//        assertTrue(hit.body.single().text.contains("milestones"))
//        assertRangesMatch(hit.body.single(), "Alpha")
//    }
//
//    @Test
//    fun stripsMarkdownSyntaxWithAccurateHighlightRanges() {
//        val target = note(title = "Formatting")
//        val body = """
//            ## **Bold** and *italic* ~~strike~~ `code`
//            - [x] Read [Looma Docs](https://example.com/docs) and [[TargetNote|AliasLink]]
//            > Split **hel**lo across bold markers
//        """.trimIndent()
//
//        val codeHit = searchNote(target, body, "code")
//        assertNotNull(codeHit)
//        assertEquals("Bold and italic strike code", codeHit!!.body.single().text)
//        assertRangesMatch(codeHit.body.single(), "code")
//
//        val linkHit = searchNote(target, body, "AliasLink")
//        assertNotNull(linkHit)
//        assertEquals("Read Looma Docs and AliasLink", linkHit!!.body.single().text)
//        assertRangesMatch(linkHit.body.single(), "AliasLink")
//
//        val splitHit = searchNote(target, body, "hello")
//        assertNotNull(splitHit)
//        assertEquals("Split hello across bold markers", splitHit!!.body.single().text)
//        assertRangesMatch(splitHit.body.single(), "hello")
//    }
//
//    @Test
//    fun longLineUsesEllipsisContextWindowWithValidRanges() {
//        val target = note(title = "Long Line")
//        val prefix = "a".repeat(120)
//        val suffix = "z".repeat(120)
//        val body = "${prefix}needle${suffix}"
//
//        val hit = searchNote(target, body, "needle")
//
//        assertNotNull(hit)
//        requireNotNull(hit)
//        val snippet = hit.body.single()
//        assertTrue(snippet.text.startsWith("\u2026"))
//        assertTrue(snippet.text.endsWith("\u2026"))
//        assertTrue(snippet.text.length < body.length)
//        assertRangesMatch(snippet, "needle")
//    }
//
//    @Test
//    fun capsBodyMatchesAndDeduplicatesIdenticalLines() {
//        val target = note(title = "Many Hits")
//        val body = """
//            duplicate keyword line
//            duplicate keyword line
//            second keyword line
//            third keyword line
//            fourth keyword line
//            fifth keyword line
//        """.trimIndent()
//
//        val hit = searchNote(target, body, "keyword")
//
//        assertNotNull(hit)
//        requireNotNull(hit)
//        assertEquals(3, hit.body.size)
//        assertEquals(3, hit.body.map { it.text }.toSet().size)
//        hit.body.forEach { assertRangesMatch(it, "keyword") }
//    }
//
//    @Test
//    fun supportsCjkAndMultiWordQueries() {
//        val target = note(title = "研究记录", tags = setOf("人工智能"))
//        val body = """
//            本地语义检索与深度学习笔记整理。
//            Using kotlin coroutines with Room database.
//        """.trimIndent()
//
//        val cjkHit = searchNote(target, body, "深度学习")
//        assertNotNull(cjkHit)
//        assertEquals(1, cjkHit!!.body.size)
//        assertRangesMatch(cjkHit.body.single(), "深度学习")
//        assertEquals(cjkHit, searchViaReader(target, body, "深度学习"))
//
//        val phraseHit = searchNote(target, body, "kotlin coroutines")
//        assertNotNull(phraseHit)
//        assertEquals(1, phraseHit!!.body.size)
//        assertRangesMatch(phraseHit.body.single(), "kotlin coroutines")
//        assertEquals(phraseHit, searchViaReader(target, body, "kotlin coroutines"))
//    }
//
//    @Test
//    fun stringAndBufferedReaderProduceIdenticalResults() {
//        val target = note(title = "Parity Test", tags = setOf("search"))
//        val body = "\uFEFF---\nmeta: skipped\n---\n# Parity Test\nLine with **ma**tch and 中文匹配\n" +
//            "${"x".repeat(90)}match${"y".repeat(90)}"
//
//        val stringHit = searchNote(target, body, "match")
//        val readerHit = searchViaReader(target, body, "match")
//
//        assertNotNull(stringHit)
//        assertEquals(stringHit, readerHit)
//    }
//
//    @Test
//    fun searchSignatureHasNoFalseNegativesForAsciiCjkAndMarkdown() {
//        val source = """
//            ---
//            secret: frontmatter_only
//            ---
//            Regular ASCII paragraph with Kotlin.
//            Inline **hel**lo and [Looma](https://example.com) and `snippet`.
//            中文语义搜索测试内容。
//        """.trimIndent()
//
//        val signature = SearchSignature.fromBody(source)
//
//        val expectedHits = listOf("kotlin", "KOTLIN", "hello", "Looma", "snippet", "语义搜索", "中文")
//        for (term in expectedHits) {
//            assertTrue(SearchSignature.mayContain(signature, term))
//            val prepared = SearchSignature.prepare(term)
//            assertNotNull(prepared)
//            assertTrue(prepared!!.mayContain(signature))
//        }
//
//        assertFalse(SearchSignature.mayContain(signature, "frontmatter_only"))
//        assertFalse(SearchSignature.mayContain(signature, "nonexistent_token_xyz"))
//    }
//
//    @Test
//    fun searchSignatureHandlesEmptyQueryEmptyBodyAndInvalidSignatures() {
//        val emptySignature = SearchSignature.fromBody("")
//        val frontmatterOnlySignature = SearchSignature.fromBody("---\nkey: value\n---\n")
//
//        assertNull(SearchSignature.prepare(""))
//        assertFalse(SearchSignature.mayContain(emptySignature, ""))
//        assertFalse(SearchSignature.mayContain(emptySignature, "alpha"))
//        assertFalse(SearchSignature.mayContain(frontmatterOnlySignature, "value"))
//
//        assertTrue(SearchSignature.mayContain(null, "alpha"))
//        assertTrue(SearchSignature.mayContain(ByteArray(4), "alpha"))
//    }
//}
